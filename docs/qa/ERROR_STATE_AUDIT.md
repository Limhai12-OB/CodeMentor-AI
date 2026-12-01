# Error-state audit: SCREEN_SPECIFICATION §S10 catalogue (P10-06)

**Date:** 2026-12-01. Each state in the catalogue was checked against an automated test that renders it and asserts its wording and actions. Component tests run with `pnpm test`, browser tests with `pnpm test:e2e`, backend tests with `./mvnw verify`.

| State | Name | Verified by | Result |
|---|---|---|---|
| E1 | No projects | projects.test (E1), Dashboard RecentProjects, import.spec | ✅ |
| E2 | Project importing | overview.test (E2/E3 stepper) | ✅ |
| E3 | Project analysis running | overview.test (E2/E3) | ✅ |
| E4 | Indexing (semantic not ready) | search.test (semantic not ready) | ✅ |
| E5 | Ollama unavailable | AiSettings.test, ai.test (Ollama isn't running) | ✅ |
| E6 | Model missing | AiSettings.test (missing model + install command) | ✅ |
| E7 | Model loading (cold start) | code.test "announces a cold model…" (new), ExplanationIT.aColdModelIsAnnouncedBeforeItsFirstToken_E7 (new) | ✅ |
| E8 | Waiting for model (queue) | code.test (queued: Waiting for the model), sse.test | ✅ |
| E9 | Lesson generating | lesson.test "generates the lesson when there is none yet, streaming it in" | ✅ |
| E10 | Learning path generating | learning.test (Generating your learning path, cancel) | ✅ |
| E11 | Search empty | search.test | ✅ |
| E12 | Search failed | search.test | ✅ |
| E13 | Quiz generation failed | practice.test (why generation failed, Try again) | ✅ |
| E14 | Invalid repository | import.test (rejected upload reason and fix, GitHub not-found and rate limits, unsafe archive), e2e/live.spec (zip-slip) | ✅ |
| E15 | Project processing failure | import.test (failure view with stage, reason and fix) | ✅ |
| E16 | Partial project | overview.test (Resume indexing), search.test | ✅ |
| E17 | Generation failed / timed out | code.test "…explains a failed generation with Try again" (new); lesson.test failed regeneration keeps the lesson; ExplanationIT error event | ✅ |
| E18 | Limited evidence | code.test "limited evidence and stale cached answers are labelled" | ✅ |
| E19 | Sensitive file | code.test (sensitive file hidden, Explain disabled), code.spec, live.spec | ✅ |
| E20 | No learning path yet | Dashboard.test, practice.test, progress.test, learning.test | ✅ |
| E21 | No quiz attempts yet | practice.test, progress.test | ✅ |
| E22 | Not enough data (mastery) | progress.test | ✅ |
| E23 | Backend unreachable | shell.spec, shell.test | ✅ |
| E24 | Pending evaluation | practice.test (pending evaluations) | ✅ |
| E25 | Archived path (read-only) | learning.test (archived path) | ✅ |
| E26 | 404 project/topic | overview.test (deleted project), search.test | ✅ |

**Found and fixed in this audit:**
- **E7 (model loading on a cold start)** wasn't implemented: a cold load of up to 30 s looked like a hang. The backend now sends a `loading` stream event when the model isn't in Ollama's memory, and every streaming screen shows "Loading {model} into memory… this can take up to 30 s the first time." (explanations, tutor, lesson, Overview summary) until the first token.
- **E17 (generation failed or timed out)** had backend coverage but no component test for the panel. Added one.
