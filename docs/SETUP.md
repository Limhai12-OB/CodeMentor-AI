# CodeMentor AI — Local Setup

Task P0-05 · Last verified 2026-11-29 on macOS (Apple Silicon, 16 GB). Everything runs on your machine; no accounts or API keys.

## 1. Prerequisites

| Tool | Version | Check | Notes |
|---|---|---|---|
| Java (JDK) | 21 | `java -version` | Temurin/OpenJDK. Maven isn't needed: the repo ships the Maven wrapper (`./mvnw`) |
| Node.js | 24 LTS | `node -v` | Includes Corepack |
| pnpm | 12 | `pnpm -v` | `corepack enable` activates the version pinned in `frontend/package.json` |
| Docker | Desktop 4.x / Engine 29+ | `docker info` | Runs PostgreSQL + pgvector. Allow ≥ 4 GB memory |
| Ollama | ≥ 0.40 | `ollama --version` | Needed from Phase 2 (AI features). Runs natively for GPU/Metal access |

AI models used from Phase 2 (pull once, about 13.7 GB on disk in total):
```sh
ollama pull qwen3:4b
ollama pull qwen2.5:7b
ollama pull gemma3:4b
ollama pull llama3.2:3b
ollama pull bge-m3
```

## 2. First-time setup

```sh
git clone https://github.com/Limhai12-OB/CodeMentor-AI.git
cd CodeMentor-AI

./scripts/setup-env.sh          # creates .env with random local database passwords (never commit it)
docker compose up -d db         # PostgreSQL 17 + pgvector 0.8.7 on 127.0.0.1:5432

cd frontend && corepack enable && pnpm install && cd ..
```

## 3. Run (development)

Two terminals:

```sh
# Terminal 1 — backend on http://127.0.0.1:8080
cd backend && ./mvnw spring-boot:run

# Terminal 2 — frontend on http://127.0.0.1:3000
cd frontend && pnpm dev
```

Open http://localhost:3000. The dashboard shows live facts from the backend (version, PostgreSQL and pgvector versions, data directory). If the backend isn't running, the app shows a "Can't reach the CodeMentor backend" banner and retries automatically.

The backend reads the database password from the repository-root `.env` (via `spring.config.import`), so no variables need exporting.

## 4. Run the full stack in Docker (optional)

```sh
docker compose --profile app up -d --build
```
This builds and runs the backend and frontend images next to the database. Ports are published on 127.0.0.1 only (3000, 8080, 5432). Stop with `docker compose --profile app down` (data volumes are kept; `down -v` deletes them).

Ollama keeps running on the host. If you saved `http://localhost:11434` as the Ollama address while running CodeMentor directly on your computer, the Docker backend reaches it through `host.docker.internal` (`CODEMENTOR_AI_LOOPBACK_ALIAS`), so you don't need to change the setting when you switch. Verified on 2026-12-01 (P10-10).


## 5. Checks

| What | Command | Needs |
|---|---|---|
| Backend: format, unit, module boundaries, integration tests (Testcontainers) | `cd backend && ./mvnw verify` | Docker running |
| Backend: fix formatting | `cd backend && ./mvnw spotless:apply` | — |
| Backend: update API snapshot after an intentional API change | `cd backend && ./mvnw verify -Dopenapi.update=true` then `cd ../frontend && pnpm gen:api` | Docker |
| Frontend: lint, types, unit/component tests | `cd frontend && pnpm lint && pnpm typecheck && pnpm test` | — |
| Frontend: e2e (mocked backend, 3 viewports) | `cd frontend && pnpm exec playwright install chromium && pnpm test:e2e` | — |
| Live smoke test (real stack) | start backend + `pnpm build && pnpm start`, then `CODEMENTOR_LIVE_URL=http://127.0.0.1:3000 pnpm exec playwright test e2e/live.spec.ts --project=desktop-1280` | Running stack |

## 6. Where things live

| Item | Location |
|---|---|
| Data directory (logs now; project workspaces from Phase 3) | `~/.codementor/data` (override `CODEMENTOR_DATA_DIR`) |
| Backend log | `~/.codementor/data/logs/codementor.log` |
| Database | Docker volume `codementor_codementor-db` |
| Configuration | `.env` (secrets), `backend/src/main/resources/application.yml` (defaults) |

## 7. Troubleshooting

| Symptom | Fix |
|---|---|
| `docker compose up` says "Run ./scripts/setup-env.sh to create .env" | Run the script. It creates `.env` once and never overwrites it |
| Backend fails with "password authentication failed" | `.env` was regenerated after the database volume was created. Either restore the old `.env`, or reset the database: `docker compose down -v && docker compose up -d db` (**deletes all local data**) |
| Backend fails with "pgvector … is not installed / too old" | Use the database from `docker-compose.yml` (pinned pgvector image), not a plain PostgreSQL install |
| Port 5432/8080/3000 already in use | Stop the other service, or set `CODEMENTOR_DB_PORT` / `SERVER_PORT` (then update `CODEMENTOR_DB_URL`) |
| Frontend shows "Can't reach the CodeMentor backend" | Start the backend. Check `curl http://127.0.0.1:8080/actuator/health` |
| `./mvnw verify` integration tests fail to start | Docker must be running (Testcontainers starts a temporary pgvector container) |
| Requests rejected with `HOST_NOT_ALLOWED` | Open the app via `localhost` or `127.0.0.1`. Other host names are blocked on purpose (DNS-rebinding protection) |
