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
