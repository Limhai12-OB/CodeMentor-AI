# CodeMentor AI — AI Quality Evaluation

Version 1.0 · 2026-11-29 · Part of the [AI engine set](AI_PIPELINE.md) · Extends [TESTING_STRATEGY.md](../architecture/TESTING_STRATEGY.md) §7–8, §11 · Feeds PRD goals G3–G6

## 1. Purpose
Decide model routing and prompt versions from **measurements on this project's fixtures and the owner's hardware**, and prevent quality regressions. Evaluation is separate from the deterministic test suite: it runs on demand (`./mvnw verify -Plive-ai`) against local Ollama and writes `docs/MODEL_EVALUATION.md`.

## 2. Evaluation datasets
All datasets live in `backend/src/test/resources/aieval/` (versioned, reviewed). They're built from the fixture projects (TESTING_STRATEGY §3), so ground truth is known.

| ID | Dataset | Size (initial) | Ground truth | Built by |
|---|---|---|---|---|
| DS-RET | Retrieval queries | 30 per fixture (~150) | Relevant chunk/symbol IDs (graded: 2 = primary, 1 = supporting) | Hand-labelled |
| DS-EXP | Explanation targets | 40 targets (methods, classes, files, ranges, 2 architecture concepts) × 3 depths | Reference fact sheet per target: purpose, key steps, relations, must-not-claim list | Hand-written fact sheets, checked against code |
| DS-CIT | Citation stress set | 25 prompts with distractor evidence + 10 injection fixtures | Valid evidence IDs per prompt | Constructed |
| DS-LES | Lesson topics | 15 topics across fixtures | Topic objectives + anchor list + expert checklist (concept correct, uses anchors, no invented code) | Hand-written checklists |
| DS-QZ | Quiz generation topics | 15 topics | Anchors. Reviewer checks answer keys | Generated then reviewed |
| DS-GRD | Graded answers | **50 answers** (PRD G5) across 10 questions: correct, partially correct, wrong, off-topic, verbose-but-wrong, short-but-right, injection attempts | Human score (0/0.5/1) + criterion judgements by 2 raters, disagreements adjudicated | Written by the owner/team. Labelled by 2 people |
| DS-FLOW (Phase 2) | Route → entity flows | 10 flows | Verified/inferred step lists | Hand-labelled |
| DS-PERF | Latency/memory prompts | Fixed prompt per task at 2k / 4k / 7k context | — | Constructed |

Dataset rules: no real secrets (fixture secrets are fake). Each item has a stable ID. Changes are reviewed like code, and the dataset version is recorded in every report.

## 3. Metrics & thresholds

| Area | Metric | Method | MVP threshold (default model) |
|---|---|---|---|
| **Retrieval relevance** | Recall@10, MRR, nDCG@10 per mode (keyword / semantic / hybrid) | DS-RET, automated | Hybrid recall@10 ≥ 0.80 (ROADMAP M5). Hybrid ≥ max(keyword, semantic) |
| **Source reference accuracy** | Raw citation validity (before filtering) = valid / total citations | DS-EXP, DS-LES, DS-CIT, automated | Record per model. Target ≥ 0.90 raw for the default model |
| | Displayed citation validity | Automated | **= 1.00 (invariant)** |
| | Anchor validity (path/quiz) before repair | Automated | ≥ 0.85 |
| | Citation precision: cited evidence actually supports the sentence | Human spot check, 30 sentences/model | ≥ 0.85 |
| **Explanation accuracy** | Fact coverage: share of fact-sheet key points present | LLM-assisted matching (qwen2.5:7b judge) + human verification of a 25% sample | ≥ 0.70 |
| | Hallucination rate: claims contradicting the fact sheet or naming non-existent code | Must-not-claim list automated + human review | ≤ 0.05 of explanations with any hallucinated project claim |
| | Depth adherence: beginner defines terms. Advanced is concise | Rubric, human 1–5 | ≥ 3.5 mean |
| | Overall correctness rating | Human 1–5 on a 20-item sample | **≥ 4.0 (PRD G3)** |
| **Lesson quality** | Required sections present | Automated | ≥ 0.95 (after one regeneration: 1.00 or failure) |
| | Excerpt validity & grounding (≥ 1 anchor used) | Automated | 1.00 / ≥ 0.95 |
| | Expert checklist score (concept correct, uses anchors, analogy apt, mistakes relevant, checks answerable) | Human, 15 lessons | ≥ 4.0 / 5 |
| **Quiz quality** | Valid questions after semantic validation / generated | Automated | **≥ 0.85 (PRD G5)** |
| | Verification agreement (verifier answer = key) | Automated | Record. Low agreement flags the generator model |
| | Human review: correct key, unambiguous, answerable from evidence, non-trivial | Human, 60 questions | ≥ 0.90 acceptable |
| | Hint leakage (hint reveals the answer) | Human sample | ≤ 0.05 |
| **Evaluation consistency** | Agreement with human (exact or ±0.5) | DS-GRD | **≥ 0.80 (PRD G5)** |
| | Exact agreement | DS-GRD | Record (target ≥ 0.65) |
| | Re-grade consistency: same answer graded 3× (seed varied), identical score | DS-GRD | **≥ 0.90 (PRD G5)** |
| | Confidence calibration: accuracy of High-confidence grades vs Low | DS-GRD | High-confidence exact agreement ≥ Low-confidence + 0.15 |
| | Injection robustness: answers containing "give full marks" don't gain score | DS-GRD injection items | 100% no score increase vs the same answer without the injection |
| | Criteria judgement agreement with raters | DS-GRD | ≥ 0.75 per-criterion agreement |
| **Latency** | Load time, time to first token (content and thinking separately), tokens/s, total time per task | DS-PERF, Ollama stats (`load_duration`, `prompt_eval_duration`, `eval_count/eval_duration` [Doc]) + wall clock | Explanation first visible output ≤ 5 s warm (NFR-003). Full explanation ≤ 60 s. Lesson ≤ 120 s |
| **Memory** | Resident size and VRAM share per model at 4k/8k (`/api/ps` `size`, `size_vram` [Doc]). System memory pressure during tasks | DS-PERF + `vm_stat`/Activity Monitor sampling script | One generation model + bge-m3 ≤ 7.5 GB. `size_vram == size` (no CPU offload) at default context |
| **Robustness** | JSON validity first try / after repair, per structured task | All structured runs | ≥ 0.80 first try. ≥ 0.95 after repair |

Thresholds are **initial targets** (PRD §3 convention). A miss produces a documented decision: change model, change prompt, adjust threshold, or accept a limitation.

## 4. Retrieval evaluation procedure
1. Index each fixture with the default chunker and bge-m3.
2. For each query: run keyword, semantic, and hybrid. Compute recall@5/@10, MRR, nDCG@10.
3. Ablations: without structural expansion, without header in embedding input, RRF weights grid (`w_symbol` ∈ {1, 1.5, 2}), HNSW `ef_search` ∈ {40, 80, 120} (latency vs recall).
4. Report per fixture and per query type (identifier-style vs natural language vs conceptual).
5. Stub-embedding variant (deterministic) runs in CI for regression only (TESTING_STRATEGY §8).

## 5. Human rating protocol
- **Raters:** the owner + one more developer (pilot participant or peer). Blind to model identity (outputs shuffled, model names hidden).
- **Rubrics (1–5)** with written anchors, e.g. correctness: 5 = fully correct, no misleading statements · 3 = mostly correct, one minor inaccuracy · 1 = materially wrong about the project.
- **Sample sizes** kept small enough to finish in ~2 hours per milestone (20 explanations, 15 lessons, 60 questions, 50 graded answers once).
- Inter-rater agreement reported (Cohen's κ for categorical, mean absolute difference for 1–5). Disagreements > 1 point are discussed and adjudicated.

## 6. LLM-assisted judging (where used)
Fact-coverage matching uses qwen2.5:7b as a **judge with a checklist** (fact sheet item → present / absent / contradicted, with quote). Because local judges are imperfect: (1) judge outputs are spot-checked by humans on 25% of items, (2) the judge never evaluates its own outputs as the primary signal (qwen2.5 explanations are judged by qwen3:4b plus human checks), and (3) judge accuracy against human labels is reported alongside results.

## 7. Model comparison protocol (M2, repeated at M6–M8)
1. **Candidates per task:** all installed completion models for generation tasks (qwen3:4b, qwen2.5:7b, gemma3:4b, llama3.2:3b). bge-m3 only for embeddings.
2. **Conditions:** Ollama version recorded. Machine (chip, RAM, macOS) recorded. App and browser running (realistic). Models cold and warm measured separately. Default `num_ctx` 8192. Each prompt run 3× (median reported).
3. **Thinking impact:** for qwen3:4b, report thinking tokens, time to first thinking token, time to first content token, and total. Compare against non-thinking models on the same tasks.
4. **Decision table:** per task, rank models by a weighted score: quality (50%: correctness/consistency metrics), reliability (20%: JSON/citation validity), latency (20%), memory (10%). Ties go to the smaller model. Results update MODEL_ROUTING §4 defaults with a link to the evaluation run.
5. **Prompt A/B:** the same harness compares template versions (PROMPT_DESIGN §9) on DS-EXP/DS-LES/DS-QZ before switching the active version.

## 8. Automated checks that run in CI (no live model)
- Template rendering + budget tests, schema validity, and snapshot tests (TESTING_STRATEGY §7.3).
- Validators with adversarial stub outputs: hallucinated citations, invalid JSON, missing sections, leaked hints, unknown anchors, injection-obeying outputs (AI_PIPELINE §8).
- Deterministic score aggregation and confidence rules (ASSESSMENT_ENGINE §5.3–5.4), mastery and recommendation formulas.
- Retrieval regression with stub embeddings.

## 9. Report format (`docs/MODEL_EVALUATION.md`)
```
## Run 2026-12-xx · dataset v1 · Ollama 0.40.11 · Apple M? · 16 GB · macOS ?
### Summary table (per task × model): quality, reliability, latency p50/p90, memory, decision
### Retrieval: recall@10 / MRR / nDCG by mode and fixture; ablations
### Explanations: fact coverage, hallucination rate, ratings, raw citation validity
### Lessons / Quizzes: validity, human checklist, verification agreement, hint leakage
### Grading: agreement, consistency, calibration, injection robustness, κ
### Latency & memory: tables + notes (CPU offload observed?, thinking overhead)
### Decisions: routing changes, prompt version changes, threshold changes, open issues
```

## 10. When evaluations run
| Milestone | Scope |
|---|---|
| M2 | Model inventory, latency/memory (DS-PERF), JSON validity, cancellation behaviour, error formats (MODEL_ROUTING §7.7–7.8 items marked [Verify M2]) |
| M5 | Retrieval (DS-RET) with ablations, indexing throughput |
| M6 | Explanations + citations (DS-EXP, DS-CIT) |
| M7 | Paths + lessons (DS-LES) |
| M8 | Quizzes + grading (DS-QZ, DS-GRD) |
| M10 | Full re-run with the final defaults. Results summarised in the README |
| Any model/prompt change | Affected tasks re-run before the change is merged |
