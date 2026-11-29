# Known Bugs

Bugs found but not fixed yet. Listed on 2026-11-24, after PR #261; updated on 2026-11-28, after fixing the bugs found by the sample-maintainer run of that day, and with those found by the plugin-developer runs.

- Read this before diagnosing a failure or documenting a feature: the problem may already be known.
- Don't fix an entry as a side effect of another task. Report it instead.
- Remove an entry in the same commit that fixes it. Add new ones with their evidence.
- **Evidence**: *reproduced* = observed by running it; *from source* = read in code, not run; *xxx agent* = observed by that agent only.

## Build and packaging

## Publication and Maven

- **Unique-snapshot metadata uses `<getExtension>` instead of `<extension>`.** `JkMavenMetadata` writes and reads each `snapshotVersion`'s extension under the element name `getExtension`, so the `maven-metadata.xml` of a unique snapshot (`publishConfig.setUniqueSnapshot(true)`) carries no `<extension>` for Maven clients. Maven 3.9.9 then finds the snapshot jar but not its POM ("The POM for ...:1.0-SNAPSHOT is missing, no dependency information available"): consumers get none of its dependencies. Renaming the element to `extension` in the published file fixes it. Both publishers write it, as they share this class. Location: `core/.../depmanagement/publication/JkMavenMetadata.java:337` (read) and `:351` (write), since 2025-03-03. Workaround: publishing snapshots with `setUniqueSnapshot(false)` probably avoids it (not checked). Evidence: reproduced with `mvn dependency:tree` on snapshots published by each engine (2026-11-29).

## Versioning (Git)

## Engine and command line

- **Ivy resolves a dependency that Maven does not.** Resolving `io.dropwizard:dropwizard-core:4.0.10` on Maven Central with the default (Ivy) engine includes `com.google.code.findbugs:jsr305:3.0.2`, absent from `mvn dependency:tree` (Maven 3.9.9) and from the native engine (`-Djeka.dep.engine=native`). Cause not analyzed (likely an exclusion or an optional dependency that Ivy does not honor on some path). Location: `core/.../depmanagement/embedded/ivy/`. Workaround: exclude it, or use the native engine. Evidence: reproduced (2026-11-29).

## KBeans

## Tests and CI


## Not bugs, but to plan
- Material for MkDocs reaches end of life on 2027-05-05.
- Known limitation: core tests fail with `test.fork=false` (`IllegalAccessError` on package-private classes). In-process, `JkTestProcessor.launch` loads tests in a child of the JeKa classloader, so core main classes come from the running JeKa: two runtime packages. Only projects on the JeKa classpath, as core, are affected; `test.fork=true` (the default) avoids it. A fix would need child-first loading, which loads JeKa twice.
