# CodeMentor AI — Repository Processing & Code Intelligence

Version 1.0 · 2026-11-29 · Part of the [architecture set](SYSTEM_ARCHITECTURE.md) · Implements PRD Modules 1–3 (FR-001–FR-048)

## 1. Pipeline overview

```mermaid
flowchart LR
    subgraph ingestion[ingestion]
        A[Intake<br/>ZIP upload / GitHub archive] --> B[Validate<br/>signature, size, URL]
        B --> C[Extract<br/>SafeZipExtractor]
        C --> D[Inventory & filter<br/>ignore rules, binary, size]
        D --> E[Security scan<br/>sensitive names, secrets, masking]
    end
    subgraph analysis[analysis + codeintel]
        E --> F[Language detection<br/>+ file roles]
        F --> G[Parse per file<br/>LanguageAnalyzer]
        G --> H[Cross-file resolution<br/>imports, inheritance, calls]
        H --> I[Project facts<br/>technologies, entry points,<br/>routes, module graph, metrics]
    end
    subgraph indexing[indexing]
        I --> J[Chunk<br/>syntax-aware]
        J --> K[FTS vectors]
        J --> L[Embed<br/>bge-m3, cached]
        K --> M[Index version READY<br/>atomic swap]
        L --> M
    end
    M --> N([Project READY])
```

**Job stages** (one `IMPORT_PIPELINE` job, PRD FR-017): `QUEUED → EXTRACTING → SCANNING → ANALYZING → INDEXING → READY`, with terminal `FAILED` / `CANCELLED`. The project becomes **partially usable** as soon as ANALYZING completes: Overview, explorer, and keyword search work while embeddings run (FR-035).

| Stage | Module | Output | Typical progress unit |
|---|---|---|---|
| EXTRACTING | ingestion | Files under `projects/{id}/source` | bytes / entries |
| SCANNING | ingestion → project | `project_file` rows with flags | files |
| ANALYZING | analysis | symbols, relations, deps, technologies, entry points, routes, module graph | files parsed, then "resolving" |
| INDEXING | indexing | `index_version` + `chunk` rows with tsv + embeddings | chunks embedded |

## 2. Import

### 2.1 ZIP intake (FR-001, FR-002)
1. `POST /api/v1/imports/zip` (multipart, streamed to `projects/{id}/tmp/upload.zip`). Spring multipart max size = configured limit. The upload is aborted at the limit, without buffering the whole file in memory.
2. Verify the ZIP signature (`PK\x03\x04` or an empty archive `PK\x05\x06`) on the first bytes. Compute SHA-256 while streaming (`archive_sha256`, used for duplicate detection, FR-020).
3. Create the `project` (status `IMPORTING`) and `job` (`IMPORT_PIPELINE`), then return `202 Accepted`.

### 2.2 GitHub intake (FR-007–FR-009)
1. **Validate the URL syntactically** (SECURITY_ARCHITECTURE §5): exact host `github.com`, `https` only, owner/repo pattern, optional `/tree/{ref}`. Anything else is rejected before network I/O.
2. Resolve the ref → commit SHA: `GET https://api.github.com/repos/{owner}/{repo}` (default branch) and `GET /repos/{owner}/{repo}/commits/{ref}` (SHA). These are unauthenticated. `User-Agent: CodeMentor-AI` (generic, no user data).
3. Download: `GET https://api.github.com/repos/{owner}/{repo}/zipball/{sha}`. Redirects are followed **only** to `https://codeload.github.com/...`. Download is streamed with the same byte limit and hashing as ZIP intake.
4. Errors map to stable codes: `GITHUB_NOT_FOUND` (404, also private repos), `GITHUB_RATE_LIMITED` (403/429 with `X-RateLimit-Reset`), `IMPORT_TOO_LARGE`, `GITHUB_UNAVAILABLE` (network/5xx).
5. GitHub zipballs wrap content in a top-level `{owner}-{repo}-{sha}/` folder, which is stripped during extraction.

No `git` binary is used: no hooks, submodules, LFS, or `.gitattributes` filters. Submodule directories appear empty (documented limitation).

### 2.3 Extraction (FR-003–FR-006): `SafeZipExtractor`
Uses `java.util.zip.ZipInputStream` / `ZipFile` with these rules, applied per entry, **before** writing any byte:

```
for each entry:
  name := normalize(entry.name)              # '\' → '/', strip leading './', reject NUL
  reject if name is absolute, has drive letter (C:), starts with '/', or contains '..' segment
  target := projectRoot.resolve(name).normalize()
  reject if !target.startsWith(projectRoot)  # zip-slip
  skip (and record) if entry is symlink (unix mode 0120000 in extra field) or not a regular file/dir
  entriesSeen++ ; reject if > maxEntries
  stream copy with counters:
      bytesWritten(entry) ; totalBytes
      abort if totalBytes > maxUncompressed
      abort if bytesWritten(entry) / max(entry.compressedSize, 1) > maxRatio (once ≥ 1 MB written)
  nested archives (.zip/.jar/.war/.tar/.gz/.7z/.rar) are written as-is but never opened
```
- Any rejection fails the whole import: delete `projects/{id}` recursively and the project's DB rows, and record the error code (`ZIP_UNSAFE_PATH`, `ZIP_TOO_MANY_ENTRIES`, `ZIP_TOO_LARGE`, `ZIP_BOMB_SUSPECTED`, `ZIP_INVALID`).
- Extracted files are written with mode `0644` (no execute bit). Directories `0755`. After SCANNING, the `source` directory is treated as read-only by the application. Nothing writes there again.
- File names that aren't valid on the host filesystem (e.g. reserved names on Windows) are skipped and reported.

### 2.4 Inventory & filtering (FR-010–FR-012)
Walk `source/` with `Files.walkFileTree` (`NOFOLLOW_LINKS`). For each file, create a `project_file`:

| Check | Rule | Result |
|---|---|---|
| Default ignore | path segment in `{.git, node_modules, target, build, dist, out, .next, coverage, .gradle, .idea, .vscode, __pycache__, vendor}` or `*.min.js`, `*.map` | `is_ignored`, `ignore_reason=DEFAULT_RULE` |
| `.gitignore` (S) | root `.gitignore` patterns (JGit's `IgnoreNode`, parse only) | `is_ignored`, `ignore_reason=GITIGNORE` |
| Binary | NUL byte in first 8 KB, or known binary extension | `is_binary` |
| Size | > `max-file-bytes` (1 MB) | `is_ignored`, `ignore_reason=TOO_LARGE` |
| Encoding | UTF-8 decode. Fallback detection (UTF-16 BOM, ISO-8859-1). Undecodable → binary | `diagnostic` |
| Lockfiles | `package-lock.json`, `pnpm-lock.yaml`, `yarn.lock` | ignored for indexing, still read for technology detection |

Ignored files stay in the tree (visible, marked) but are excluded from parsing, chunking, and embeddings.

### 2.5 Security scan (FR-013–FR-015)
Runs on every non-binary file not excluded by size (including ignored ones, since the viewer can still open them). See SECURITY_ARCHITECTURE §6 for rules.
- **Sensitive file** (name rule, or content rule with high severity such as a private key block): `is_sensitive=true`, `sensitive_reason`. Never chunked, embedded, sent to an LLM, or returned in full by the content API.
- **Masked ranges** (individual secret values in otherwise normal files): stored as `masked_ranges` `[{line, startCol, endCol, rule}]`. The content API and the chunker replace those spans with `«masked:rule»` before the text leaves the `project`/`indexing` modules.

## 3. Language detection & file roles (FR-021, FR-022, FR-024)
- Extension map first (`.java`, `.js/.mjs/.cjs/.jsx`, `.ts/.mts/.cts/.tsx`, …). Shebang for extensionless files (`#!/usr/bin/env node` → JavaScript). `.js` files containing JSX are detected by the parser (Tree-sitter JS grammar handles JSX).
- **Role** by path conventions: `src/test/**`, `**/__tests__/**`, `*.test.*`, `*.spec.*` → TEST. Manifests/config (`pom.xml`, `package.json`, `*.yml`, `tsconfig.json`, `.env.example`) → CONFIG/BUILD. `*.md`, `docs/**` → DOCS. Images/fonts → ASSET. Recognised code otherwise → SOURCE.
- LOC = non-blank lines (comment-aware counting for Java/JS/TS via the parser's comment nodes).

## 4. Parsing & symbol extraction

### 4.1 Analyzer contract (`codeintel`)
```java
public interface LanguageAnalyzer {
    Set<Language> languages();
    String version();                       // bump when output changes → invalidates file_analysis_cache
    FileAnalysis analyze(SourceFile file);  // pure: path + text in, facts out; must not throw for bad syntax
}

public record FileAnalysis(
    List<SymbolDecl> symbols,          // with local ids, parent ids, line ranges, modifiers, annotations, signature
    List<ImportDecl> imports,          // raw specifiers + imported names + kind
    List<ExportDecl> exports,          // JS/TS
    List<ReferenceDecl> references,    // unresolved candidate relations: calls, type uses, extends, implements
    List<RouteDecl> routes,            // framework routes found syntactically
    List<Diagnostic> diagnostics,      // syntax errors, unsupported constructs, timeouts
    Map<String,Object> fileFacts       // e.g. "use client", package name, default export
) {}
```
- Per-file limits: parse timeout 5 s, max file size 1 MB (from inventory). On timeout or exception: an empty analysis + diagnostic, and the file is chunked by lines (FR-032).
- Runs in `analysisPool` (cores/2). Results are cached by `(content_sha256, language, analyzer.version())` in `file_analysis_cache` (§7).

### 4.2 Java (JavaParser)

| Construct | Extracted | Notes |
|---|---|---|
| Package | `package` declaration → file fact + module key | |
| Imports | single-type, on-demand (`.*`), static | Raw FQNs |
| Types | class, interface, enum, record, annotation type, nested/inner types | `qualified_name` = package + nesting |
| Members | methods (name, params with declared types, return type, throws), constructors, fields (declared type), enum constants, record components | Line ranges from AST positions |
| Annotations | every annotation on types/members/params with literal attribute values | Stored as JSON (`{"name":"GetMapping","values":{"value":"/pets/{id}"}}`) |
| Modifiers | visibility, static, abstract, final, default | |
| Javadoc | first sentence + full text (trimmed) | Used as evidence, not trusted as fact |
| Inheritance | `extends` / `implements` type names as written | Resolved in §5 |
| Method calls | each `MethodCallExpr`: scope expression text, method name, argument count, enclosing method | Resolved in §5 (basic, confidence-labelled) |
| Object creation | `new Type(...)` | → `INSTANTIATES` reference |
| Type uses | field/param/return/local declared types | → `HAS_FIELD_OF_TYPE`, `RETURNS`, injection detection |

**Spring-specific (where feasible):**
- Stereotypes: `@SpringBootApplication`, `@RestController`, `@Controller`, `@Service`, `@Repository`, `@Component`, `@Configuration`, `@ControllerAdvice` → symbol role tags + layer classification.
- Routes: class-level `@RequestMapping` + method-level `@GetMapping/@PostMapping/@PutMapping/@DeleteMapping/@PatchMapping/@RequestMapping(method=…)` → `RouteDecl` with the concatenated path when attribute values are string literals or constant references in the same file. Otherwise the path is recorded as `"<dynamic>"`.
- Injection: constructor parameters of stereotype classes, `@Autowired`/`@Inject` fields and setters → `INJECTS` references (type names).
- Beans: `@Bean` methods in `@Configuration` classes → `PROVIDES_BEAN` (return type).
- JPA: `@Entity`, `@Table`, `@Id`, `@OneToMany/@ManyToOne/@OneToOne/@ManyToMany` → `MAPS_ENTITY` + entity relationship edges. Spring Data repositories: interfaces extending `JpaRepository<E, ID>` / `CrudRepository<E, ID>` → `REPOSITORY_FOR(E)`.
- Cross-cutting: `@Transactional`, `@PreAuthorize`, `@Valid` recorded as annotations (concept rules use them).
- **Lombok:** `@Data`, `@Getter`, `@Setter`, `@Builder`, `@RequiredArgsConstructor`, `@AllArgsConstructor` → **synthetic** symbols (generated getters/setters/constructor) marked `synthetic=true`, so calls to `getName()` and constructor injection still resolve. These are never cited as source lines (they have the annotation's line as evidence).

### 4.3 JavaScript & TypeScript (Tree-sitter)
Grammars: `tree-sitter-javascript` (includes JSX), `tree-sitter-typescript` (`typescript` and `tsx` dialects). Extraction is via Tree-sitter **queries** (`.scm` files under `codeintel/src/main/resources/queries/{lang}/`), so patterns are declarative and testable.

| Construct | Extracted | Notes |
|---|---|---|
| Module | each file is a module. `"use client"`/`"use server"` directives as file facts | |
| Imports | ES `import` (default, named, namespace, side-effect, type-only), `export … from` re-exports, CommonJS `require('x')` with literal argument, dynamic `import('x')` with literal argument | Non-literal specifiers → `UNRESOLVED` with diagnostic |
| Exports | named, default, `export =`, `module.exports =` / `exports.x =` (CommonJS, literal forms) | `exported` flag on symbols |
| Classes | class declarations/expressions assigned to identifiers, `extends`, `implements` (TS), methods, fields, accessors | |
| Functions | function declarations, arrow functions / function expressions assigned to `const/let/var` or object properties, async/generator flags | |
| Types (TS) | interfaces, type aliases, enums, declared signatures. Generic params kept as text | |
| React components | functions/arrow functions with capitalised names whose body returns JSX. Class components extending `React.Component`/`Component` | Role tag `REACT_COMPONENT` |
| JSX usage | `<Capitalised …>` elements → `RENDERS` references | Resolved via imports |
| Hooks | calls to `use[A-Z]*` → `USES_HOOK` references (built-in or custom) | Concept rules (useEffect → side effects) |
| Calls | `call_expression` with callee identifier or member expression (`obj.method`), argument count, enclosing function | Resolved in §5 |

**Framework patterns:**
- **Express:** `app|router.(get|post|put|delete|patch|use)('<literal>', handler…)` → `RouteDecl` (handler resolved if identifier). `express()` / `express.Router()` instances tracked within the file.
- **Next.js:** App Router: `app/**/page.(tsx|jsx|ts|js)`, `layout.*`, `route.*` (exported `GET/POST/…` functions), `loading.*`, `error.*`. Route path derived from folders (`(group)` segments dropped, `[id]` → `:id`). Pages Router: `pages/**` and `pages/api/**`.
- **NestJS:** `@Controller('x')`, `@Get(':id')` etc. → routes. `@Injectable()` → service role. Constructor parameter types → `INJECTS`.
- **React:** components, hooks, context providers (`createContext`), props types.

**Implemented (Phase 4d, analyzer `jsts-1`), differences from the plan above:**
- **Typed tree walk instead of `.scm` queries.** Facts need nesting and enclosing scopes: which function a call is in, which class owns a decorator, which handler a route registration names. Queries can't express those without post-processing, so `JsTsAnalyzer` walks the syntax tree that `TreeSitterParser` copies out of the native tree. Construct coverage is tested per language (`JsTsAnalyzerTest`).
- **Import bindings and exports travel in `fileFacts`:**
  - `binding:<local>` = `<specifier>|<imported>`;
  - `export:<name>`, `reexport:<name>`, `reexportall:<n>`;
  - `directive`, `next:route`, `entry:server`, `entry:nest`.

  `JsResolver` turns these into EXACT edges.
- **Express:**
  - App and router instances come from `express()`, `express.Router()`, `Router()` or `http(s).createServer()`, including inside functions such as `createApp()`.
  - A `.listen()` call whose first argument is a number or names a port marks a server start.
  - A handler that isn't a function in the same file (an imported function, `controller.list`) is recorded by name and resolved through imports.
  - `app.use('/api/x', router)` with another module's router **composes the mount prefix** onto that module's routes (one level), and the mount itself isn't listed as a route.
- **Next.js:** file-system routes count only when Next.js is detected as a dependency.
- **NestJS:** `@Module({ imports: [...] })` arrays aren't turned into relations yet. The module graph still gets the edge from the import.
- **Not extracted:**
  - functions nested inside other functions (their calls count for the enclosing function);
  - object-literal methods;
  - `router.route('/x').get(h)` chains;
  - computed property names.

### 4.4 Non-parsed files
Markdown (headings → sections for chunking), JSON/YAML/properties (top-level keys only for technology/config facts), SQL, HTML, CSS, Dockerfile, shell. These are classified and chunked by structure or windows, but no symbols are extracted.

## 5. Cross-file resolution (relationships)

**Principle (PRD + ADR-11):** resolve what can be resolved reliably from syntax plus the project's own symbol table. Label every relationship with a confidence. **Never invent edges.**

| Confidence | Meaning | UI treatment |
|---|---|---|
| `EXACT` | Determined syntactically with an unambiguous target (e.g. explicit import + `extends`, relative import path that exists) | Shown as fact |
| `NAME_MATCH` | Unique match by name + context (e.g. method name + arity on the declared type of the receiver) | Shown, with a subtle "inferred" marker |
| `AMBIGUOUS` | Several candidates (overloads with the same arity, multiple same-named types) | Shown as "one of: …", not used as a definitive fact in explanations |
| `UNRESOLVED` / external | Target outside the project or not determinable | Listed as external/unknown, never invented |

### 5.1 Import resolution
- **Java:** build an index `FQN → file` from package + type declarations. Single-type imports resolve exactly. On-demand imports resolve per referenced simple name. Same-package types resolve implicitly. `java.*`, `jakarta.*`, and types from manifest dependencies are EXTERNAL.
- **JS/TS:** relative specifiers resolved with the extension order `.ts, .tsx, .d.ts, .js, .jsx, .mjs, .cjs` and `/index.*`. `tsconfig.json`/`jsconfig.json` `baseUrl` + `paths` (including `extends` chains within the project, JSON with comments). Monorepo workspace packages (`package.json` `workspaces` / `pnpm-workspace.yaml`) map package names to local folders. Bare specifiers otherwise → EXTERNAL with package name (matched against `external_dependency`).

### 5.2 Inheritance
`extends`/`implements` names are resolved via the file's imports + same package/module → EXACT. Unresolvable → external (e.g. `JpaRepository`). The reverse edges ("implemented by", "subclasses") come from the same table.

### 5.3 Calls (basic)
**Java**
1. Unqualified `foo(...)` → method `foo` with matching arity in the enclosing class, then in superclasses within the project → EXACT if unique, AMBIGUOUS if several overloads share the arity.
2. `this.foo()` / `super.foo()` → same as above, scoped.
3. `x.foo()` where `x` is a field, parameter, or local with a **declared** type `T` (not `var`) → resolve `T` (imports) → method `foo`/arity on `T` or its project supertypes → NAME_MATCH. If `T` is an interface, the edge targets the interface method, and "implementations" are available via inheritance edges (no dispatch resolution).
4. `Type.staticFoo()` with `Type` an imported/project type → EXACT/NAME_MATCH.
5. Chained calls (`a.b().c()`), `var`-typed receivers, lambdas, and method references → resolve the first segment only where rule 3 applies. Otherwise UNRESOLVED.

**JS/TS**
1. Callee identifier bound to an import → resolve to the imported module's exported symbol (named/default) → EXACT. To a local function in the same file → EXACT.
2. `ns.fn()` where `ns` is a namespace import → exported `fn` of that module → EXACT.
3. `this.method()` inside a class → method of that class (or project superclass) → NAME_MATCH.
4. `obj.method()` with any other receiver → UNRESOLVED (no type inference). Exception (TS): a receiver that is a constructor parameter or field with an explicit type annotation naming a project class → NAME_MATCH.
5. JSX `<Comp/>` → resolved like identifiers (rule 1) → `RENDERS`.

**Explicitly not supported** (documented in the UI's "About analysis" help): type inference, generics resolution, overload resolution by argument types, virtual dispatch, reflection, Spring bean resolution by qualifier/profile, dependency-injection wiring through XML/config, dynamic `require`, runtime-computed routes, decorators' runtime effects, cross-language links (frontend `fetch` → backend route), and call graphs into external libraries.

### 5.4 Project-level facts
- **Technologies (FR-023):** `TechnologyRule`s over manifests (`pom.xml` parsed as XML, including `<parent>` Spring Boot version; `build.gradle(.kts)` via regex on dependency declarations (no Gradle execution); `package.json` dependencies/devDependencies; config files present) → technology + version + evidence (file, line) + confidence.
- **Entry points (FR-031):** `public static void main(String[])`, `@SpringBootApplication`, `package.json` `main`/`bin`/`scripts` (as data), Next.js route files, files calling `.listen(` on an Express/HTTP server instance, NestJS `NestFactory.create`.
- **Module graph (FR-030):** Java → package nodes (collapsed to a configurable depth, default 3 segments below the common root). JS/TS → top-level directories under `src/` (or the project root), plus workspace packages. Edges are aggregated file dependencies with weights. Metrics: fan-in, fan-out, PageRank-style centrality (20 iterations), file count, LOC.
- **Layers (FR-044):** heuristic classification of modules/files into `controller/route → service → repository/data → entity/model`, `page/layout → component → hook → lib/api` from stereotypes, directory names, and framework facts. Unclassified stays "other". The UI labels layers as detected.
- **Complexity indicators (FR-046, S):** per method/function: lines, approximate cyclomatic complexity (1 + count of `if/for/while/case/catch/&&/||/?:` nodes), parameter count. Per file: LOC, symbol count. Top-N lists only. Labelled "indicators".

## 6. Parser technology & fallback

### 6.1 Java: JavaParser
Language level set to the newest supported (Java 21 syntax, records, sealed types, pattern matching, text blocks). `LexicalPreservingPrinter` isn't needed. No symbol solver (ADR-11): our own resolution (§5) is faster, works without dependency JARs, and is explicit about confidence.

### 6.2 JS/TS: Tree-sitter (JNI)
`io.github.bonede:tree-sitter` + grammar artifacts (`tree-sitter-javascript`, `tree-sitter-typescript`) bundling native libraries for macOS arm64/x64, Linux x64/arm64, and Windows x64. One `Parser` per thread (parsers aren't thread-safe). Trees are closed after use (native memory).

### 6.3 M4 spike (must pass before building the JS/TS analyzer)
1. Load and parse JS, TS, and TSX samples on macOS arm64 natively and inside the backend Docker image (linux/arm64 and linux/amd64).
2. Run all queries in `queries/` against fixtures. Measure throughput (target ≥ 200 files/s for typical files).
3. Run a 10 000-file memory soak test for native memory leaks.

### 6.4 Fallback (if the spike fails)
A bundled Node script (`backend/tools/ts-extractor/`, shipped with the app, versioned, no runtime `npm install`). It uses the TypeScript compiler API `ts.createSourceFile` (**parse only**, no program, no type-check, no project config execution). It's invoked via `ProcessBuilder` with a fixed argument vector (no shell). It reads `{path, text}` JSON lines on stdin and writes `FileAnalysis` JSON lines on stdout, inside a long-lived worker process with per-file timeouts. It implements the same `LanguageAnalyzer` interface, so nothing else changes. Requires Node on the host (already a dev prerequisite) or inside the backend image.

## 7. Chunking (FR-033)

| File kind | Strategy |
|---|---|
| Java/JS/TS with symbols | One chunk per method/function/constructor. Small classes/interfaces (≤ 400 tokens) as one chunk. Large symbols are split at statement boundaries into ≤ 400-token windows with 2–5 lines of overlap. Class "header" chunk (declaration, fields, annotations) for every class |
| Code with parse failure | 60-line windows, 10-line overlap |
| Markdown | By heading sections, then windows |
| Config (YAML/JSON/properties/XML manifests) | By top-level key/section, max 400 tokens |
| Other text | 60-line windows |

Each chunk stores `header` (e.g. `// File: src/main/java/.../PetService.java · class PetService · method save(Pet)`), `content` (masked), line range, language, kind, `symbol_id`, `content_sha256` (of header + content), and `token_estimate`. **Embedding input** = header + content. **FTS input** = path tokens + symbol names split into words (`getPetById` → `get pet by id getpetbyid`) + content, built with a custom `simple`-based text-search configuration plus an application-side identifier splitter.

## 8. Embedding & indexing (FR-034, FR-039)

```mermaid
sequenceDiagram
    participant IX as indexing
    participant DB as PostgreSQL
    participant AI as ai (Ollama)
    IX->>DB: create index_version(BUILDING, model=bge-m3, dim)
    IX->>DB: insert chunks (embedding NULL), tsv
    loop batches of 32 chunks
        IX->>DB: lookup embedding_cache(content_sha256, model)
        alt cache hit
            IX->>DB: copy vector into chunk
        else miss
            IX->>AI: POST /api/embed (inputs[32])
            AI-->>IX: vectors
            IX->>DB: update chunks + insert embedding_cache
        end
        IX->>DB: job progress (chunksEmbedded/total, throughput)
    end
    IX->>DB: tx: index_version → READY, project.active_index_version_id = new, old → (deleted async)
```

- **Dimension handling:** probe the embedding model once (embed `"dimension probe"`) and store `embedding_dim` on the index version and on each chunk. `chunk.embedding` is an untyped `vector` column. Indexing uses pgvector's documented expression + partial index pattern: `CREATE INDEX … USING hnsw ((embedding::vector(1024)) vector_cosine_ops) WHERE embedding_dim = 1024`. Queries use the same cast and predicate. The MVP ships the 1024 index (bge-m3). Selecting a model with another dimension creates the matching partial index through a managed DDL step in the `indexing` module (fixed template, dimension validated as an integer from the probe, 1–4096).
- **Model change:** marks versions `STALE`. They stay searchable, because query embedding always uses the *version's* model, until a re-index completes.
- **Throughput & backpressure:** one in-flight embed request at a time (bge-m3 is GPU-bound). Batch size adapts down on timeout (32 → 16 → 8).
- **Keyword-first availability:** chunks + `tsv` are committed before embedding starts, so keyword search works immediately (FR-035). Semantic results include only embedded chunks, and the UI shows "semantic index x% complete".
- **Atomic swap (FR-039):** search always reads `project.active_index_version_id`. A new version becomes active in one transaction. The previous version stays active until then. Old versions are deleted asynchronously after the swap.

## 9. Processing status & failure recovery

| Failure | Behaviour |
|---|---|
| Validation/extraction error | Job `FAILED` with code. Workspace + project rows deleted (FR-018). User sees reason + fix hint |
| Single file parse/encoding error | Diagnostic on the file. Line chunking. Job continues (FR-032) |
| Ollama unavailable during embedding | Embedding stage pauses with retries (exponential backoff up to 5 min). If still down: job `FAILED` at stage INDEXING with `AI_UNAVAILABLE`, **project stays usable** (analysis + keyword search). "Resume indexing" is available |
| User cancel | Cooperative stop at the next file/batch. During EXTRACTING/SCANNING → full cleanup. During ANALYZING/INDEXING → keep completed earlier stages, project status `PARTIAL`, offer resume |
| App crash/restart | `RUNNING` → `INTERRUPTED` at boot. Resume continues from the last completed stage. Within ANALYZING, files whose analysis is already persisted are skipped. Within INDEXING, only chunks with `embedding IS NULL` in the BUILDING version are processed |
| Disk full | Job fails with `STORAGE_FULL`. Partial workspace removed |

**Idempotency rules:** every stage can be re-run safely: analysis upserts by `(project_id, file_id)` (delete-then-insert per file in one transaction). Chunk creation is per index version. Embedding writes are per chunk.

**Status surfaces:** `project.status` (`IMPORTING`, `ANALYZING`, `INDEXING`, `READY`, `PARTIAL`, `FAILED`), the job resource + SSE events, and the Overview indexing panel (FR-047) with counts of indexed / ignored / sensitive / diagnostic files.

## 10. Incremental re-indexing

Incremental processing is **content-addressed** (ADR-12). It applies where practical in the MVP:

| Trigger | What's recomputed | What's reused |
|---|---|---|
| Re-analysis after an app upgrade (analyzer `version()` changed for a language) | Files of that language | All other files' cached `FileAnalysis`. All embeddings whose chunk hash is unchanged |
| Chunker version change | All chunks | Embeddings for chunks whose `content_sha256` didn't change (embedding cache) |
| Embedding model change | All embeddings for the new model | Chunks, analysis. A previous model's cache entries are kept (switching back is instant) |
| Duplicate / re-import of the same or a similar repository (FR-020 creates a new project) | Only files with new content hashes | `file_analysis_cache` and `embedding_cache` entries are shared across projects by content hash |
| Phase 2: project refresh in place | Changed/added/removed files (diff by `project_file.sha256`), plus cross-file resolution for affected dependents | Everything else, and learning anchors whose files are unchanged |

Cross-file resolution (§5) is recomputed in full for the project on any re-analysis. It's fast (in-memory over persisted declarations) and avoids stale edges. Cache tables have a size cap with LRU eviction (`last_used_at`), and are cleared on demand from Settings.

## 11. Performance targets & design choices
- NFR-001: parallel parsing (cores/2), batch DB inserts (JDBC batch of 500 or `COPY`), in-memory symbol table for resolution, no LLM calls before READY (except embeddings).
- NFR-040: for > 5 000 indexable files, the import shows a warning and offers a **focus directory** (only that subtree is analyzed/indexed, everything else is listed as ignored with reason `OUT_OF_FOCUS`).
- Memory: files are streamed one at a time per worker. ASTs are discarded after extraction. Only declarations are kept in the resolution table.
