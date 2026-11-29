# CodeMentor AI — Entity Relationships

Version 1.0 · 2026-11-29 · Companion to [DATABASE_DESIGN.md](DATABASE_DESIGN.md) (columns, constraints) and [INDEXING_STRATEGY.md](INDEXING_STRATEGY.md)

Diagrams are split by domain for readability. Crow's-foot notation: `||` exactly one, `o|` zero or one, `|{` one or more, `o{` zero or more.

## 1. Domain overview

```mermaid
flowchart LR
    subgraph Platform
        U[app_user]
        J[job / job_event]
        IK[idempotency_key]
        EE[error_event]
    end
    subgraph Repository
        P[project]
        F[project_file]
        S[symbol]
        R[symbol_relation]
    end
    subgraph Indexing
        IV[index_version]
        C[chunk]
        CE[chunk_embedding]
        EC[(embedding_cache)]
        FAC[(file_analysis_cache)]
    end
    subgraph Learning
        LP[learning_path]
        M[learning_module]
        T[topic]
        L[lesson]
    end
    subgraph Assessment
        Q[quiz]
        QQ[quiz_question]
        QA[quiz_attempt]
        AN[quiz_answer]
    end
    subgraph Progress
        TP[topic_progress]
        CM[concept_mastery]
        LS[learning_session]
        LE[learning_event]
    end
    subgraph AI
        RC[ai_runtime_config]
        MR[model_route]
        MP[model_profile]
        GL[ai_generation_log]
    end
    P --> F --> S --> R
    P --> IV --> C --> CE
    P --> LP --> M --> T --> L
    T --> Q --> QQ
    Q --> QA --> AN
    T --> TP
    U --> LP
    U --> QA
    U --> TP
    P --> LS --> LE
    C -. content hash .- EC
    F -. content hash .- FAC
```
Dotted links are **content-addressed** (no FK). Cache rows are shared across projects and purged when unreferenced.

## 2. Repository domain

```mermaid
erDiagram
    PROJECT ||--o{ PROJECT_LANGUAGE : "has"
    PROJECT ||--o{ PROJECT_FILE : "contains"
    PROJECT_FILE ||--o{ PROJECT_FILE : "parent_path (logical)"
    PROJECT ||--o{ PROCESSING_DIAGNOSTIC : "reports"
    PROJECT_FILE |o--o{ PROCESSING_DIAGNOSTIC : "about"
    JOB |o--o{ PROCESSING_DIAGNOSTIC : "raised by"
    PROJECT ||--o{ TECHNOLOGY : "uses"
    TECHNOLOGY ||--|{ TECHNOLOGY_EVIDENCE : "proven by"
    PROJECT_FILE ||--o{ TECHNOLOGY_EVIDENCE : "evidence in"
    PROJECT ||--o{ EXTERNAL_DEPENDENCY : "declares"
    PROJECT_FILE ||--o{ EXTERNAL_DEPENDENCY : "manifest"
    PROJECT_FILE ||--o{ SYMBOL : "declares"
    SYMBOL |o--o{ SYMBOL : "parent of"
    SYMBOL ||--o{ SYMBOL_RELATION : "from"
    SYMBOL |o--o{ SYMBOL_RELATION : "to"
    SYMBOL_RELATION ||--o{ SYMBOL_RELATION_CANDIDATE : "ambiguous targets"
    SYMBOL ||--o{ SYMBOL_RELATION_CANDIDATE : "candidate"
    PROJECT_FILE ||--o{ FILE_DEPENDENCY : "imports (from)"
    PROJECT_FILE |o--o{ FILE_DEPENDENCY : "imported (to)"
    PROJECT ||--o{ ROUTE : "exposes"
    SYMBOL |o--o{ ROUTE : "handles"
    PROJECT ||--o{ ENTRY_POINT : "starts at"
    PROJECT ||--o{ MODULE_NODE : "grouped into"
    MODULE_NODE ||--o{ MODULE_EDGE : "depends (from)"
    MODULE_NODE ||--o{ MODULE_EDGE : "depended (to)"
    MODULE_NODE |o--o{ PROJECT_FILE : "groups"

    PROJECT {
        uuid id PK
        text name
        text status
        text source_type
        char40 commit_sha
        char64 archive_sha256
        uuid active_index_version_id FK
        timestamptz last_opened_at
    }
    PROJECT_FILE {
        uuid id PK
        uuid project_id FK
        text kind
        text path
        text parent_path
        text language
        text role
        char64 sha256
        text ignore_reason
        text sensitive_reason
        text parse_status
    }
    SYMBOL {
        uuid id PK
        uuid file_id FK
        uuid parent_id FK
        text kind
        text name
        text qualified_name
        int start_line
        int end_line
        text_array roles
    }
    SYMBOL_RELATION {
        uuid id PK
        uuid from_symbol_id FK
        uuid to_symbol_id FK
        text kind
        text confidence
        text to_external
        int source_line
    }
```

## 3. Indexing & retrieval domain

```mermaid
erDiagram
    PROJECT ||--o{ INDEX_VERSION : "builds"
    PROJECT |o--o| INDEX_VERSION : "active version"
    INDEX_VERSION ||--o{ FILE_INDEX_STATE : "tracks"
    PROJECT_FILE ||--o{ FILE_INDEX_STATE : "state per version"
    INDEX_VERSION ||--o{ CHUNK : "contains"
    PROJECT_FILE ||--o{ CHUNK : "split into"
    SYMBOL |o--o{ CHUNK : "body of"
    CHUNK ||--o| CHUNK_EMBEDDING : "embedded as"
    VECTOR_INDEX_REGISTRY ||--o{ CHUNK_EMBEDDING : "indexes dim (logical)"
    PROJECT ||--o{ EXPLANATION : "caches"
    PROJECT ||--o{ CHAT_MESSAGE : "conversation"
    APP_USER ||--o{ CHAT_MESSAGE : "writes"

    INDEX_VERSION {
        uuid id PK
        uuid project_id FK
        text status
        text embedding_model
        int embedding_dim
        text chunker_version
    }
    CHUNK {
        uuid id PK
        uuid index_version_id FK
        uuid file_id FK
        uuid symbol_id FK
        text kind
        int start_line
        int end_line
        char64 content_sha256
        tsvector tsv
    }
    CHUNK_EMBEDDING {
        uuid chunk_id PK
        uuid project_id FK
        uuid index_version_id FK
        text model
        int dim
        vector embedding
    }
    EMBEDDING_CACHE {
        char64 content_sha256 PK
        text model PK
        int dim
        vector embedding
    }
    FILE_ANALYSIS_CACHE {
        char64 content_sha256 PK
        text language PK
        text analyzer_version PK
        jsonb result
    }
```
`EMBEDDING_CACHE` ↔ `CHUNK` (via `content_sha256` + model) and `FILE_ANALYSIS_CACHE` ↔ `PROJECT_FILE` (via `sha256`) are content-addressed. There's deliberately no FK.

## 4. Learning domain

```mermaid
erDiagram
    PROJECT ||--o{ LEARNER_PROFILE : "profiled"
    APP_USER ||--o{ LEARNER_PROFILE : "has"
    LEARNER_PROFILE ||--o{ LEARNER_FAMILIARITY : "rates"
    PROJECT ||--o{ CONCEPT_CANDIDATE : "suggests"
    CONCEPT_CANDIDATE ||--|{ CONCEPT_CANDIDATE_ANCHOR : "anchored at"
    PROJECT ||--o{ LEARNING_PATH : "has"
    APP_USER ||--o{ LEARNING_PATH : "follows"
    LEARNING_PATH ||--|{ LEARNING_MODULE : "ordered modules"
    LEARNING_MODULE ||--|{ TOPIC : "ordered topics"
    TOPIC ||--|{ TOPIC_CONCEPT : "teaches"
    TOPIC ||--o{ TOPIC_PREREQUISITE : "requires"
    TOPIC ||--o{ TOPIC_PREREQUISITE : "required by"
    TOPIC ||--o{ TOPIC_ANCHOR : "anchored at"
    PROJECT_FILE ||--o{ TOPIC_ANCHOR : "anchor file"
    TOPIC ||--o{ LESSON : "versions"
    LESSON ||--o{ LESSON_REFERENCE : "cites"
    PROJECT_FILE ||--o{ LESSON_REFERENCE : "referenced"

    LEARNING_PATH {
        uuid id PK
        uuid project_id FK
        uuid user_id FK
        text status
        jsonb profile_snapshot
    }
    TOPIC {
        uuid id PK
        uuid module_id FK
        uuid path_id FK
        smallint position
        text title
        text_array objectives
        text difficulty
        smallint est_minutes
        bool optional
    }
    TOPIC_PREREQUISITE {
        uuid topic_id PK
        uuid prerequisite_topic_id PK
    }
    LESSON {
        uuid id PK
        uuid topic_id FK
        int version
        text status
        text depth
        jsonb sections
    }
    LESSON_REFERENCE {
        uuid id PK
        uuid lesson_id FK
        text kind
        uuid file_id FK
        uuid symbol_id FK
        int start_line
        int end_line
    }
```

## 5. Assessment & progress domain

```mermaid
erDiagram
    TOPIC |o--o{ QUIZ : "assessed by"
    PROJECT ||--o{ QUIZ : "has"
    QUIZ ||--|{ QUIZ_QUESTION : "contains"
    QUIZ_QUESTION ||--|{ QUIZ_QUESTION_CONCEPT : "tests"
    QUIZ_QUESTION ||--o{ QUIZ_QUESTION_REFERENCE : "evidence"
    QUIZ ||--o{ QUIZ_ATTEMPT : "attempted"
    APP_USER ||--o{ QUIZ_ATTEMPT : "takes"
    QUIZ_ATTEMPT ||--|{ QUIZ_ANSWER : "answers"
    QUIZ_QUESTION ||--o{ QUIZ_ANSWER : "answered"
    QUIZ_ANSWER ||--o{ ANSWER_EVALUATION : "graded by"
    QUIZ_ANSWER |o--o| ANSWER_EVALUATION : "final evaluation"
    TOPIC ||--o{ TOPIC_PROGRESS : "progress"
    APP_USER ||--o{ TOPIC_PROGRESS : "owns"
    PROJECT ||--o{ CONCEPT_MASTERY : "mastery"
    APP_USER ||--o{ CONCEPT_MASTERY : "owns"
    PROJECT ||--o{ LEARNING_SESSION : "studied in"
    APP_USER ||--o{ LEARNING_SESSION : "studies"
    LEARNING_SESSION |o--o{ LEARNING_EVENT : "groups"
    PROJECT ||--o{ LEARNING_EVENT : "history"
    TOPIC |o--o{ LEARNING_EVENT : "about"

    QUIZ_QUESTION {
        uuid id PK
        uuid quiz_id FK
        text type
        text difficulty
        text prompt
        jsonb expected_answer
        jsonb rubric
        text hint
        jsonb mutation
    }
    QUIZ_ANSWER {
        uuid id PK
        uuid attempt_id FK
        uuid question_id FK
        jsonb answer
        numeric score
        text confidence
        bool disputed
        uuid final_evaluation_id FK
    }
    ANSWER_EVALUATION {
        uuid id PK
        uuid answer_id FK
        text grader_type
        jsonb criteria
        numeric discrete_score
        bool is_second_opinion
    }
    TOPIC_PROGRESS {
        uuid topic_id PK
        uuid user_id PK
        text status
        text source
    }
    CONCEPT_MASTERY {
        uuid project_id PK
        uuid user_id PK
        text concept_key PK
        numeric score
        text band
        int evidence_count
    }
    LEARNING_SESSION {
        uuid id PK
        uuid user_id FK
        uuid project_id FK
        timestamptz started_at
        timestamptz ended_at
        int active_seconds
    }
```

## 6. AI & platform domain

```mermaid
erDiagram
    AI_RUNTIME_CONFIG {
        smallint id PK
        text ollama_base_url
        text memory_mode
        text keep_alive
        bigint memory_ceiling_bytes
        smallint max_concurrent_generations
    }
    MODEL_ROUTE {
        text task_type PK
        text model_name
        text fallback_model
        int num_ctx
        int num_predict
        int embedding_dim
    }
    MODEL_PROFILE {
        text model_name PK
        text digest
        text_array capabilities
        int context_length
        int verified_embedding_dim
        jsonb observed_resident
    }
    AI_GENERATION_LOG {
        uuid id PK
        uuid project_id FK
        text task_type
        text model
        text outcome
        int total_ms
    }
    PROJECT |o--o{ AI_GENERATION_LOG : "metrics (SET NULL)"
    MODEL_ROUTE }o..o| MODEL_PROFILE : "model_name (logical, no FK)"
    PROJECT |o--o{ JOB : "runs"
    JOB ||--o{ JOB_EVENT : "logs"
```

## 7. Relationship catalogue (key cardinalities)

| Parent | Child | Cardinality | FK delete rule | Why |
|---|---|---|---|---|
| project | project_file, symbol, chunk, index_version, learning_path, quiz, learning_event, … | 1 : N | CASCADE | Project is the root aggregate (ADR-13) |
| project | index_version (active) | 1 : 0..1 | SET NULL (deferrable) | Swap pointer. Circular reference resolved by a deferred FK |
| project_file | symbol, chunk, technology_evidence, topic_anchor, lesson_reference, quiz_question_reference | 1 : N | CASCADE | Files live as long as the project. IDs are stable |
| symbol | symbol_relation (from) | 1 : N | CASCADE | Relations rebuilt with symbols |
| symbol | chunk.symbol_id, topic_anchor, lesson_reference, quiz_question_reference, route.handler, entry_point | 1 : N | **SET NULL** | Symbols are re-created on re-analysis. Learning data keeps file + lines and re-links by `qualified_name` |
| index_version | chunk, chunk_embedding, file_index_state | 1 : N | CASCADE | Version deletion drops its data |
| chunk | chunk_embedding | 1 : 0..1 | CASCADE | |
| learning_path | learning_module | 1 : N (≥ 1) | CASCADE | |
| learning_module | topic | 1 : N (≥ 1) | CASCADE | |
| topic | topic_prerequisite (both sides) | N : M | CASCADE | Self-referencing join table |
| topic | lesson | 1 : N (versions) | CASCADE | One READY per topic (partial unique) |
| topic | quiz | 1 : N | CASCADE | |
| quiz | quiz_attempt | 1 : N | CASCADE | Retakes = new attempts |
| quiz_attempt | quiz_answer | 1 : N | CASCADE | One answer per question (unique) |
| quiz_answer | answer_evaluation | 1 : N | CASCADE | History of grading runs |
| quiz_answer | answer_evaluation (final) | 1 : 0..1 | SET NULL (deferrable) | Pointer to the decisive run |
| topic | topic_progress | 1 : 0..1 per user | CASCADE | Upserted |
| learning_session | learning_event | 1 : N | SET NULL | History survives session cleanup |
| app_user | learner tables | 1 : N | CASCADE | Future "delete my data" |
| model_route | model_profile | logical | none | Models may disappear. Availability checked at runtime |

## 8. Deletion behaviour matrix

| Action | Deleted | Kept | Extra steps |
|---|---|---|---|
| **Delete project** (FR-019) | Everything with `project_id` (cascade): files, analysis, index, explanations, chat, learning, quizzes, progress, history, sessions, jobs | `ai_generation_log` rows (project_id → NULL, content-free) | After commit: delete workspace dir. Purge `file_analysis_cache` / `embedding_cache` rows unreferenced by remaining projects |
| **Re-analysis** | symbols, relations, deps, technologies, routes, entry points, modules, diagnostics (analysis stage), concept candidates | project_file rows (updated), learning data (symbol FKs → NULL, re-linked by qualified name) | Lessons/anchors re-validated. Invalid anchors flagged for regeneration |
| **Re-index / model change** | New version built. Old version deleted after swap | Old version searchable until swap | `STALE` marking on model change |
| **Generate new path** | — | Previous path → ARCHIVED with its topics, lessons, quizzes, progress | Single transaction |
| **Regenerate lesson** | Superseded versions beyond the last 3 | Current until new READY | |
| **Reset progress** (FR-118) | topic_progress, concept_mastery, quiz_attempt (+answers, evaluations), learning_event, learning_session for project+user | Paths, lessons, quizzes | Typed confirmation |
| **Clear chat** | chat_message for the project | — | Confirmation |
| **Retention jobs** | Old jobs/events (30 d), generation logs (90 d), error events (> 500), stale explanations (90 d unused), expired idempotency keys, cache LRU overflow | Everything learner-facing | Scheduled daily |

## 9. Lifecycle state machines

```mermaid
stateDiagram-v2
    direction LR
    state "project.status" as P {
        [*] --> IMPORTING
        IMPORTING --> ANALYZING
        ANALYZING --> INDEXING
        INDEXING --> READY
        INDEXING --> PARTIAL: indexing failed/cancelled
        PARTIAL --> INDEXING: resume
        READY --> ANALYZING: re-analyze
        IMPORTING --> FAILED
        ANALYZING --> FAILED
    }
```
```mermaid
stateDiagram-v2
    direction LR
    state "index_version.status" as I {
        [*] --> BUILDING
        BUILDING --> READY: complete (swap)
        BUILDING --> FAILED
        READY --> STALE: embedding model changed
        READY --> SUPERSEDED: newer version READY
        STALE --> SUPERSEDED: re-index READY
    }
```
```mermaid
stateDiagram-v2
    direction LR
    state "learning_path.status" as LP {
        [*] --> GENERATING
        GENERATING --> ACTIVE
        GENERATING --> FAILED
        ACTIVE --> ARCHIVED: new path activated
    }
    state "lesson.status" as L {
        [*] --> L_GEN: GENERATING
        L_GEN --> L_READY: READY
        L_GEN --> L_FAILED: FAILED
        L_READY --> L_SUP: SUPERSEDED (newer READY)
    }
```
```mermaid
stateDiagram-v2
    direction LR
    state "quiz_attempt.status" as A {
        [*] --> IN_PROGRESS
        IN_PROGRESS --> GRADED: only objective questions
        IN_PROGRESS --> GRADING: has free-text answers
        GRADING --> GRADED
        GRADING --> PARTIALLY_PENDING: AI unavailable / invalid output
        PARTIALLY_PENDING --> GRADING: evaluate now
    }
```
