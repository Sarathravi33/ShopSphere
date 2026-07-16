# 0001. Maven multi-module build over Gradle

## Context
`implementation_plan.md` left the build tool as "Gradle multi-module (or Maven
multi-module, your call)." Phase 0 needed a concrete choice before writing the first
`pom.xml`/`build.gradle`.

## Decision
Use **Maven**, with a single parent POM (`pom.xml` at the repo root, `packaging: pom`)
declaring `<modules>` for each service module as it's built, a shared
`<dependencyManagement>` importing the Spring Cloud BOM, and the
`spring-boot-maven-plugin` declared in the parent's `<build><plugins>` (not
`<pluginManagement>`) so every child inherits a working `repackage` execution without
repeating the plugin block.

## Consequences
- One version set (Spring Boot 3.2.5, Spring Cloud 2023.0.3) for the whole platform;
  a child module cannot silently drift to a different Boot/Cloud version.
- Every module's `pom.xml` stays minimal — just its own dependencies, everything else
  inherited.
- Real bug hit and fixed during Phase 0: the plugin was initially placed under
  `<pluginManagement>`, which only registers a *default* a child must still declare
  itself — the built jars had no `Main-Class` manifest as a result
  (`no main manifest attribute` on `java -jar`). Moving it to `<build><plugins>` in the
  parent fixed all three modules at once, since Maven inherits that block into every
  child's actual build (unlike `pluginManagement`, which doesn't attach anything).

## Alternatives rejected
- **Gradle multi-module**: equally valid and was the other option on the table; Maven
  was picked for its more explicit, less "magic" build lifecycle, which matters more
  here than build speed given this is a learning project, not a large monorepo under
  active CI pressure.
- **Single module, no multi-module build**: rejected outright — the entire point of this
  project is a real microservices platform with independently deployable services.
