-- Phase 4a: code analysis facts (DATABASE_DESIGN.md §4.5–4.12). Rebuilt per analysis run.

CREATE TABLE module_node (
    id           uuid PRIMARY KEY,
    project_id   uuid    NOT NULL REFERENCES project (id) ON DELETE CASCADE,
    module_key   text    NOT NULL,
    label        text    NOT NULL,
    layer        text    NOT NULL CHECK (layer IN ('CONTROLLER', 'SERVICE', 'REPOSITORY', 'ENTITY', 'PAGE', 'COMPONENT', 'HOOK',
                                                    'LIB', 'API', 'CONFIG', 'TEST', 'OTHER')),
    file_count   integer NOT NULL DEFAULT 0,
    loc          integer NOT NULL DEFAULT 0,
    fan_in       integer NOT NULL DEFAULT 0,
    fan_out      integer NOT NULL DEFAULT 0,
    centrality   real    NOT NULL DEFAULT 0,
    CONSTRAINT uq_module_node UNIQUE (project_id, module_key)
);

CREATE TABLE module_edge (
    from_module_id uuid    NOT NULL REFERENCES module_node (id) ON DELETE CASCADE,
    to_module_id   uuid    NOT NULL REFERENCES module_node (id) ON DELETE CASCADE,
    project_id     uuid    NOT NULL REFERENCES project (id) ON DELETE CASCADE,
    weight         integer NOT NULL,
    PRIMARY KEY (from_module_id, to_module_id)
);

ALTER TABLE project_file ADD COLUMN module_node_id uuid REFERENCES module_node (id) ON DELETE SET NULL;

CREATE TABLE technology (
    id          uuid PRIMARY KEY,
    project_id  uuid NOT NULL REFERENCES project (id) ON DELETE CASCADE,
    name        text NOT NULL,
    category    text NOT NULL CHECK (category IN ('LANGUAGE', 'FRAMEWORK', 'BUILD', 'DATA', 'TESTING', 'TOOLING', 'RUNTIME')),
    version     text,
    confidence  text NOT NULL CHECK (confidence IN ('HIGH', 'MEDIUM')),
    CONSTRAINT uq_technology UNIQUE (project_id, name)
);

CREATE TABLE technology_evidence (
    id             uuid PRIMARY KEY,
    technology_id  uuid NOT NULL REFERENCES technology (id) ON DELETE CASCADE,
    file_id        uuid NOT NULL REFERENCES project_file (id) ON DELETE CASCADE,
    line           integer,
    detail         text CHECK (char_length(detail) <= 200)
);

CREATE TABLE external_dependency (
    id                uuid PRIMARY KEY,
    project_id        uuid NOT NULL REFERENCES project (id) ON DELETE CASCADE,
    ecosystem         text NOT NULL CHECK (ecosystem IN ('MAVEN', 'GRADLE', 'NPM')),
    name              text NOT NULL,
    version           text,
    scope             text,
    manifest_file_id  uuid NOT NULL REFERENCES project_file (id) ON DELETE CASCADE,
    line              integer,
    CONSTRAINT uq_external_dependency UNIQUE (project_id, ecosystem, name, manifest_file_id)
);

CREATE TABLE symbol (
    id              uuid PRIMARY KEY,
    project_id      uuid    NOT NULL REFERENCES project (id) ON DELETE CASCADE,
    file_id         uuid    NOT NULL REFERENCES project_file (id) ON DELETE CASCADE,
    parent_id       uuid    REFERENCES symbol (id) ON DELETE CASCADE,
    kind            text    NOT NULL CHECK (kind IN ('PACKAGE', 'CLASS', 'INTERFACE', 'ENUM', 'RECORD', 'ANNOTATION_TYPE', 'METHOD',
                                                     'CONSTRUCTOR', 'FIELD', 'ENUM_CONSTANT', 'FUNCTION', 'TYPE_ALIAS', 'COMPONENT',
                                                     'VARIABLE', 'MODULE')),
    name            text    NOT NULL CHECK (char_length(name) <= 255),
    qualified_name  text    NOT NULL CHECK (char_length(qualified_name) <= 1024),
    signature       text    CHECK (char_length(signature) <= 1000),
    start_line      integer NOT NULL,
    end_line        integer NOT NULL,
    modifiers       text[]  NOT NULL DEFAULT '{}',
    annotations     jsonb   NOT NULL DEFAULT '[]',
    roles           text[]  NOT NULL DEFAULT '{}',
    doc             text    CHECK (char_length(doc) <= 4000),
    exported        boolean NOT NULL DEFAULT false,
    synthetic       boolean NOT NULL DEFAULT false,
    declared_type   text,
    loc             integer,
    param_count     integer,
    complexity      integer,
    CONSTRAINT ck_symbol_lines CHECK (start_line >= 1 AND end_line >= start_line)
);
CREATE INDEX ix_symbol_project_name ON symbol (project_id, lower(name));
CREATE INDEX ix_symbol_file ON symbol (file_id, start_line);
CREATE INDEX ix_symbol_qualified ON symbol (project_id, qualified_name);
CREATE INDEX ix_symbol_roles ON symbol USING gin (roles);

CREATE TABLE symbol_relation (
    id              uuid PRIMARY KEY,
    project_id      uuid    NOT NULL REFERENCES project (id) ON DELETE CASCADE,
    from_symbol_id  uuid    NOT NULL REFERENCES symbol (id) ON DELETE CASCADE,
    kind            text    NOT NULL CHECK (kind IN ('EXTENDS', 'IMPLEMENTS', 'CALLS', 'INJECTS', 'INSTANTIATES', 'RENDERS', 'USES_HOOK',
                                                     'MAPS_ENTITY', 'REPOSITORY_FOR', 'PROVIDES_BEAN', 'HAS_FIELD_OF_TYPE', 'RETURNS',
                                                     'ANNOTATED_WITH')),
    confidence      text    NOT NULL CHECK (confidence IN ('EXACT', 'NAME_MATCH', 'AMBIGUOUS', 'UNRESOLVED')),
    to_symbol_id    uuid    REFERENCES symbol (id) ON DELETE CASCADE,
    to_external     text    CHECK (char_length(to_external) <= 300),
    source_file_id  uuid    NOT NULL REFERENCES project_file (id) ON DELETE CASCADE,
    source_line     integer,
    CONSTRAINT ck_relation_target CHECK (
        (confidence IN ('EXACT', 'NAME_MATCH') AND to_symbol_id IS NOT NULL)
        OR (confidence = 'AMBIGUOUS' AND to_symbol_id IS NULL)
        OR (confidence = 'UNRESOLVED' AND to_symbol_id IS NULL))
);
CREATE INDEX ix_relation_from ON symbol_relation (project_id, from_symbol_id);
CREATE INDEX ix_relation_to ON symbol_relation (project_id, to_symbol_id);
CREATE INDEX ix_relation_source ON symbol_relation (source_file_id, source_line);

CREATE TABLE symbol_relation_candidate (
    relation_id  uuid NOT NULL REFERENCES symbol_relation (id) ON DELETE CASCADE,
    symbol_id    uuid NOT NULL REFERENCES symbol (id) ON DELETE CASCADE,
    PRIMARY KEY (relation_id, symbol_id)
);

CREATE TABLE file_dependency (
    id                uuid PRIMARY KEY,
    project_id        uuid NOT NULL REFERENCES project (id) ON DELETE CASCADE,
    from_file_id      uuid NOT NULL REFERENCES project_file (id) ON DELETE CASCADE,
    to_file_id        uuid REFERENCES project_file (id) ON DELETE CASCADE,
    raw_specifier     text NOT NULL CHECK (char_length(raw_specifier) <= 500),
    kind              text NOT NULL CHECK (kind IN ('IMPORT', 'STATIC_IMPORT', 'REEXPORT', 'DYNAMIC_IMPORT', 'SIDE_EFFECT', 'REQUIRE')),
    resolution        text NOT NULL CHECK (resolution IN ('RESOLVED', 'EXTERNAL', 'UNRESOLVED')),
    external_package  text,
    line              integer,
    CONSTRAINT ck_dependency_target CHECK (resolution <> 'RESOLVED' OR to_file_id IS NOT NULL)
);
CREATE INDEX ix_file_dependency_from ON file_dependency (from_file_id);
CREATE INDEX ix_file_dependency_to ON file_dependency (to_file_id);

CREATE TABLE route (
    id                 uuid PRIMARY KEY,
    project_id         uuid NOT NULL REFERENCES project (id) ON DELETE CASCADE,
    framework          text NOT NULL CHECK (framework IN ('SPRING_MVC', 'EXPRESS', 'NEXT_APP', 'NEXT_PAGES', 'NESTJS')),
    http_method        text,
    path               text NOT NULL CHECK (char_length(path) <= 500),
    handler_symbol_id  uuid REFERENCES symbol (id) ON DELETE SET NULL,
    file_id            uuid NOT NULL REFERENCES project_file (id) ON DELETE CASCADE,
    line               integer
);
CREATE INDEX ix_route_project ON route (project_id);

CREATE TABLE entry_point (
    id          uuid PRIMARY KEY,
    project_id  uuid  NOT NULL REFERENCES project (id) ON DELETE CASCADE,
    kind        text  NOT NULL CHECK (kind IN ('MAIN_METHOD', 'SPRING_BOOT_APP', 'PACKAGE_JSON_MAIN', 'PACKAGE_JSON_BIN',
                                               'PACKAGE_JSON_SCRIPT', 'NEXT_ROUTE', 'SERVER_BOOTSTRAP', 'NEST_BOOTSTRAP')),
    file_id     uuid  NOT NULL REFERENCES project_file (id) ON DELETE CASCADE,
    symbol_id   uuid  REFERENCES symbol (id) ON DELETE SET NULL,
    detail      jsonb NOT NULL DEFAULT '{}'
);

CREATE TABLE file_analysis_cache (
    content_sha256    char(64)    NOT NULL,
    language          text        NOT NULL,
    analyzer_version  text        NOT NULL,
    result            jsonb       NOT NULL,
    byte_size         integer     NOT NULL,
    created_at        timestamptz NOT NULL DEFAULT now(),
    last_used_at      timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (content_sha256, language, analyzer_version)
);
CREATE INDEX ix_analysis_cache_lru ON file_analysis_cache (last_used_at);
