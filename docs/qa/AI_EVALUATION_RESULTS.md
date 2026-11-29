# AI Evaluation Results (QA view)

**Date:** 2026-11-29 · **Build:** `main` @ 2daa609 · **Machine:** Apple M4, 16 GB, macOS 26.6.2 · **Ollama:** 0.40.11 · Models: qwen3:4b, qwen2.5:7b, gemma3:4b, llama3.2:3b, bge-m3

## 1. What could and couldn't be evaluated

| Requested area | Status | Why |
|---|---|---|
| Explanation accuracy, source reference accuracy, hallucinations | ⛔ **Not evaluable** | Code explanations (Phase 6) aren't implemented: no prompt template, no evidence builder, no citation validator. There's no output to judge. |
| Retrieval relevance | ⛔ **Not evaluable** | Parsing, indexing and semantic search (Phase 4) aren't implemented. |
| Lesson quality | ⛔ **Not evaluable** | Lesson generation (Phase 7) isn't implemented. |
| Quiz accuracy, answer-evaluation consistency | ⛔ **Not evaluable** | Practice Lab (Phase 8) isn't implemented. |
| Model timeouts | ✅ Evaluated | Automated (fake Ollama) + live |
| Invalid structured output | ✅ Evaluated | Automated + live measurement |
| Context limits | ⚠ Partly | Router clamps `num_ctx` to the model maximum (unit test). Prompt-size budgeting (RAG_SPECIFICATION §8) has no producer yet |
| Local model performance | ✅ Evaluated (live) | MODEL_EVALUATION.md run #1 |

"Use actual source files as evidence" can't be applied to explanation quality, because no feature produces explanations of source files yet. **No quality numbers are reported, because none were measured.**

## 2. Measured results (live, real models)

Source: `ModelEvaluationLiveAiIT` and `OllamaLiveAiIT`, executed 2026-11-29 (full table: [MODEL_EVALUATION.md](../MODEL_EVALUATION.md) run #1). Medians of 3 runs, `num_ctx` 8192.

| Model | Warm first token | First answer token | Explanation total | tok/s | Resident | JSON valid (first try) |
|---|---|---|---|---|---|---|
| llama3.2:3b | 39 ms | 39 ms | 4.6 s | 42.9 | 3.04 GB | 3/3 |
| gemma3:4b | 82 ms | 82 ms | 6.1 s | 35.7 | 2.89 GB | 3/3 |
| qwen3:4b (current default for 4 tasks) | 48 ms | **15.5 s** | **24.4 s** | 27.8 | 3.88 GB | **0/3** |
| qwen2.5:7b | 73 ms | 73 ms | 13.9 s | 19.1 | 4.99 GB | 3/3 |
| bge-m3 | — | — | 32 chunks / 2.1 s | — | 0.69 GB | 1024-dim, L2 = 1.0 |

## 3. Robustness checks

| ID | Check | Result | Evidence |
|---|---|---|---|
| AIQ-01 | Invalid JSON → one repair, then `INVALID_OUTPUT` | ✅ PASS | `AiIT.structuredOutputIsRepairedOnceThenRejected` |
| AIQ-02 | Reasoning exhausts the budget → fail fast, no pointless repair | ✅ PASS | `AiIT.reasoningThatExhaustsTheBudgetFailsFastWithoutRepair`; live: qwen3:4b `done_reason=length`, empty content |
| AIQ-03 | Idle-stream and total timeouts | ✅ PASS | `OllamaClientTest.idleStreamTimesOut` (stops < 4 s with 600 ms idle limit) |
| AIQ-04 | Cancellation stops server-side generation | ✅ PASS (live) | Next request after cancel 227 ms vs 194 ms baseline |
| AIQ-05 | Mid-stream error line / truncated stream | ✅ PASS (fake) · ⚠ not reproducible live | `OllamaClientTest.errorLineInsideStreamIsReported`, `truncatedStreamIsAProtocolError` |
| AIQ-06 | `think:false` behaviour of qwen3:4b | ✅ Verified | Reasoning still produced (241 tokens) and leaks into `content`, so the router never sends it |
| AIQ-07 | Health-check probe validates a usable answer | ❌ **FAIL** | qwen3:4b probe (8 tokens) returns `content=''`, `done_reason=length`, yet the check reports OK → **QA-003** |
| AIQ-08 | Grounding / citation validation of model output | ⛔ Blocked | No producer (P6) |
| AIQ-09 | Prompt injection from repository content | ⛔ Blocked | No repository content in prompts yet (P6) |

## 4. Conclusions

1. **The AI plumbing is solid; AI quality is unmeasured.** Timeouts, cancellation, structured-output repair, fallbacks and error mapping are tested both automatically and against real models.
2. **The current default model choice is a product risk (QA-007, QA-008).** qwen3:4b, the default for tutor chat, explanations, lessons and quiz generation:
   - produced **no valid structured output** within the routed budget;
   - takes **15.5 s to the first answer token**, which puts NFR-003 (≤ 5 s) at risk.

   The proposals in MODEL_EVALUATION.md are waiting for the owner's decision (gate G2a).
3. Quality evaluation (DS-EXP, DS-LES, DS-QZ, retrieval recall@10 ≥ 0.80) must run in Phases 4–8 before any MVP claim about teaching quality.
