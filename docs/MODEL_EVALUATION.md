# CodeMentor AI — Model Evaluation

Format: [AI_EVALUATION.md §9](ai/AI_EVALUATION.md). Each run is appended; earlier runs are never rewritten.

---

## Run #1 · 2026-11-29 · DS-PERF + live verification · Ollama 0.40.11 · Apple M4 · 16 GB · macOS 26.6.2

**Scope.** Run #1 is the Phase 2 baseline: latency, memory, thinking overhead and JSON validity per installed model (P2-14), plus the Ollama behaviours MODEL_ROUTING marked [Verify M2] (P2-13). Quality metrics (explanation fact coverage, lesson and quiz checklists, grading agreement) need the datasets DS-EXP / DS-LES / DS-QZ, which arrive with Phases 6–8. **No quality claims are made here.**

**How to reproduce.** With Ollama running and the default models installed:

```bash
cd backend
./mvnw verify -Plive-ai -Dit.test='OllamaLiveAiIT,ModelEvaluationLiveAiIT' -Dtest=none -Dsurefire.failIfNoSpecifiedTests=false
# raw results: target/live-ai/observations.json, target/live-ai/model-evaluation.json
```

**Conditions.** `num_ctx` 8192 · `seed` 42 · explanation prompt: one ~25-line Spring controller, "explain in ≤150 words", `num_predict` 400 (qwen3:4b: 400 + 1 024 thinking allowance, as the router sends it) · structured prompt: one multiple-choice question as JSON constrained by a JSON Schema in `format` (`temperature` 0) · each prompt 3×, medians reported · cold = no model loaded before the request · one model loaded at a time · backend, database and browser running.

### Latency & memory

| Model | Cold load | Cold first token | Warm first token | Warm first **answer** token | Explanation total | Output tokens/s | Resident at 8k ctx | CPU offload |
|---|---|---|---|---|---|---|---|---|
| llama3.2:3b | 1.5 s | 1.9 s | 39 ms | 39 ms | 4.6 s | 42.9 | 3.04 GB | no |
| gemma3:4b | 2.8 s | 3.4 s | 82 ms | 82 ms | 6.1 s | 35.7 | 2.89 GB | no |
| qwen3:4b | 1.9 s | 2.4 s | 48 ms (reasoning) | **15.5 s** | **24.4 s** | 27.8 | 3.88 GB | no |
| qwen2.5:7b | 3.6 s | 4.4 s | 73 ms | 73 ms | 13.9 s | 19.1 | 4.99 GB | no |
| bge-m3 (embeddings) | — | — | — | — | 32 chunks in 2.1 s (15.1 chunks/s) | — | 0.69 GB | no |

**Memory estimate check** (MODEL_ROUTING §2.2: file size + f16 KV cache + 400 MiB): qwen3:4b 4.12 GB estimated vs 3.88 GB measured, llama3.2:3b 3.38 vs 3.04, qwen2.5:7b 5.57 vs 4.99. The estimate is 6–12 % conservative, which is the safe direction for the memory guard. The largest BALANCED working set (qwen2.5:7b + bge-m3) is 5.7 GB, under the 7.5 GiB default ceiling. No model ran partly on CPU.

### Thinking impact (qwen3:4b)

- `/api/show` reports `thinking.values = [true]`: the model always reasons.
- Explanation: ~1 780 characters of reasoning before the answer. 677 output tokens vs 196–264 for the non-reasoning models. First *answer* token after 15.5 s, total 24.4 s (5× llama3.2:3b, 1.8× qwen2.5:7b).
- **`think:false` doesn't help** (live test): the model still produces the same 241 tokens of reasoning, but they arrive untagged in `message.content`, mixed with the answer. The router therefore never sends `think` to this model (MODEL_ROUTING §4.1 footnote updated).
- **Structured output: 0/3 valid within the routed budget.** Reasoning used all 1 424 tokens (`done_reason: length`) and the answer was empty. With `num_predict` 4 000 the JSON was valid, but took 55 s for one question. The gateway now detects this case (empty answer + `length`) and fails at once with a specific `INVALID_OUTPUT` explaining the cause, instead of spending another ~45 s on a repair that would fail the same way.

### JSON-schema validity (first try, before repair)

| Model | Valid | Median time |
|---|---|---|
| llama3.2:3b | 3/3 | 2.2 s |
| gemma3:4b | 3/3 | 4.0 s |
| qwen2.5:7b | 3/3 | 9.9 s |
| qwen3:4b | **0/3** (reasoning exhausted the budget) | 45.3 s |

Validity only, not quality: whether the questions are good is measured with DS-QZ in Phase 8.

### Live verification of Ollama behaviour (P2-13)

| Item | Result |
|---|---|
| Non-2xx error body | JSON `{"error":"model 'no-such-model:1b' not found"}`, status 404, from both `/api/show` and `/api/chat` |
| Mid-stream error line | Not reproducible on demand against a healthy Ollama. Handled defensively: a line with an `error` field → `AI_ERROR`, a stream without `done:true` → protocol error (fake-server tests) |
| Client disconnect | Generation stops. After cancelling a 1 500-token generation (after 10 tokens), the next short request to the same model took 227 ms vs a 194 ms warm baseline. **Contingency not needed** (MODEL_ROUTING §7.8) |
| Final stream chunk fields | `done_reason`, `total_duration`, `load_duration`, `prompt_eval_count`, `prompt_eval_duration`, `eval_count`, `eval_duration` (+ undocumented `prompt_eval_cached_count`, ignored) |
| bge-m3 vectors | 1 024 dimensions, L2 norm 1.000 |

### Targets (AI_EVALUATION §3, PRD NFR-003)

| Target | Result |
|---|---|
| First streamed token ≤ 5 s warm, ≤ 30 s cold (NFR-003, with qwen3:4b) | Met if reasoning tokens count as the first visible output (48 ms warm, 2.4 s cold). **Not met for the first answer token (15.5 s warm).** Needs an owner decision (below) |
| Full explanation ≤ 60 s | Met by all models (qwen3:4b 24.4 s) |

### Decisions · proposals for gate G2a (owner review needed)

The shipped routing defaults are **unchanged**. These are proposals, not applied:

1. **Structured tasks (QUIZ_GENERATION, and any JSON output) should not default to qwen3:4b.** Its reasoning exhausts the budget (0/3 valid) or, with a larger budget, takes ~55 s per question. Proposal: QUIZ_GENERATION → qwen2.5:7b (3/3, 9.9 s; already the grading model, so no extra memory) with fallback gemma3:4b. Quality to be confirmed with DS-QZ in P8.
2. **Interactive explanations / tutor chat:** qwen3:4b's first *answer* token is at 15.5 s. Options: (a) keep qwen3:4b and show a visible "Reasoning…" indicator, counting reasoning as the first output for NFR-003; (b) switch EXPLANATION and TUTOR_CHAT to gemma3:4b (82 ms first token, 6.1 s total) or llama3.2:3b, pending DS-EXP quality in P6. Recommendation: (b) with gemma3:4b as primary and qwen2.5:7b as fallback, re-evaluated with DS-EXP.
3. **LESSON_GENERATION:** same concern as 1 when lessons use structured output (P7). Decide together with 1.
4. **Thinking allowance (1 024 tokens)** is too small for qwen3:4b on structured tasks (~1 400–1 750 reasoning tokens measured). If qwen3:4b stays on any structured task, raise it to ~2 048.

### Open issues

- Quality is not yet measured (needs DS-EXP / DS-LES / DS-QZ).
- One machine only (Apple M4, 16 GB). The 8 GB question (decision D4) isn't covered by this run.

## Run #2 · 2026-11-29 · DS-RET retrieval (P4-21) · Ollama 0.40.11 · bge-m3:latest (1024-d) · Apple M4 · 16 GB

**Setup.** Fixture `spring-petshop` (25 files → 25 chunks with chunker-1), 30 queries in `backend/src/test/resources/retrieval/spring-petshop-queries.yaml` (10 identifier-style, 14 natural-language, 6 conceptual), file-level relevance. Each query was run through `POST /search` in each mode (size 20). Command: `./mvnw verify -Plive-ai -Dit.test=RetrievalLiveAiIT` (report in `target/retrieval/live.md`). Embedding the index took 1.9–3.4 s. Mean HYBRID search latency was 617–719 ms, including the query embedding call.

**Defaults** (similarity floor 0.40, RRF k = 60, weights keyword 1.0 / semantic 1.0 / symbol 1.5):

| Mode | recall@5 | recall@10 | MRR |
|---|---|---|---|
| KEYWORD | 0.839 | 0.950 | 0.738 |
| SEMANTIC | 0.956 | 1.000 | 0.914 |
| HYBRID | 0.944 | **0.983** | 0.876 |

HYBRID recall@10 0.983 ≥ the 0.80 target (AC-INT-06, M5) [Measured]. By query type, HYBRID scores recall@10 1.000 on identifier-style and natural-language queries and 0.917 on conceptual ones. The only HYBRID miss is q27 "how are owners and pets related": `Pet.java` falls outside the top 10 behind service and controller chunks that mention both words. Keyword-only misses q24 "database connection settings" entirely, because nothing lexically links it to `spring.datasource.url`; semantic retrieval finds it.

**Ablations** (same query set; one parameter changed at a time):

| Change | SEMANTIC r@10 / MRR | HYBRID r@10 / MRR |
|---|---|---|
| defaults | 1.000 / 0.914 | 0.983 / 0.876 |
| `w_symbol` = 1.0 | 1.000 / 0.914 | 0.983 / 0.859 |
| `w_symbol` = 2.0 | 1.000 / 0.914 | 0.983 / 0.859 |
| floor 0.30 | 1.000 / 0.914 | 0.983 / 0.876 |
| floor 0.50 | 0.922 / 0.847 | 1.000 / 0.911 |

**Decision:** keep the defaults.
- `w_symbol` = 1.5 is the best of the three tested values.
- A floor of 0.50 improves HYBRID on this fixture but cuts SEMANTIC recall. 25 chunks is too small a basis to move the floor, so it is re-checked with a larger fixture in M5.

Not run yet: the ablations without the header in the embedding input, and the HNSW `ef_search` sweep (this fixture always uses the exact path).

**Stub regression baseline (every build, `RetrievalEvalIT`, deterministic bag-of-words vectors):**
- KEYWORD r@10 0.950 / MRR 0.738
- SEMANTIC 0.906 / 0.684
- HYBRID 0.939 / 0.774

Those values minus rounding are the floors the build enforces.

## Run #3 · 2026-11-30 · DS-RET for JS/TS fixtures (P4-34) · Ollama 0.40.11 · bge-m3:latest · Apple M4

**Setup:** same procedure as Run #2. Query sets: `next-blog-queries.yaml` (15: 5 identifier, 7 natural-language, 3 conceptual) and `express-todo-queries.yaml` (12). Defaults: similarity floor 0.40, weights 1.0 / 1.0 / 1.5. Command: `./mvnw verify -Plive-ai -Dit.test=RetrievalLiveAiIT` (reports in `target/retrieval/live-<fixture>.md`).

| Fixture | Mode | recall@5 | recall@10 | MRR |
|---|---|---|---|---|
| next-blog | KEYWORD | 0.933 | 0.933 | 0.883 |
| next-blog | SEMANTIC | 0.933 | 0.933 | 0.933 |
| next-blog | HYBRID | 0.933 | **0.933** | 0.900 |
| express-todo | KEYWORD | 1.000 | 1.000 | 0.875 |
| express-todo | SEMANTIC | 1.000 | 1.000 | 0.958 |
| express-todo | HYBRID | 1.000 | **1.000** | 0.958 |
| spring-petshop (re-run) | HYBRID | 0.944 | 0.983 | 0.859 |

- Both JS/TS fixtures are above the 0.80 HYBRID recall@10 target [Measured].
- **The only miss is next-blog n14, "what does this project do".** Its README never says "project", and its semantic similarity stays below the 0.40 floor, so nothing is returned. This is the same floor trade-off as in Run #2.
- **spring-petshop's HYBRID MRR** came out at 0.859 against 0.876 in Run #2. Same settings, different run; the cause wasn't investigated (top-10 recall is unchanged).
- **Stub baselines enforced on every build (bag-of-words vectors), HYBRID r@10 / MRR:** next-blog 0.933 / 0.876, express-todo 1.000 / 0.875.

## Run #4 · 2026-11-30 · Learning-path generation (P5-14, gate G5) · Ollama 0.40.11 · Apple M4 · 16 GB

**Harness:** `LearningLiveAiIT` (`./mvnw verify -Plive-ai -Dit.test=LearningLiveAiIT [-Dlearning.model=…]`) imports each fixture, saves a Beginner profile (goal "Understand how this project works") and generates a path through the real job and API. It records the outcome, duration, modules/topics, General-concept topics, the number of deterministic repairs, and the full error for failures. The report goes to `target/learning/live.md`.

| Model · prompt | Fixture | Outcome | Duration | Modules | Topics | General-concept | Repairs |
|---|---|---|---|---|---|---|---|
| qwen3:4b (current default) · v1 | spring-petshop | ❌ INVALID_OUTPUT (outline) | 137 s | — | — | — | — |
| qwen3:4b · v1 | next-blog | ❌ INVALID_OUTPUT | 131 s | — | — | — | — |
| qwen3:4b · v1 | express-todo | ❌ INVALID_OUTPUT | 140 s | — | — | — | — |
| gemma3:4b · topics v1 | spring-petshop | ✅ | 137 s | 9 | 15 | 2 | 27 |
| gemma3:4b · topics v1 | next-blog | ✅ | 117 s | 9 | 12 | 2 | 25 |
| gemma3:4b · topics v1 | express-todo | ✅ | 50 s | 7 | 7 | 3 | 4 |
| gemma3:4b · **topics v2** | spring-petshop | ✅ | 76 s | 8 | 15 | 2 | 7 |
| gemma3:4b · **topics v2** | next-blog | ✅ | 80 s | 9 | 12 | 2 | 7 |
| gemma3:4b · **topics v2** | express-todo | ✅ | 58 s | 7 | 7 | 3 | 12 |

**Findings**
- **qwen3:4b can't generate paths on this machine.** Every failure is the P2-14 pattern: the always-on reasoning used the whole output budget (2 500 + 1 024 thinking allowance) and returned no outline. The job fails cleanly; no partial path is stored (NFR-013), and the UI shows the reason and a hint to choose another model.
- **gemma3:4b succeeds on all three fixtures** in 1–2.5 minutes. Every stored anchor is validated against the index (FR-055). Topics without a valid anchor are labelled General concept (2–3 per path, mostly the Beginner foundations, which have no code anchors by design).
- **Repairs by kind, topics v1 → v2 (3 fixtures):** wrong-module topics 29 → 0; duplicate topics 9 → 0; unknown anchor ids 5 → 10; weak-objective regenerations 5 → 5; objectives completed deterministically 3 → 3; outline repairs 5 → 7. With v1 the model wrote topics for prerequisite keys, symbol names (`OwnerRepository`, `db.Post`) and second topics per concept. v2 lists the exact keys and count and forbids these. Total repairs fell from 56 to 26, and the larger fixtures generate about 40% faster.
- **Remaining quality limits:**
  - gemma3:4b plans many small modules (7–9 modules for 7–15 topics);
  - it sometimes invents anchor ids (removed by the validator; the topic falls back to the concept's top deterministic anchor);
  - each of the 5 weak-objective cases was resolved by the one allowed regeneration or deterministic completion.

**Recommendation (owner decision at G5; tied to G2a):** route `LESSON_GENERATION` to **gemma3:4b** by default. Keep qwen3:4b selectable, with a warning that it is a reasoning model. **Approved at G5 (2026-11-30):** the default is now gemma3:4b (`AiSettings`, migration `V062` for existing installs whose route still has the old default).
