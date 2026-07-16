# 0003. PostgreSQL on the native local install, not Docker

## Context
An earlier pass set up a Dockerized Postgres (`docker-compose.yml`, port `5433`,
`db/init/01-create-databases.sql`) specifically to avoid colliding with a native
Postgres install already present on the developer's machine (port `5432`). Before any
service was built against it, the developer instead ran the equivalent DDL/DML directly
against the native install (`scripts.md`) and asked for the project to use that instance.

## Decision
Point every service at the **native** Postgres install (`localhost:5432`), configured
entirely through `.env` (`POSTGRES_HOST`, `POSTGRES_PORT=5432`,
`POSTGRES_ADMIN_USER=shopsphere_admin`, `POSTGRES_ADMIN_PASSWORD`). The Postgres service
was removed from `docker-compose.yml` (now `services: {}` until Kafka/Redis are added)
to avoid running two competing instances.

## Consequences
- One less container to keep running locally; the database survives independently of
  Docker Desktop being up.
- `db/init/01-create-databases.sql` and the Dockerized-Postgres block this ADR replaces
  become dormant, not deleted — cheap to keep in case the project ever switches back
  (e.g. to more closely mirror how a real deployment would run Postgres), documented as
  such in `implementation_plan.md` and `scripts.md`.
- Setup is now a manual one-time script run (`scripts.md`) rather than "it just comes up
  with the stack" — an explicit trade-off: less automated, but zero risk of two Postgres
  instances silently drifting out of sync with each other.
- `README.md` and `implementation_plan.md` had to be kept in sync with this switch (both
  originally described the Dockerized version as current) — worth remembering whenever a
  "which instance is authoritative" decision changes again.

## Alternatives rejected
- **Keep the Dockerized Postgres as canonical, ignore the native instance**: rejected —
  the developer had already run real setup work against the native instance before this
  decision, and there's no reason to maintain two.
- **Run both, let each developer choose**: over-engineered for a single-developer local
  learning project; revisit only if this ever needs multiple contributors with different
  local setups.
