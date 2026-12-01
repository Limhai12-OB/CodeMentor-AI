# CodeMentor AI — Model Routing & Ollama Integration

Version 1.0 · 2026-11-29 · Part of the [AI engine set](AI_PIPELINE.md) · Refines [AI_ARCHITECTURE.md](../architecture/AI_ARCHITECTURE.md) §3–6, §13–14 · PRD FR-131–142

**Evidence labels used here:** **[Doc]** = stated in the official Ollama API docs (github.com/ollama/ollama `docs/api.md`, docs.ollama.com/api, docs.ollama.com/faq, read 2026-11-29). **[Measured]** = observed on the owner's machine on 2026-11-29 via `/api/tags` and `/api/show` (no inference run). **[Estimate]** = calculated, to be measured in M2. **[Verify M2]** = plausible behaviour that isn't documented and must be confirmed by a test before we rely on it.

---

## 1. Installed models (measured)

Ollama version **0.40.11** [Measured].

| Model | Family | Params | Quant | Size on disk | Native context | Capabilities (`/api/show`) | Thinking (`/api/show` `thinking`) |
|---|---|---|---|---|---|---|---|
| `qwen3:4b` | qwen3 | 4.0B | Q4_K_M | 2.50 GB | 262 144 | completion, tools, **thinking** | `values: [true]`, default `true` → **thinking can't be disabled** |
| `qwen2.5:7b` | qwen2 | 7.6B | Q4_K_M | 4.68 GB | 32 768 | completion, tools | not reported |
| `gemma3:4b` | gemma3 | 3.9B | Q4_K_M | 3.35 GB | 131 072 | completion, vision | not reported |
| `llama3.2:3b` | llama | 3.2B | Q4_K_M | 2.02 GB | 131 072 | completion, tools | `values: [false]` |
| `bge-m3:latest` | bert | 567M | F16 | 1.16 GB | 8 192 | **embedding** | — |

Notes:
- The 262k native context and always-on thinking suggest this `qwen3:4b` tag is a thinking-only build [Measured: `/api/show`]. The docs say that for models that can't turn thinking off, `think: false` maps to the model's lowest level [Doc]. Since `values` contains only `true`, we expect **every qwen3:4b response to produce reasoning tokens** (returned separately in `message.thinking` [Doc]). This costs latency and context space. The router accounts for it (§5.3), and M2 measures it.
- Native context ≠ usable context. Ollama's default context window is **4 096 tokens** unless `options.num_ctx` or `OLLAMA_CONTEXT_LENGTH` is set [Doc]. CodeMentor **always sends `num_ctx` explicitly**.
- Model availability is **never assumed**. The installed set is re-read from `/api/tags` (cache 30 s) before routing, and `/api/show` (cache until the model digest changes) supplies capabilities and context length.

## 2. Memory model for a 16 GB unified-memory Mac

### 2.1 Budget
| Consumer | Budget |
|---|---|
| macOS + browser + editor (user's normal work) | ~4–5 GB |
| CodeMentor app (JVM `-Xmx1g` + PostgreSQL + Next.js) | ≤ 2.5 GB (PRD NFR-070) |
| **Ollama, all resident models combined** | **≤ ~7.5 GB target** |

Apple Silicon GPUs can use only part of unified memory for Metal allocations (by default roughly two thirds to three quarters, depending on the machine). Exceeding it pushes layers to CPU or swaps, and both degrade badly. **[Estimate]**: verify with `/api/ps` `size`/`size_vram` in M2 (`size_vram < size` means partial CPU offload).

### 2.2 Per-model resident memory [Estimate]
Resident ≈ weights (≈ disk size) + KV cache + compute buffers (~0.3–0.6 GB). KV cache with Ollama's default f16 cache type [Doc: `OLLAMA_KV_CACHE_TYPE` default f16] = 2 × layers × KV-heads × head-dim × 2 bytes per token. Architecture figures are from the published model configs:

| Model | Layers / KV heads / head dim | KV per token | KV @ 4k | KV @ 8k | KV @ 16k | Resident @ 8k (est.) |
|---|---|---|---|---|---|---|
| qwen3:4b | 36 / 8 / 128 | 144 KB | 0.59 GB | 1.18 GB | 2.36 GB | **≈ 4.0 GB** |
| qwen2.5:7b | 28 / 4 / 128 | 56 KB | 0.23 GB | 0.47 GB | 0.94 GB | **≈ 5.5 GB** |
| gemma3:4b | 34 / 4 / 256 | 136 KB | 0.56 GB | 1.11 GB | 2.23 GB | **≈ 4.8 GB** (sliding-window layers may reduce this) |
| llama3.2:3b | 28 / 8 / 128 | 112 KB | 0.46 GB | 0.92 GB | 1.84 GB | **≈ 3.3 GB** |
| bge-m3 | — | — | — | — | — | **≈ 1.3–1.6 GB** |

**Consequences (design rules):**
1. **One generation model + bge-m3** fits the ~7.5 GB target in every case (worst: qwen2.5:7b 5.5 + bge-m3 1.6 ≈ 7.1 GB).
2. **Two generation models together do not fit comfortably** (e.g. qwen3:4b + qwen2.5:7b ≈ 9.5 GB + embeddings). Ollama itself allows up to 3 loaded models by default [Doc: `OLLAMA_MAX_LOADED_MODELS` default 3], so CodeMentor must **unload actively** (§6).
3. Context is expensive for qwen3:4b. **Default `num_ctx` = 8 192**. 16k is allowed for "file" explanations only when the user has raised the per-task setting, and the UI shows the memory estimate.
4. The optional `OLLAMA_KV_CACHE_TYPE=q8_0` halves KV memory [Doc: values f16, q8_0, q4_0. Applies with flash attention]. It's a server setting the user controls, so we document it in Settings › Resources help but never require it.

## 3. Task types

The PRD FR-133 task list gains one task, **`EXPLANATION_DEEP`**, to realise the owner's routing proposal ("qwen2.5:7b: deep explanations and complex assessments"). It's recorded as a PRD change.

| Task type | Used for | Output mode | Thinking useful? |
|---|---|---|---|
| `TUTOR_CHAT` | Project chat, lesson Q&A | Stream, Markdown + citations | Optional (shown collapsed) |
| `EXPLANATION` | Explanations at Beginner/Intermediate depth, Overview narrative | Stream, Markdown + citations | Not needed |
| `EXPLANATION_DEEP` | Advanced-depth explanations, file/architecture-concept explanations, flow narratives (Phase 2) | Stream, Markdown + citations | Not needed |
| `LESSON_GENERATION` | Learning-path skeleton, lesson prose | Path: structured JSON. Lesson: stream | Not needed |
| `QUIZ_GENERATION` | Questions, rubrics, hints | Structured JSON | Not needed |
| `QUIZ_VERIFICATION` | Blind-answering generated objective questions to catch ambiguous keys (ASSESSMENT_ENGINE §4.3) | Structured JSON | Not needed |
| `ANSWER_EVALUATION` | Rubric grading of free-text answers | Structured JSON | Not needed |
| `QUICK_TASK` | Chat query rewriting, concept quick-explanations, knowledge checks, recommendation coach notes, titles | Short structured JSON / text | No |
| `EMBEDDING` | Chunk + query embeddings | Vectors | — |

## 4. Default routing

| Task | Primary | Alternative (user-selectable, evaluated in M2) | Fallback when primary missing |
|---|---|---|---|
| `TUTOR_CHAT` | **gemma3:4b** (changed at G6, 2026-11-30) | qwen2.5:7b | llama3.2:3b |
| `EXPLANATION` | **gemma3:4b** (changed at G6, 2026-11-30) | qwen2.5:7b | llama3.2:3b |
| `EXPLANATION_DEEP` | **qwen2.5:7b** | qwen3:4b | qwen3:4b |
| `LESSON_GENERATION` | **gemma3:4b** (changed at G5, 2026-11-30) | qwen3:4b | gemma3:4b |
| `QUIZ_GENERATION` | **gemma3:4b** (changed at G8, 2026-12-01) | qwen2.5:7b | qwen2.5:7b |
| `QUIZ_VERIFICATION` | **qwen2.5:7b** | qwen3:4b | qwen3:4b |
| `ANSWER_EVALUATION` | **qwen2.5:7b** | qwen3:4b | qwen3:4b |
| `QUICK_TASK` | **llama3.2:3b** | qwen3:4b | qwen3:4b |
| `EMBEDDING` | **bge-m3:latest** | — | **none** (vectors from another model are incompatible) |

**G8 decision (2026-12-01):** `QUIZ_GENERATION` defaults to gemma3:4b, and verification stays on qwen2.5:7b, a different family as ASSESSMENT_ENGINE §4.3 asks. In MODEL_EVALUATION Run #7 (prompt v2), qwen3:4b generated 0/14 quizzes. gemma3:4b generated 12/14 with 0.88 of questions valid. qwen2.5:7b generated 14/14 with 0.96, but it would then verify its own questions. Migration `V067` switches existing installs only where the route still has the old default.

**G6 decision (2026-11-30):** `EXPLANATION` and `TUTOR_CHAT` default to gemma3:4b; `EXPLANATION_DEEP` stays on qwen2.5:7b. In MODEL_EVALUATION Run #5, qwen3:4b returned empty answers for 9/9 explanations and 8/8 chat answers, while gemma3:4b answered 22/22 with every displayed citation valid. Migration `V064` switches existing installs only where the route still has the old default.

**G5 decision (2026-11-30):** `LESSON_GENERATION` defaults to gemma3:4b. In MODEL_EVALUATION Run #4, qwen3:4b failed 3/3 live path generations because its always-on reasoning used the whole output budget; gemma3:4b succeeded 3/3. Migration `V062` switches existing installs only where the route still has the old default.

These are **initial defaults, not conclusions**. M2's evaluation (AI_EVALUATION §7) decides whether, for example, `LESSON_GENERATION` should default to gemma3:4b because qwen3's always-on thinking makes it too slow on this machine. All assignments are editable in Settings (FR-133).

### 4.1 Per-task generation options (defaults, editable under Settings › Advanced)

| Task | `num_ctx` | `num_predict` (max output tokens) | `temperature` | `seed` | `think` | `format` | `stream` |
|---|---|---|---|---|---|---|---|
| TUTOR_CHAT | 8192 | 1200 | 0.4 | — | per user toggle (forced for qwen3) | — | true |
| EXPLANATION | 8192 | 1200 | 0.3 | — | false* | — | true |
| EXPLANATION_DEEP | 8192 | 1600 | 0.3 | — | false* | — | true |
| LESSON_GENERATION (lesson) | 8192 | 2000 | 0.4 | — | false* | — | true |
| LESSON_GENERATION (path) | 8192 | 2500 | 0.3 | 7 | false* | JSON schema | false |
| QUIZ_GENERATION | 8192 | 2500 | 0.5 | — | false* | JSON schema | false |
| QUIZ_VERIFICATION | 6144 | 600 | 0.0 | 11 | false* | JSON schema | false |
| ANSWER_EVALUATION | 6144 | 600 | 0.0 | 42 | false* | JSON schema | false |
| QUICK_TASK | 4096 | 400 | 0.2 | — | false* | JSON schema or none | false |

\* `think: false` is sent only to models whose `/api/show` `thinking.values` contains `false`. It's omitted for models that don't report thinking. For qwen3:4b (values `[true]`), `think` is omitted and thinking happens anyway. **[Measured P2-13]:** sending `think:false` to qwen3:4b doesn't stop the reasoning (same 241 output tokens). It only moves the reasoning, untagged, into `content`, mixed with the answer, so `think` must not be sent to ALWAYS models. When thinking happens, `num_predict` is **raised by a thinking allowance** (default +1 024 tokens) so reasoning doesn't truncate the answer, and the answer's reserved context grows accordingly (RAG_SPECIFICATION §8).

All keys above are documented Ollama request fields or options [Doc: `options.num_ctx`, `num_predict`, `temperature`, `seed`. Top-level `think`, `format`, `stream`, `keep_alive`].

## 5. Router algorithm

```mermaid
flowchart TD
    A[route taskType, request size] --> B[read routing entry + options from model_route cache]
    B --> C{Ollama reachable?<br/>last status ≤ 10 s}
    C -- no --> X1[AI_UNAVAILABLE]
    C -- yes --> D{primary model in /api/tags?}
    D -- yes --> E[load capabilities from /api/show cache]
    D -- no --> F{fallback configured & installed<br/>& task ≠ EMBEDDING?}
    F -- yes --> G[use fallback, mark fallbackUsed]
    F -- no --> X2[MODEL_NOT_INSTALLED + pull command]
    G --> E
    E --> H{capability check<br/>completion / embedding}
    H -- fail --> X3[MODEL_INCOMPATIBLE]
    H -- ok --> I[derive options:<br/>think per §4.1, num_ctx ≤ native ctx,<br/>num_predict + thinking allowance]
    I --> J{request fits num_ctx?}
    J -- no --> K[ask ContextAssembler to shrink<br/>or CONTEXT_TOO_LARGE]
    J -- yes --> L[ModelSelection]
```

- `ModelSelection = { model, options, thinkingExpected, contextBudget, promptProfile, fallbackUsed }`.
- `promptProfile` ∈ `qwen`, `gemma`, `llama`, `generic`. It selects prompt variants (PROMPT_DESIGN §7).
- `num_ctx` is clamped to the model's native context from `/api/show` `model_info.<arch>.context_length` (the `<arch>.context_length` key pattern is from the documented example and our measurements. We parse any key ending in `.context_length`).
- Availability check failures are cached for 5 s so a burst of requests doesn't hammer Ollama.

## 6. Load policy

| Mode | Rule | Default `keep_alive` |
|---|---|---|
| **BALANCED** (default) | At most **one generation model** loaded by CodeMentor at a time, plus bge-m3. Before a generation on model B, if `/api/ps` shows a different generation model A that CodeMentor loaded, unload A first | `5m` (matches Ollama's default [Doc]) |
| **LOW_MEMORY** | BALANCED + unload bge-m3 after each indexing run and after query embedding (re-load cost ~1–2 s, to be measured) | generation `1m`, embedding `0` after use |
| **PERFORMANCE** | No explicit unloads (Ollama's scheduler decides, up to `OLLAMA_MAX_LOADED_MODELS`) | `10m` |

- **Unload request** [Doc]: `POST /api/generate {"model": "<name>", "keep_alive": 0}` (response `done_reason: "unload"`). The chat equivalent with empty `messages` is also documented. We use `/api/generate`.
- **Load-ahead (warm)** [Doc]: `POST /api/generate {"model": "<name>"}` loads a model without generating. Used only when the user opens Deep Dive/Tutor and `warmOnOpen` is on (BALANCED default on, LOW_MEMORY off).
- **"Loaded by CodeMentor" tracking:** we only auto-unload models we loaded (tracked in memory by model name + time). Models the user loaded elsewhere (e.g. in a terminal) are left alone, except when a memory guard trips (§6.1).
- **No startup preloading. Health checks probe sequentially** and unload each probed model they loaded (FR-135).

### 6.1 Memory guard
Before loading a generation model, read `/api/ps` [Doc fields: `name`, `size`, `size_vram`, `expires_at`, `context_length`]. If the sum of resident `size` + the estimated size of the new model (§2.2 table, refined by observed `/api/ps` sizes, cached per model + num_ctx) exceeds the configured **Ollama memory ceiling** (default 7.5 GB, editable), then:
1. In BALANCED/LOW_MEMORY: unload CodeMentor-loaded models first, then proceed.
2. If still over (models loaded by others): proceed but show a non-blocking warning: "Other loaded models may slow generation (qwen2.5:7b 5.6 GB is loaded by another app)" with an Unload button.
After a load, if `/api/ps` reports `size_vram < size`, the UI flags "Model partially running on CPU: expect slower responses" and suggests LOW_MEMORY or a smaller context.

## 7. Ollama integration specification

### 7.1 Connection management
- **Base URL:** `ai_runtime_config.ollama_base_url`, default `http://localhost:11434` (Ollama's default host is `127.0.0.1:11434` [Doc]). Validated per SECURITY_ARCHITECTURE §11.
- **HTTP client:** JDK `HttpClient` (HTTP/1.1, keep-alive pool) wrapped by `OllamaClient`. Connect timeout 2 s.
- **Status probe:** `GET /api/version` → `{"version": "…"}` [Doc]. Every 30 s while a UI client is connected (SSE heartbeat presence), otherwise on demand.
- **Circuit breaker:** after 3 consecutive connection failures, state → `UNAVAILABLE`. Probes back off 5 s → 10 s → 30 s. Interactive requests fail fast with `AI_UNAVAILABLE` until a probe succeeds.

### 7.2 Model discovery & availability
| Call | Request | Response fields used [Doc] | Cache |
|---|---|---|---|
| `GET /api/tags` | — | `models[].name`, `model`, `size`, `digest`, `modified_at`, `details.family`, `details.parameter_size`, `details.quantization_level` | 30 s, plus invalidation on Settings refresh |
| `POST /api/show` | `{"model": "<name>"}` | `capabilities`, `thinking.values/default`, `model_info.*.context_length`, `model_info.*.embedding_length`, `details` | per digest |
| `GET /api/ps` | — | `models[].name`, `size`, `size_vram`, `expires_at`, `context_length` | none (fresh on each load decision, ≤ 1/s) |

**Availability check before inference** (owner requirement): every routed call checks `/api/tags` membership (cached) before sending. A model removed between check and call is handled by the error mapping (§7.7).

### 7.3 Health checks (FR-135)
Sequential, one model at a time:
1. `GET /api/version` (reachability + latency).
2. For each distinct assigned model: availability (§7.2) → probe:
   - Generation model: `POST /api/chat` `{"model": m, "messages": [{"role":"user","content":"Reply with OK."}], "stream": false, "options": {"num_predict": 8, "num_ctx": 512}, "keep_alive": 0}` (or `"keep_alive": "5m"` if the model was already resident). Records `load_duration`, `total_duration` [Doc, nanoseconds].
   - Embedding model: `POST /api/embed` `{"model": "bge-m3:latest", "input": "dimension probe"}` → checks `len(embeddings[0]) == configured dimension` (1024 [Measured `bert.embedding_length`]).
3. Result per task: PASS / WARN (fallback used, slow > 20 s first response, CPU offload) / FAIL with a hint.

Note that a generation probe on qwen3:4b will also produce thinking tokens, so its latency reflects real behaviour.

### 7.4 Chat generation (streaming)
Request [Doc fields]:
```json
POST /api/chat
{
  "model": "qwen3:4b",
  "messages": [
    {"role": "system", "content": "<system instructions + rules>"},
    {"role": "user",   "content": "<task + facts + <evidence> blocks + user question>"}
  ],
  "stream": true,
  "keep_alive": "5m",
  "options": {"num_ctx": 8192, "num_predict": 2224, "temperature": 0.3}
}
```
Response: a stream of JSON objects, one per line (`application/x-ndjson`) [Doc]. Each chunk has `message.content` and/or `message.thinking` with `done: false`. The final object has `done: true`, `done_reason`, and stats `total_duration`, `load_duration`, `prompt_eval_count`, `prompt_eval_duration`, `eval_count`, `eval_duration` (durations in nanoseconds) [Doc].

Handling:
- Line-delimited parsing with a 1 MB per-line cap. `message.thinking` goes to the thinking channel (SSE `thinking` event, only if the user enabled showing it, otherwise counted and discarded). `message.content` goes to the citation filter and then SSE `delta`.
- Tokens/s = `eval_count / eval_duration × 10⁹` [Doc formula].
- `done_reason` values other than `stop` (e.g. length truncation) → mark the answer "may be incomplete" and log it. Exact values beyond `stop/load/unload` aren't fully documented, so unknown values are treated as non-normal and logged.

### 7.5 Structured generation
Same endpoint with `"stream": false` and `"format": <JSON Schema object>` [Doc: `format` accepts `"json"` or a JSON schema]. Per the docs' advice, the prompt **also** instructs the model to answer in JSON matching the schema (to avoid whitespace runaway [Doc]). Content is parsed from `message.content`, never from `message.thinking`. Validation and bounded repair: AI_PIPELINE §6.

**[Measured P8-17, Ollama 0.40.11]** The schema constrains decoding. It honours `anyOf` with a `const` discriminator, `required`, and `minItems`/`maxItems`: a 3-branch quiz schema came back with every branch complete on gemma3:4b. The flip side: under constraint, small models **leave out optional keys**. In DS-QZ run 1, `quiz-generate` v1 (type-specific fields optional) lost most questions to missing options, keys, excerpts and rubrics. Schemas whose fields depend on a variant therefore use one `anyOf` branch per variant with every field required (`quiz-generate-v2`). `pattern` support was not tested and is not relied on.

### 7.6 Embedding generation
```json
POST /api/embed
{"model": "bge-m3:latest", "input": ["chunk 1 text", "chunk 2 text", "..."], "keep_alive": "5m", "truncate": true}
```
Response: `{"model": "...", "embeddings": [[...], [...]], "total_duration": n, "load_duration": n, "prompt_eval_count": n}` [Doc].
- `truncate` defaults to true and truncates over-long input [Doc]. Our chunks are ≤ 400 tokens plus header, far below bge-m3's 8 192 context, so truncation should never trigger. We send `truncate: true` explicitly and log when `prompt_eval_count` suggests an input hit the limit.
- Batch size 32 (adaptive down to 8 on timeout). One request in flight.
- Vectors are stored as returned. Cosine distance is used in pgvector, so normalisation doesn't matter for ranking.
- The legacy `/api/embeddings` endpoint ("superseded by /api/embed" [Doc]) is **not** used.

### 7.7 Errors & timeouts

| Condition | Detection | Mapped code | Retry |
|---|---|---|---|
| Connection refused / DNS / reset before response | IOException | `AI_UNAVAILABLE` | Interactive: none. Background embedding: backoff ≤ 5 min |
| Model not in `/api/tags` | Pre-check | `MODEL_NOT_INSTALLED` | Fallback (non-embedding) |
| HTTP non-2xx | Status code. Body parsed **defensively**. **[Measured P2-13, Ollama 0.40.11]:** non-2xx bodies are JSON `{"error": "<message>"}`, e.g. 404 `{"error":"model 'x' not found"}` from both `/api/show` and `/api/chat`. Raw text truncated to 300 chars for logs | 404 → `MODEL_NOT_INSTALLED` (refresh tags). 503 → `AI_BUSY` (Ollama queue full [Doc: 503 when the queue is full]). 400 → `AI_ERROR` (a CodeMentor bug: logged at ERROR level. API_CONTRACTS has no separate `AI_BAD_REQUEST` code, so this was reconciled to `AI_ERROR` in P2). 5xx → `AI_ERROR` | 503/5xx: one retry after 2 s |
| Mid-stream error | An NDJSON line without the expected shape or with an `error` field (format undocumented; **[P2-13]** couldn't be triggered on demand against a healthy Ollama, so it is handled defensively and covered by fake-server tests), or the stream ends without `done: true` | `AI_ERROR` / `GENERATION_INTERRUPTED` | None. Partial output is labelled |
| First byte not received in time | Timer | `GENERATION_TIMEOUT` | Jobs: one retry. Interactive: none |
| No new line for idle timeout | Timer | `GENERATION_TIMEOUT` | Same |
| Total time exceeded | Timer | `GENERATION_TIMEOUT` | Same |
| Output invalid after repair | Validator | `INVALID_OUTPUT` | Targeted regeneration once |

**Timeouts (defaults):** connect 2 s · status 3 s · `/api/show` 5 s · embed batch 120 s · generation first byte **120 s** (cold load of qwen2.5:7b plus prompt evaluation of 8k tokens, [Estimate]) · idle between stream lines 60 s · total: chat/explanation 180 s, deep explanation 240 s, lesson 240 s, path 300 s, quiz 240 s, verification 90 s, grading 90 s, quick 30 s. All configurable.

### 7.8 Cancellation
- CodeMentor cancels by **aborting the HTTP request** (closing the response stream / cancelling the `HttpClient` future). The Ollama docs **don't document** what the server does when a client disconnects [Doc: not documented]. **[Measured P2-13]** (`OllamaLiveAiIT`): cancelling a 1 500-token llama3.2:3b generation after 10 tokens and immediately sending a short request to the same model took 227 ms vs a 194 ms warm baseline, so Ollama stops generating when the client disconnects.
- Regardless of Ollama's behaviour, CodeMentor releases the generation gate immediately, discards further tokens, and records `outcome = CANCELLED`.
- **Contingency** if Ollama keeps generating after disconnect: the next request to the *same* model queues behind it. CodeMentor would then (a) keep the gate locked until the abandoned request's expected end (bounded by `num_predict`), and/or (b) in BALANCED mode issue an unload (`keep_alive: 0`) for that model, which forces the runner to stop. **Decision (P2-13):** not needed. Disconnecting is enough; no forced unload. Re-checked at each evaluation run.

### 7.9 Model configuration storage
Normalised tables (DATABASE_DESIGN §9): `ai_runtime_config` (singleton: base URL, memory mode, keep-alive, memory ceiling, concurrency, thinking allowance, UI toggles), `model_route` (one row per task: model, fallback, temperature, num_ctx, num_predict, seed, think, embedding_dim), and `model_profile` (discovered models + calibration: chars-per-token, observed resident sizes, verified embedding dimension). Validated on write (`PUT /ai/connection`, `/ai/routing`, `/ai/runtime`, API_CONTRACTS §10). Defaults are inserted by the application on first start and re-applied by reset (FR-142). **Architecture change (P2):** defaults are inserted by the application at startup (`AiSettingsInitializer`, from `AiSettings.defaultRoutes()`), not by migration seeds. Reasons: (1) the default Ollama address depends on where the backend runs (`localhost` natively, `host.docker.internal` in Docker), which a migration can't know; (2) one Java definition serves both first start and "Reset to defaults", so they can't drift. Inserts are `ON CONFLICT DO NOTHING`, so user changes are never overwritten.

## 8. Concurrency
- **Generation gate:** 1 permit by default (FR-137), with a two-level priority queue: interactive (chat, explanations, lessons) before background (path/quiz generation, grading jobs).
- Embedding runs outside the generation gate but **yields**: no new embed batch starts while an interactive generation is waiting or running, so the GPU isn't contended.
- `OLLAMA_NUM_PARALLEL` (server setting) isn't changed by CodeMentor. Its documented default is conservative on Metal [Doc], which matches our single-permit gate.

## 9. User-facing configuration (Settings › AI & models)
- Routing table: task → model dropdown, listing only installed models with the needed capability (embedding models only for `EMBEDDING`, completion models elsewhere). Shows alternative/fallback, a thinking indicator ("always thinks: slower"), and an estimated resident memory at the configured `num_ctx` (§2.2 formula, refined by measurements).
- Changing `EMBEDDING` → re-index warning (FR-039, FR-134).
- Memory mode, keep-alive, memory ceiling, concurrency, per-task `num_ctx`/`num_predict` (advanced), and "show model reasoning" toggle.
- Health check panel (§7.3) and loaded-models panel (`/api/ps`).
