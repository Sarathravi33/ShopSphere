# 0008. Fixing a real gap: config-client dependency was missing since Phase 0

## Context
Phase 0 wired `spring.config.import: optional:configserver:http://localhost:8888` into
`discovery-server` and `api-gateway`, and Phase 1 added the same to `catalog-service`.
All three started successfully in Phase 0's verification pass, which was read as proof
the config-server integration worked.

It didn't. None of the three modules ever declared `spring-cloud-starter-config` (the
dependency that actually registers a resolver for the `configserver:` URI scheme). With
it absent, the `optional:` prefix meant Spring Boot silently skipped the import instead
of erroring — Phase 0's services "worked" purely because Eureka's own built-in default
for `eureka.client.serviceUrl.defaultZone` (`http://localhost:8761/eureka/`) happened to
be exactly the value config-server would have supplied anyway. Nothing in Phase 0
actually depended on a config-server-supplied value with no sensible built-in default,
so the gap had no visible symptom until catalog-service needed one: its Postgres
datasource URL. That failed loudly (`Failed to determine a suitable driver class`),
which is what surfaced this.

## Decision
Add `org.springframework.cloud:spring-cloud-starter-config` to every service that
declares `spring.config.import: optional:configserver:...` —
`discovery-server`, `api-gateway`, and `catalog-service` — and treat it as a required
dependency for every service module from here on, not an optional nice-to-have.

## Consequences
- Config actually round-trips from `config-server/config-repo/*.yml` to every service
  now, verified concretely: catalog-service starts, connects to Postgres, and runs
  Flyway using a datasource URL it never hardcoded — using a value that only exists in
  config-server's config-repo.
- **Lesson for every future phase**: "the service started successfully" is not evidence
  that config-server integration works — only a service that depends on a
  config-server-supplied value *with no working default* actually proves it. Phase 0's
  own verification pass should have included a value like this rather than relying on
  Eureka's default happening to line up.
- Every phase from here on (Phase 2 onward) must include
  `spring-cloud-starter-config` in that service's `pom.xml` from the start — not
  something to rediscover per-service.

## Alternatives rejected
- **Make `spring.config.import` non-optional** (drop the `optional:` prefix): would
  have made this failure loud in Phase 0 instead of Phase 1 — a genuinely better
  argument, but changing it now across already-working services isn't the point of
  this ADR. `optional:` still correctly protects against config-server being briefly
  unreachable in local dev; the actual bug was the missing dependency, not the
  `optional:` prefix itself.
