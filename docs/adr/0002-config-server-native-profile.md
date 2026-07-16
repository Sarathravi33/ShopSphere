# 0002. Config Server: native (file-backed) profile, not Git-backed

## Context
Spring Cloud Config Server needs a backend for where it reads configuration from. The
two realistic options for this project were the `native` profile (reads from a local
filesystem path) or a `git` backend (reads from a Git repository, local or remote).

## Decision
Use the `native` profile, pointed at `config-server/config-repo/` via
`spring.cloud.config.server.native.search-locations: file:./config-repo` — a plain
folder on disk, external to the built jar so it can be edited without a rebuild.

## Consequences
- Zero extra infrastructure (no Git server, no repo-clone step, no webhook) to get a
  working config server locally — appropriate for a single-developer learning project.
- Config changes take effect on the next `/actuator/refresh` or restart without a
  rebuild, since `config-repo/` isn't packaged into the jar.
- **Known gap, intentional:** this does not give version history, review/approval on
  config changes, or safe secret storage (no encryption at rest) — all things a real
  production Config Server needs. If ShopSphere ever needs a "how would this run in
  production" answer, the honest answer is: swap this for a `git` backend (private repo,
  PR review on config changes) with Spring Cloud Config's encryption support or a
  proper secrets manager (Vault) for anything sensitive — do not present the `native`
  approach as production-appropriate.

## Alternatives rejected
- **Git-backed (local repo)**: more realistic, but requires a local Git repo with its
  own commit history just to change a YAML value — meaningful overhead for a project
  whose config barely exists yet (Phase 0 has no per-service overrides at all). Revisit
  once there's enough real config churn across services to justify it.
- **Git-backed (remote repo)**: rejected for now — adds a network dependency (and an
  auth/token to manage) to something that should be able to start with zero external
  services beyond the local Postgres/Kafka/Redis this project already needs.
