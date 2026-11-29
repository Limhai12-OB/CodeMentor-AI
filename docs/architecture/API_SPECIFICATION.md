# API Specification (superseded)

Replaced by **[`docs/api/API_CONTRACTS.md`](../api/API_CONTRACTS.md)** (v1.0, 2026-11-29), which is aligned with the database design in [`docs/database/`](../database/DATABASE_DESIGN.md). Main changes:
- `POST /projects/{id}/reindex` → `POST /projects/{id}/analysis` (`mode`, `scope`). `GET …/index-status` → `GET …/analysis/status`.
- `PUT /topics/{id}/status` → `PUT /topics/{id}/progress`. `GET …/progress/concepts` → `GET …/progress/mastery`.
- AI settings split into `/ai/connection`, `/ai/routing`, `/ai/runtime` (the aggregate `GET /ai/settings` remains).
- New: file metadata, symbol relations/related, answer upsert + evaluate, sessions.

The previous version is in git history (commit `9bdaf3d`).
