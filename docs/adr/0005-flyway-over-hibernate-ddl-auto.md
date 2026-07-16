# 0005. Flyway migrations, not Hibernate `ddl-auto`

## Context
catalog-service is the first service that needs to create real database tables
(`products`, plus the throwaway `demo_orders`/`demo_order_items` harness for the N+1
exercise). Hibernate can auto-generate schema (`ddl-auto: update`/`create`), or the
schema can be owned by explicit, versioned migration scripts (Flyway/Liquibase).

## Decision
Use Flyway. `src/main/resources/db/migration/V1__init_catalog_schema.sql` owns the
schema; `spring.jpa.hibernate.ddl-auto` is set to `validate` — Hibernate checks that
the entity mappings agree with what Flyway already created, but never generates or
alters DDL itself.

## Consequences
- Schema changes are explicit, reviewable, versioned files — not an inferred side
  effect of whatever the entity classes happen to look like today. This matters even
  in a single-developer project: entity refactors (renaming a field, changing a type)
  no longer silently alter the schema underneath running data.
- `ddl-auto: validate` turns an entity/schema mismatch into a clear startup failure
  instead of Hibernate quietly "fixing" it — the correct behavior for anything meant to
  resemble production.
- Slightly more upfront ceremony than `ddl-auto: update` for a project this size — a
  real trade-off, accepted because "production readiness" is an explicit goal of this
  project, not just "get an entity to persist."

## Alternatives rejected
- **`ddl-auto: update`**: fastest to start with, but explicitly discouraged for
  anything beyond a throwaway prototype — Hibernate's inferred DDL doesn't always match
  what you'd hand-write (index choices, constraint names, column types), and it gives
  up any real change history.
- **Liquibase**: equally valid; Flyway was chosen for its plain-SQL migration format,
  which reads closer to the DDL a DBA would actually write and review, rather than
  Liquibase's XML/YAML/JSON changelog abstraction.
