# Acceptance-criteria coverage (gate G9, P9-11)

Generated on 2026-12-01 from `docs/product/PRD.md` (58 MVP acceptance criteria), the layer plan in `docs/architecture/TESTING_STRATEGY.md` §13, and the test sources.
- A test listed by name refers to the criterion by ID (`AC-QZ-01` or `AC_QZ_01`).
- For criteria whose tests didn't cite the ID, the mapping was checked by reading the test's assertions; those tests are named with their method.
- Every listed test passes in the build at the time of writing: backend `./mvnw verify`, frontend `pnpm test` and `pnpm test:e2e`.

**Summary:** 55 covered · 3 partial · 0 without tests.

**Partial criteria, and what is missing:**
- **AC-QZ-07:** grading agreement against the two-rater labels. The labelled set exists (`aieval/ds-grd.yaml`), but its labels are the author's draft. The owner and one rater score it with `docs/qa/G8_GRADING_RATER_SHEET.md`.
- **AC-AI-07:** an end-to-end run with outbound network blocked except loopback. The automated suite only uses loopback services and checks the declared destinations. The blocked-network run is planned for Phase 10 (security and privacy pass).
- **AC-X-03:** a manual keyboard walkthrough of the primary flows. Automated axe scans run on every e2e page at three viewports.

**Manual checks that complement automated coverage:**
- AC-IMP-06: import a real public GitHub repository.
- AC-AI-01: the live AI settings run against a real Ollama.
- The open human ratings: G6 explanations, G7 lesson checklist, G8 question review.

| AC | Criterion | Planned layers (TS §13) | Tests | Status |
|---|---|---|---|---|
| AC-IMP-01 | Given a valid ZIP of `spring-petshop`, when I upload it, then the project reaches `READY`, the explorer shows all files, and metadata shows … | I,E | ImportIT | Covered |
| AC-IMP-02 | Given a ZIP containing an entry `../../evil.txt`, when I upload it, then the import fails with "unsafe path in archive", no file exists outs… | U,I,E | ImportIT; SafeZipExtractorTest; import.test.tsx | Covered |
| AC-IMP-03 | Given a ZIP with an absolute-path entry, a symlink entry, or a nested ZIP, when I upload it, then absolute paths fail the import, symlinks a… | U,I | ImportIT.symlinksAreSkippedAndNestedArchivesStoredAsBinary; SafeZipExtractorTest.zipSlipAbsoluteAndControlNamesAreRejected, symlinksAreSkippedAndReportedNeverCreated, nestedArchivesAreStoredButNotOpened | Covered |
| AC-IMP-04 | Given a zip bomb (ratio > 100:1), when I upload it, then extraction aborts before exceeding the uncompressed limit, with a size-limit messag… | U,I | ImportIT.zipBombIsStoppedAndCleanedUp; SafeZipExtractorTest.zipBombIsStoppedByTheRatioRule | Covered |
| AC-IMP-05 | Given a ZIP over 200 MB or with more than 50 000 entries, when I upload it, then it's rejected with the specific limit named. | U,I | ImportIT | Covered |
| AC-IMP-06 | Given the URL `https://github.com/{owner}/{repo}` of a public repository, when I import it, then the project reaches `READY` and records the… | I (stub GitHub), E, M (real repo) | ImportIT.githubImportResolvesDownloadsStripsTopFolderAndRecordsTheCommit (stub GitHub); real repository: manual | Covered (manual real-repo check pending) |
| AC-IMP-07 | Given `http://github.com/a/b`, `https://github.com.evil.com/a/b`, `https://gist.github.com/x`, `file:///etc/passwd`, or `https://169.254.169… | U,E | GithubUrlValidatorTest; ImportIT | Covered |
| AC-IMP-08 | Given a GitHub 404 or 403 rate-limit response, when importing, then the user sees "Repository not found or private" or "GitHub rate limit re… | I | import.test.tsx | Covered |
| AC-IMP-09 | Given a project containing `.env`, `id_rsa`, and a Java file with an AWS access key literal, when imported, then `.env` and `id_rsa` are fla… | I,E | ImportIT; code.spec.ts; code.test.tsx | Covered |
| AC-IMP-10 | Given an import in progress, when I click Cancel, then the job ends `CANCELLED` and all partial data is removed. | I | ImportIT | Covered |
| AC-IMP-11 | Given an existing project, when I choose Delete, then a confirmation naming the project appears. On confirm, files, index, and learning data… | I,E | projects.test.tsx | Covered |
| AC-IMP-12 | Given a project already imported from the same archive, when I import it again, then a duplicate warning appears and, if I proceed, a separa… | I,C | ImportIT.duplicatesAreDetectedAndReimportCreatesASeparateProject | Covered |
| AC-INT-01 | Given each fixture project, when analysis completes, then extracted symbols, resolved dependencies, technologies, and entry points match the… | G | AnalysisGoldenIT | Covered |
| AC-INT-02 | Given `spring-petshop`, then technologies include Spring Boot (with version from `pom.xml`), Spring Data JPA, and JUnit, each with an eviden… | G | OverviewIT.technologiesComeWithVersionsAndEvidenceLines; AnalysisGoldenIT (golden files) | Covered |
| AC-INT-03 | Given `next-blog` with a `tsconfig` path alias `@/lib/*`, then imports using `@/lib/db` resolve to `src/lib/db.ts`. | G | JsResolverTest | Covered |
| AC-INT-04 | Given a file with a syntax error, when analysed, then the job completes, the file has a diagnostic, and its content is still chunked by line… | G,I | OverviewIT.diagnosticsAreFilterableAndPaged (legacy/Broken.java diagnostic); SearchIT.statusReportsAFullyEmbeddedIndex (job completes, 1 failed file); ChunkerTest (FAILED file chunked by lines) | Covered |
| AC-INT-05 | Given analysis is complete but embeddings are still running, when I search "owner repository", then keyword results are returned. | I | SearchIT | Covered |
| AC-INT-06 | Given indexing is complete for `spring-petshop`, when I search "where are pets saved to the database", then the repository/service class han… | R,E | RetrievalLiveAiIT | Covered |
| AC-INT-07 | Given any query, then no result comes from a sensitive file or another project. | I | SearchIT | Covered |
| AC-INT-08 | Given identical input analysed twice, then the extracted facts are identical. | G | AnalysisGoldenIT; JavaAnalyzerTest | Covered |
| AC-OV-01 | Given a `READY` project, when I open the Overview, then technologies, structure, main modules, entry points, and indexing status are display… | I,E | OverviewIT; live.spec.ts; overview.test.tsx | Covered |
| AC-OV-02 | Given `spring-petshop`, then the architecture view shows controller → service → repository layers, and the module graph is interactive (clic… | G,C | overview.test.tsx | Covered |
| AC-OV-03 | Given Ollama is stopped, when I open the Overview, then everything except the AI narrative renders, and the narrative area explains AI is un… | C,E | narrative.test.tsx | Covered |
| AC-OV-04 | Given an AI narrative is generated, then every citation in it links to an existing file and line range. | U,I | AiMarkdown.test.tsx; narrative.test.tsx | Covered |
| AC-LP-01 | Given a `READY` project and completed onboarding, when I generate a path, then I get ≥ 1 module, each with ≥ 1 topic, and each topic has obj… | I,E | LearningIT; PathPlannerTest | Covered |
| AC-LP-02 | Given generated topics, then no prerequisite cycle exists, and every topic appears after its prerequisites. | U | LearningIT; PathPlannerTest | Covered |
| AC-LP-03 | Given I rated Spring Boot "comfortable", then Spring Boot-specific topics are marked optional. | U,I | LearningIT; PathPlannerTest | Covered |
| AC-LP-04 | Given an LLM response that references a non-existent file `src/FakeService.java`, then that anchor is removed (validator unit test), and the… | U | LearningIT; PathPlannerTest | Covered |
| AC-LP-05 | Given I open a topic for the first time, then a lesson is generated, its code excerpts match the anchored source lines exactly, and the topi… | I,E | LessonIT | Covered |
| AC-LP-06 | Given a lesson exists, when I regenerate it and generation fails, then the previous lesson is still shown, along with an error and a retry a… | I,C | LessonIT.aFailedRegenerationKeepsThePreviousLesson_FR_060; lesson.test "a failed regeneration keeps the current lesson visible (FR-060)" | Covered |
| AC-LP-07 | Given an active path, when I generate a new one, then I must confirm, and the old path remains accessible as archived, with its progress. | I | LearningIT | Covered |
| AC-DD-01 | Given a parsed Java file, when I open it, then the viewer shows syntax highlighting and an outline of its classes and methods with correct l… | C,E | live.spec.ts | Covered |
| AC-DD-02 | Given I select a method and request an explanation, then the response streams and contains the Purpose, Walkthrough, Concepts, Related code,… | I,E | code.test.tsx | Covered |
| AC-DD-03 | Given the model outputs a citation to a non-existent path or out-of-range lines, then that citation isn't displayed (validator unit test + i… | U,I | CitationValidatorTest; ExplanationIT | Covered |
| AC-DD-04 | Given I ask the tutor about something not in the project (e.g. "how does the payment gateway work?" in `express-todo`), then the answer stat… | I | ChatIT | Covered |
| AC-DD-05 | Given I select a sensitive file, then the Explain action is disabled with an explanation. | I,E | ExplanationIT; code.spec.ts; code.test.tsx | Covered |
| AC-DD-06 | Given an explanation is streaming, when I click Stop, then generation stops within 2 s and the partial answer is kept, labelled "stopped". | I,E | ExplanationIT; code.test.tsx | Covered |
| AC-QZ-01 | Given a topic with code anchors, when I start its quiz, then I get 5 questions (default) of ≥ 2 types, including ≥ 1 code-reading question w… | I,E | AssessmentIT | Covered |
| AC-QZ-02 | Given generated questions with two correct options or an unresolvable anchor, then those questions are regenerated or dropped, and fewer tha… | U,I | AssessmentIT; QuizValidatorTest | Covered |
| AC-QZ-03 | Given I answer a multiple-choice question, when I submit, then it's graded deterministically and the correct answer and source link are show… | U,E | AssessmentIT | Covered |
| AC-QZ-04 | Given I submit a free-text answer, then I receive a score in {0, 0.5, 1}, feedback, and (if wrong or partial) a misconception, plus the rubr… | I,E | AssessmentIT.anAttemptIsAnsweredAndGraded_AC_QZ_03_04 (rubric score 0/0.5/1, feedback, rubric and model answer), writtenAnswersWaitWhileTheAiIsDown_FR_100 (misconception); practice.test S7b results | Covered |
| AC-QZ-05 | Given the evaluation model is unavailable, when I submit a quiz, then objective questions are graded and free-text answers show "pending eva… | I | AssessmentIT | Covered |
| AC-QZ-06 | Given I flag a grade as "I disagree", then the flag is stored and the answer doesn't affect concept mastery. | I,E | AssessmentIT; MasteryCalculatorTest; practice.spec.ts | Covered |
| AC-QZ-07 | *(evaluation)* Given the 50-answer labelled set, then grading agreement and consistency meet the G5 targets, recorded in `MODEL_EVALUATION.m… | L | GradingLiveAiIT (MODEL_EVALUATION Run #7): consistency 1.00, injection 5/5; agreement vs author draft only | Partial: two-rater labels pending (P8-16) |
| AC-PR-01 | Given I complete a lesson and pass its quiz with ≥ 70%, then the topic shows "completed" and module/overall percentages update. | I,E | AssessmentIT.anAttemptIsAnsweredAndGraded_AC_QZ_03_04 (passing completes the topic), progressSummaryMasteryHistorySessionsAndRecommendations_P9_05 (module/overall counts); e2e/practice.spec (Topic completed) | Covered |
| AC-PR-02 | Given I've answered ≥ 2 questions for a concept with average recency-weighted score < 0.5, then it appears under weak areas, and a recommend… | U,I | MasteryCalculatorTest | Covered |
| AC-PR-03 | Given progress exists, when the application restarts, then all progress, history, and attempts are intact. | I | AssessmentIT; AssessmentIT.progressHistoryAndAttemptsSurviveARestart_AC_PR_03_AC_AI_03 (second app instance on the same database serves identical progress, mastery, history, sessions, attempts, topic status) | Covered |
| AC-PR-04 | Given I reset progress and confirm, then topic statuses, attempts, and mastery are cleared, and the path and project remain. | I,E | AssessmentIT; progress.test.tsx | Covered |
| AC-AI-01 | Given Ollama is running with the default models, when I open Settings, then the installed models are listed and the health check passes for … | I,E, M (real Ollama) | AiIT.modelsReportCapabilitiesThinkingVerifiedDimensionAndMemoryEstimate, healthCheckProbesEachModelOnceAndLeavesNothingLoaded; e2e/live.spec (real Ollama, when CODEMENTOR_LIVE_URL is set) | Covered (live run is manual) |
| AC-AI-02 | Given Ollama is stopped, then the global indicator shows "AI unavailable", AI actions are disabled with explanations, and import/explorer/ke… | C,E | code.spec.ts | Covered |
| AC-AI-03 | Given I assign `gemma3:4b` to lesson generation, then the setting persists across restarts and lesson generation requests use `gemma3:4b` (v… | I,E | AssessmentIT; AiIT routing tests + generationStreamsAndLogsMetadataOnly (request uses the routed model, logged); AssessmentIT restart test (routing identical after restart) | Covered |
| AC-AI-04 | Given I try to assign a model that isn't installed, then the assignment is rejected and the `ollama pull` command is shown. | I,C | AiIT.routingOnlyAcceptsInstalledCompatibleModels (MODEL_NOT_INSTALLED), healthCheckReportsMissingModelsWithInstallCommand; AiSettings.test E6 | Covered |
| AC-AI-05 | Given I change the embedding model, then a re-index warning appears and existing indexes are marked stale, but they're still searchable unti… | I | SearchIT; AiIT.changingTheEmbeddingModelRequiresReindexing (REINDEX_REQUIRED); SearchIT.aNewEmbeddingModelMarksIndexesStaleButTheyStaySearchable_AC_AI_05; AiSettings.test "explains re-indexing" | Covered |
| AC-AI-06 | Given I set the Ollama URL to a non-loopback host, then a persistent warning states that code will be sent to that host. | U,C | AiIT.connectionValidatesAddressesAndRequiresConfirmationForRemoteHosts; ai.test (NonLoopbackBanner); AiSettings.test non-local confirmation | Covered |
| AC-AI-07 | *(privacy)* Given outbound network access is blocked except to loopback, when I run import (ZIP), analysis, indexing, explanation, path gene… | I | PlatformIT (declared network destinations: Ollama + GitHub import only); every integration test runs against loopback fakes; e2e/live.spec checks the browser only talks to the app and backend | Partial: a run with outbound network blocked is a manual check (P10) |
| AC-X-01 | Given any data view, when its request is loading, empty, or fails, then a loading indicator, an empty state with a next action, or an error … | C | common.test (QueryState loading / empty / error with retry); per-screen state tests E1–E26 across feature tests | Covered |
| AC-X-02 | Given a long-running job, when I navigate away and return, then its current progress is still displayed. | E | learning.test (GENERATING path re-attaches to its job), overview.test E2/E3 (running analysis shown from the server's active job), QuizGenerator resumeJobId | Covered |
| AC-X-03 | *(manual + automated a11y scan)* Primary flows are keyboard-operable, and automated accessibility checks report no WCAG AA violations on mai… | C,E, M | expectAccessible (axe, WCAG 2.1 AA, no horizontal scroll) on every page at 1280/1024/768; shell.spec keyboard focus and navigation; practice.spec keyboard-only quiz journey (P10-04) | Partial: manual keyboard walkthrough pending (P10) |
