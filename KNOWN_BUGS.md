# Known Bugs

Bugs found but not fixed yet. Listed on 2026-11-24, after PR #261; updated on 2026-11-28, after fixing the bugs found by the sample-maintainer run of that day, and with those found by the plugin-developer runs.

- Read this before diagnosing a failure or documenting a feature: the problem may already be known.
- Don't fix an entry as a side effect of another task. Report it instead.
- Remove an entry in the same commit that fixes it. Add new ones with their evidence.
- **Evidence**: *reproduced* = observed by running it; *from source* = read in code, not run; *xxx agent* = observed by that agent only.

## Build and packaging

## Publication and Maven

## Versioning (Git)

## Engine and command line

### Plugin compatibility with the running JeKa is never checked
- **Symptom:** JeKa never warns that a plugin needs a newer JeKa (`Jeka-Lowest-Compatible-Version`) or is broken by the running one (`breaking_versions.txt` at `Jeka-Breaking-Change-Url`). A plugin jar declaring lowest 0.11.59, run on JeKa 0.11.58, prints nothing.
- **Cause:** `JkJekaVersionRanges.checkCompatibility` has no caller since commit 2fdf3d274 (2021-11-13, "Refactor to JkBean #159"), which removed the call made when loading plugin KBeans.
- **Where:** `core/src/main/java/dev/jeka/core/tool/JkJekaVersionRanges.java:76`.
- **Workaround:** none; plugin READMEs must state the JeKa versions they need.
- **Evidence:** reproduced on 0.11.58 by the plugin-developer agent (2026-11-28); no caller on master 2ec229b30, from source.

## KBeans

### `jeka -p` runs the jar of a previous version after `wrapPackage`
- **Symptom:** after a version change, `jeka maven: wrapPackage` (or `gradle: wrapPackage`) then `jeka -p` silently runs the jar of the previous version: `jeka-output` holds `zapp-1.0.jar` and `zapp-1.1.jar`, and `zapp-1.0.jar` is run.
- **Cause:** `wrapPackage` copies the files of `target/` or `build/libs/` to `jeka-output/` without emptying it first, and the `jeka` scripts run the first jar they find there (glob order). `jeka -p` alone doesn't rebuild when a jar is present, and `jeka -c -p` deletes `jeka-output` first, so only a `wrapPackage` run by hand leaves the stale jar.
- **Where:** `MavenKBean.wrapPackage` (`core/src/main/java/dev/jeka/core/tool/builtins/tooling/maven/MavenKBean.java:116`), `GradleKBean.wrapPackage` (`plugins/plugins.gradle/src/dev/jeka/plugins/gradle/GradleKBean.java:52`), `execute_and_exit_java_if_present` in `core/src/main/shell/jeka`, `FindProg` in `jeka.ps1`.
- **Workaround:** `jeka -c -p`, or delete `jeka-output` before `wrapPackage`.
- **Evidence:** reproduced on master 72e7819f5 (2026-11-28) with a Maven project, version 1.0 then 1.1. The jars left by `maven-shade-plugin` (`original-*.jar`) and the Spring Boot Gradle plugin (`*-plain.jar`), once run instead of the application, are now skipped.

## Tests and CI


## Not bugs, but to plan
- Material for MkDocs reaches end of life on 2027-05-05.
- Known limitation: core tests fail with `test.fork=false` (`IllegalAccessError` on package-private classes). In-process, `JkTestProcessor.launch` loads tests in a child of the JeKa classloader, so core main classes come from the running JeKa: two runtime packages. Only projects on the JeKa classpath, as core, are affected; `test.fork=true` (the default) avoids it. A fix would need child-first loading, which loads JeKa twice.
