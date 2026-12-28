# Runbook

How to deploy, roll back and handle an incident for workflow-engine. Commands run from the repo root. Deploys go through `make release`, `make deploy` and `make rollback` (images `workflow-engine-api`, ~580 MB, and `workflow-engine-web`, ~83 MB, tagged with the short commit hash); the target is chosen by `DEPLOY_TARGET` (`local` by default, `compose-ssh` with `DEPLOY_HOST`). The config bundle works the same against any running engine.

## Deploy

Local (Docker on this machine, Postgres from `make up` on 55434):

```
make up
make release deploy ENV=local
```

`release` builds the two images (no `REGISTRY`: they stay local; with `REGISTRY=<host>/<org>` it pushes) and then deletes this app's older commit tags, keeping the newest 2. `deploy` runs `deploy/$(DEPLOY_TARGET)/deploy.sh local <short-sha>`, then polls `/ready` for 60 s; if it never answers 200 it redeploys the previous tag and exits 1. Remote host: `DEPLOY_TARGET=compose-ssh DEPLOY_HOST=user@host REGISTRY=<registry> make release deploy ENV=prod` (`DOCKER_HOST=ssh://$DEPLOY_HOST`; the host keeps `.env.prod` with `DATABASE_URL`, `DB_USER`, `DB_PASSWORD` and the rest, never the repo). CI runs the prod deploy on main only when the `DEPLOY_HOST` secret is set. The image starts with env vars only.

Steps and checks behind it:

1. Gate the commit: `make ci` must be green (Gradle check, web gate, Cypress, Demo chapters).
2. Build the engine: `./gradlew :engine:app:bootJar` (the jar is `engine/app/build/libs/`). Run it with Java 25: `java -jar engine/app/build/libs/<jar>`.
3. Provide Postgres and set the env: `DATABASE_URL` (JDBC), `DB_USER`, `DB_PASSWORD`, plus `AUTH_MODE=live`, `RBAC_URL`, `TLS=true` and `CORS_ORIGINS` for a real environment (full table in [README](README.md)). Locally, `make up` starts the compose Postgres on 127.0.0.1:55434 and `make dev` runs the engine.
4. Start it. Flyway applies pending migrations (`engine/app/src/main/resources/db/migration`) before the app serves traffic.
5. Verify: `curl localhost:47831/health` answers `{"status":"ok"}` and `curl localhost:47831/ready` answers 200 (it checks the database).
6. Promote configuration between environments (workflows are Config; see [docs/RESOURCES.md](docs/RESOURCES.md)):
   1. Source: `curl -H 'X-User: e.admin' localhost:47831/api/v1/export > export.json` (or **Configuration > Export configuration** in the studio).
   2. Target: `curl -XPOST -H 'X-User: e.admin' -H 'Content-Type: application/json' --data @export.json <target>/api/v1/import/preview`. Read the plan: create, overwrite, unchanged, conflict, missing-ref. A missing-ref (a handler the target does not have) means deploy that build first.
   3. Target: the same call to `<target>/api/v1/import` applies it, all or nothing.
   `${VAR}` placeholders in the bundle are resolved from the target's environment; never put a secret in the file.

### Production approval (soc2.1)

`make deploy ENV=prod` refuses to start unless `APPROVER=<name of a person>` is set (a bot name is refused too), so a named human approves every prod release. After `/ready` answers it writes `releases/<tag>.json` with the approver, the UTC time, the commit, the CI run id (`GITHUB_RUN_ID`, `local` by hand) and the sha256 of `reports/security/`. `make evidence` collects these records. CI on main deploys to `staging` only; prod is always a person running `make release deploy ENV=prod APPROVER=<name>`. `make test-approval` (part of `make fast`) proves the refusal.

### Evidence (soc2.2)

`make evidence` writes `reports/evidence/<UTC date>-<short sha>/`: `ci-summary.json`, `security/` (the scanner output), `workflow-engine.nfr.json` and `restore.json` when `make nfr` / `make restore-drill` have run, the prod release records, and `MANIFEST.sha256` over all of it. CI runs it after `make ci` and uploads the folder as an artifact kept 400 days; on another provider, set `EVIDENCE_DIR` to a store with at least 400 days of retention. The folder is gitignored (`reports/`): evidence is never committed.

### Security controls (soc2.5, soc2.6)

- **Production** is `APP_ENV` `prod`, `production` or `live` (any case), or the Spring profile of that name. Both deploy targets set `APP_ENV` from `ENV`. The engine refuses to start there, before it touches the database, unless all of these hold: `AUTH_MODE=live` (`X-User` is never read), `RBAC_URL` is an `https` URL (no local user or role store), `DATABASE_URL` has `sslmode=require`, `verify-ca` or `verify-full`, and `TLS=true`. `ALLOW_RESET=true` is refused too. The log line `refusing to start in production: ...` names every setting to fix. Staging is not production: these checks do not apply there. Test: `ProductionGuardTest`, which also starts the real process and checks that it exits.
- **TLS in transit.** An HTTPS proxy sits in front of the engine and must send `X-Forwarded-Proto: https`. With `TLS=true` any other request answers 426, except `/health` and `/ready`; a proxy that omits the header gets 426 on everything else. `sslmode=require` encrypts the database connection but does not check the server's certificate: prefer `verify-full` where the host gives you its CA.
- **Encryption at rest** is inherited from the host (managed Postgres or disk encryption, covered by the host's own SOC 2 report: carve-out). The engine does not encrypt storage itself.

## Rollback

1. Pick the previous tag: `docker images workflow-engine-api` (local) or `git log --oneline`.
2. Redeploy it: `make rollback ENV=local TAG=<previous-tag>` (same `DEPLOY_TARGET` as the deploy; it replaces the container and checks `/ready`). A failed deploy rolls back by itself.
3. Migrations: **expand-contract, forward-fix only.** Add columns and tables first, backfill, switch the code, and drop the old thing in a later release; no destructive change ships in the same release as the code that stops using it. Never edit or delete an applied `V<n>__*.sql`; there are no down migrations. Because every release only expands, the previous build runs against the migrated database. If a migration is wrong, add `V<n+1>__*.sql` that repairs it and ship that. `MigrationTest` (`./gradlew :engine:app:postgresTest`) applies every migration to an empty PostgreSQL and the latest one to a database at the previous version that holds data.
4. Config rolls back with the bundle: import the `export.json` saved before the change (preview first).
5. Only for a throwaway local database: `make down` deletes all data, and the next `make dev` starts empty.

## Backup and restore

Postgres is the only state. `pg_dump` and `psql` run inside the compose container, so only Docker is needed. Targets: RPO 24 h, RTO 1 h (fleet NFR.md; this app's differences are `nfr` in dev.json).

1. Back up: `make backup` writes `backups/workflow-<UTC stamp>.sql` (gitignored; a plain-SQL dump with `--clean --if-exists`). Schedule it daily wherever the engine runs, and copy the file off the host.
2. Restore: stop the engine (`make stop`), then `make restore FILE=backups/workflow-<stamp>.sql`. The dump drops and recreates the tables, so it replaces the current data. Start the engine and check `/ready`.
3. Drill, to prove a backup restores: with runs in the database (`make dev`, then `make seed`), run `make restore-drill`. It counts rows per table, backs up, drops the schema, restores, counts again and fails unless the counts match; it prints how long the wipe and restore took.
4. Last drill (2026-11-10, local compose Postgres 17): seeded with `make seed` (6 runs, 3 open tasks, 3 waits, 20 events); row counts matched on every table; wipe and restore took under 1 s (0 s at the script's 1 s resolution). A production-sized database will take longer: re-measure it with `make restore-drill` on a copy.

## Incidents

1. Is it up? `curl localhost:47831/health` (liveness) and `/ready` (503 names the failing check, usually the database). A failing `/ready` with a healthy `/health` means check Postgres first (`docker compose ps`, port 55434).
2. Logs: the engine writes ECS JSON to stdout (a terminal for `make dev`, the container logs otherwise). With `OTEL_EXPORTER_OTLP_ENDPOINT` set they also go to the collector. Raise detail with `LOG_LEVEL=DEBUG` and restart.
3. Correlate: every request has a trace id. The response carries a `traceparent` header (the 32 hex characters in the middle are the trace id); search the logs for that `trace.id`. Error responses are problem+json, and the studio shows the trace id in its error state.
4. A workflow that is stuck: an instance in **incident** failed a step; fix the cause, then `POST /api/v1/instances/{id}/retry`. To move one back, `POST /api/v1/instances/{id}/restart` with `{"step": "<user task>"}` (needs `workflow-support`, or `e.admin`). Waits with a timeout fire on their own every `TIMEOUT_POLL_INTERVAL`.
5. Restart: `make dev` (stops the old engine, starts Postgres, runs the engine). `make stop` only stops it. State lives in Postgres, so a restart loses nothing.
6. Known failure modes:
   - Port 47831 held by another program: `make stop` refuses to touch it and names the pid; use `PORT=<port> make dev` (the two samples that call the demo providers hard-code 47831).
   - 429 responses: the rate limit; wait, or raise `RATE_LIMIT_*_PER_MIN`.
   - 413 / 415: body over `MAX_BODY_BYTES` (`MAX_IMPORT_BYTES` for imports), or not JSON.
   - 400 on a valid-looking body: unknown fields are rejected; the `errors[]` paths say where.
   - A workflow `http { }` step refused: the host is not in `WORKFLOW_HTTP_ALLOWED_HOSTS`.
   - The studio shows CORS errors against the engine: add its origin to `CORS_ORIGINS`.
   - Tests need Docker (Testcontainers); `make fast` does not.
