# Tree-sitter spike (P4-28) → decision gate G4a

**Question (REPOSITORY_PROCESSING.md §6.3):** can the backend parse JavaScript, TypeScript and TSX with Tree-sitter through JNI (`io.github.bonede:tree-sitter`) on every target platform, fast enough, and without leaking native memory? If not, we build the TypeScript-compiler fallback (§6.4, P4-33).

**Recommendation: GO with Tree-sitter, under the five conditions below.** Every pass criterion was met on macOS arm64 (native), linux/arm64 and linux/amd64 (backend base image `eclipse-temurin:21-jre`). The spike also turned up three operational risks that have simple mitigations; they are listed as conditions.

Date: 2026-11-29 · Machine: Apple M4 (10 cores), 16 GB, macOS · Java 21.0.13 · Docker Desktop (amd64 runs under emulation). Harness: `spikes/tree-sitter/` (standalone, not part of the product build). It parses only hand-written and generated samples and never touches imported repositories.

## Versions tested

| Artifact | Version | Natives in the jar |
|---|---|---|
| `io.github.bonede:tree-sitter` (runtime + JNI) | 0.26.6 (2026-03) | macOS arm64/x64, Linux **glibc** arm64/x64, Windows x64 |
| `tree-sitter-javascript` | 0.25.0 | same five |
| `tree-sitter-typescript` | 0.23.2 (2025-06) | same five. **TypeScript only, no TSX** |
| `tree-sitter-tsx` | 0.23.2 | macOS + Linux (no Windows build) |

ABI: runtime 15 (accepts 13–15). Grammars: JavaScript 15, TypeScript 14, TSX 14. All compatible.

## Results

| Criterion (§6.3) | macOS arm64 (native) | linux/arm64 (container) | linux/amd64 (container, emulated) |
|---|---|---|---|
| 1. Load and parse JS, TS, TSX samples | ✅ all three grammars load; 8 construct samples parse without errors; the deliberately broken file reports `hasError` and still yields partial facts | ✅ identical | ✅ identical |
| 2. Queries compile and run (`spikes/tree-sitter/queries/*.scm`) | ✅ 38 patterns: ESM/CJS imports, exports, classes, methods, functions, arrow components, interfaces, types, enums, decorators, JSX elements (incl. `Dialog.Root`), Express routes | ✅ | ✅ |
| Same output on every platform | 187 342 captures | 187 342 | 187 342 |
| 2. Throughput, target ≥ 200 files/s (3 000 typical files, avg 140 lines, 13.5 MB, parse + all queries) | **278 files/s** on 1 thread · 1 048 on 5 threads | **222** · 946 | 176 · 705 *(emulated, see note)* |
| 3. 10 000-file memory soak, trees closed after use | RSS flat: 85.5 → 85.6 MB from 2 000 to 10 000 files | flat: 186 → 176 MB | flat: 168 → 171 MB |
| Timeout of a single parse | ✅ progress callback aborts a 3.7 MB parse after 20 ms; the parser is reusable afterwards | ✅ 20 ms | ✅ 25 ms |

**Note on amd64:** the linux/amd64 numbers come from x86 emulation on Apple Silicon. They prove the natives load and behave identically there, but understate native speed; even emulated, the analyzer's parallel mode (pool of cores/2) reaches 705 files/s. A native x86 run (CI runner) should confirm the single-thread figure before release.

## Findings that need care (the conditions)

1. **Native libraries are extracted to `java.io.tmpdir` at first use.** With a `noexec` `/tmp` (common container hardening) loading fails with `UnsatisfiedLinkError … failed to map segment` (reproduced). Both workarounds were verified:
   - ship the natives in the image and pass `-Dtree-sitter-lib=<dir>` (files under `<dir>/lib/`);
   - or point `java.io.tmpdir` at an app-owned, exec-allowed directory.

   **Condition 1:** the Docker image pre-extracts the natives for its architecture and sets `-Dtree-sitter-lib`. Locally the default temp extraction is fine.
2. **Misuse can crash the JVM.** Calling `parseWithOptions` with a null `TSReader` causes a SIGSEGV in the JNI glue (reproduced): a whole-backend crash rather than an exception. **Condition 2:** all Tree-sitter calls stay inside one small adapter class (the `LanguageAnalyzer` implementation) with tests for every entry point we use. No other code touches the binding.
3. **A native parse can't be interrupted by thread interruption,** so our existing 5 s per-file timeout (`Analyzers`) would cancel the Future but leave the native parse running. **Condition 3:** the analyzer passes a progress callback with the deadline (verified to abort within the deadline) and closes every tree (`try-with-resources`). Unclosed trees aren't leaked (the Cleaner frees them), but they raised steady RSS from about 85 MB to about 199 MB in the soak. Use one parser per thread (parsers aren't thread-safe).
4. **Linux natives are glibc-only.** **Condition 4:** keep a glibc base image (Temurin/Ubuntu, as today). No Alpine/musl.
5. **Supply chain:** the jars carry prebuilt native binaries from one community maintainer. The TypeScript grammar lags the runtime (0.23.2 from 2025-06 against runtime 0.26.6), and TSX is a separate artifact without a Windows build. **Condition 5:** pin exact versions and verify Maven checksums. Add the artifacts to the dependency audit (P10-01) and record their SHA-256 in `docs/SECURITY_ARCHITECTURE.md`. Re-run this spike harness when upgrading. Windows isn't an MVP platform, so the missing TSX Windows build doesn't block.

Not covered by the spike, and planned for the analyzer tasks: queries for CommonJS `module.exports`, Next.js file-system routes (from paths, not syntax), NestJS route decorators with arguments, and import resolution. These are analyzer logic on top of the parse tree (P4-29…P4-31), not parser capabilities.

## Fallback comparison (for the decision)

| | Tree-sitter JNI (GO) | TypeScript compiler worker (fallback, §6.4) |
|---|---|---|
| Runtime dependency | jars with natives (in-process) | Node.js on the host or in the image + a bundled script |
| Process model | in-process; a native fault can crash the JVM (mitigated by conditions 2–3) | separate long-lived process; crashes are isolated, but IPC, restarts and timeouts must be managed |
| Measured speed | 222–278 files/s per thread (native arm) | not measured (would need its own spike) |
| Grammar coverage | JS, TS, TSX (three grammars) | complete TS/JS/JSX syntax from the official compiler |
| Security | parse only; no repository code runs | parse only (`createSourceFile`); still a subprocess to sandbox |

## Decision needed (G4a)

- **GO:** build P4-29…P4-32 and P4-34 on Tree-sitter with conditions 1–5. P4-33 (the fallback) is dropped.
- **FALLBACK:** build P4-33 first (TypeScript compiler worker), then P4-29…P4-32 on top of it.

How to reproduce: `cd spikes/tree-sitter && ../../backend/mvnw -q -f pom.xml package && java -cp "target/tree-sitter-spike-1.jar:target/lib/*" spike.Spike all queries`. For the containers, run the same command inside `docker run --platform linux/arm64|linux/amd64 eclipse-temurin:21-jre` with `target/` and `queries/` mounted read-only.
