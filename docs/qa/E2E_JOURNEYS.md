# End-to-end journeys (TESTING_STRATEGY §9.3) → tests (P10-07)

**Date:** 2026-12-01.
- **Browser layer:** the specs run in Playwright at 1280, 1024 and 768 px with axe, against a mocked API (`page.route`), with `pnpm test:e2e`.
- **Real-stack layer:** the same flows run against real PostgreSQL with a stub Ollama in the backend integration tests (`./mvnw verify`), and against real Ollama in `e2e/live.spec.ts` and the live-AI tests.
- **Deviation from §9.3:** the planned `docker compose --profile e2e` environment with a WireMock "Ollama" container wasn't built. The browser layer mocks the API instead, and the backend layer covers the real stack.

| # | Journey | Browser (mocked API) | Real stack |
|---|---|---|---|
| 1 | First run: health check → import ZIP → progress → Overview | ai-settings.spec, import.spec, overview.spec | ImportIT, OverviewIT; live.spec (real backend) |
| 2 | GitHub import: invalid URLs rejected inline, then a valid URL | **journeys.spec J2** | ImportIT (stub GitHub) |
| 3 | Malicious ZIP rejected with a clear message | import.test (component) | ImportIT, SafeZipExtractorTest; live.spec (zip-slip) |
| 4 | Explorer: outline, explain, citation, stop | code.spec | ExplanationIT; live.spec journey 4 (real model) |
| 5 | Sensitive file hidden, Explain disabled | code.spec | ExplanationIT, ContextRecipesIT |
| 6 | Search → result → viewer at the range | search.spec | SearchIT |
| 7 | Onboarding → path → lesson → mark complete | learn.spec, lesson.spec | LearningIT, LessonIT |
| 8 | Quiz: answer, results with rubric, dispute | practice.spec (plus keyboard-only) | AssessmentIT; QuizLiveAiIT (real models) |
| 9 | Progress, recommendations, reset | progress.spec, dashboard.spec | AssessmentIT (P9-05, AC-PR-04) |
| 10 | Ollama down: indicator, non-AI features work | **journeys.spec J10**, shell.spec (E23) | AiIT, SearchIT (keyword fallback) |
| 11 | Model routing persists across a restart | ai-settings.spec (routing UI) | AssessmentIT restart test (second app instance) |
| 12 | Delete a project with confirmation | **journeys.spec J12** | ImportIT, ProgressIT (cascade) |
| 13 | A long job survives navigation | **journeys.spec J13** | JobsIT |

**Not done:** running the suites in CI. GitHub Actions has been red since 2026-11-30 (issue #10), and the owner chose to skip CI for now.
