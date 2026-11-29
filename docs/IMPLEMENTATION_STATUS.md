# Implementation Status

Last updated: 2026-11-29

Task-level progress, gates, and pending decisions are tracked in **[roadmap/STATUS_TRACKER.md](roadmap/STATUS_TRACKER.md)**. This file summarises what works for users.

| Phase | Status |
|---|---|
| P0 Project preparation | 🔵 Specs complete. P0-04 (development standards) and P0-05 (setup guide) open. Awaiting gate G0 |
| P1–P10 | ⬜ Not started |

## Working features
None yet. There's no application code in the repository.

## Known limitations / open items
- Open questions for the owner are in `product/PRD.md` §12.2.
- Awaiting approval: FR-157 (global learning navigation). See `product/MVP_SCOPE.md` §6.
- Ollama facts measured 2026-11-29: version 0.40.11, five models installed; `qwen3:4b` can't disable thinking (impact measured in M2). Items marked [Verify M2] in `ai/MODEL_ROUTING.md` need tests before use.
- bge-m3 embedding output verified 2026-11-29: 1024 dimensions, L2-normalised. The schema stores the dimension per index version rather than hardcoding it.
