# Implementation Status

Last updated: 2026-11-29

| Milestone | Status | Notes |
|---|---|---|
| M0 Planning & specifications | ✅ Done (awaiting owner review) | PRD (+ personas, user stories, MVP scope), architecture set (8 docs in `architecture/`), UI/UX design spec (4 docs in `design/`), AI engine spec (7 docs in `ai/`), database design (3 docs in `database/`), API contracts (`api/`), roadmap written |
| M1 Foundation | ⏳ Not started | |
| M2 Local AI | ⏳ Not started | |
| M3 Secure import & explorer | ⏳ Not started | |
| M4 Analysis & overview | ⏳ Not started | |
| M5 Indexing & search | ⏳ Not started | |
| M6 Deep Dive & tutor | ⏳ Not started | |
| M7 Learning paths | ⏳ Not started | |
| M8 Quizzes & evaluation | ⏳ Not started | |
| M9 Progress tracking | ⏳ Not started | |
| M10 Hardening & release | ⏳ Not started | |

## Working features
None yet. There's no application code in the repository.

## Known limitations / open items
- Open questions for the owner are in `product/PRD.md` §12.2.
- Awaiting approval: FR-157 (global learning navigation). See `product/MVP_SCOPE.md` §6.
- Ollama facts measured 2026-11-29: version 0.40.11, five models installed; `qwen3:4b` can't disable thinking (impact measured in M2). Items marked [Verify M2] in `ai/MODEL_ROUTING.md` need tests before use.
- bge-m3 embedding output verified 2026-11-29: 1024 dimensions, L2-normalised. The schema stores the dimension per index version rather than hardcoding it.
