# Known Bugs

Bugs found but not fixed yet. Listed on 2026-11-24, after PR #261; updated on 2026-11-28, after fixing the bugs found by the sample-maintainer run of that day, and with those found by the plugin-developer runs.

- Read this before diagnosing a failure or documenting a feature: the problem may already be known.
- Don't fix an entry as a side effect of another task. Report it instead.
- Remove an entry in the same commit that fixes it. Add new ones with their evidence.
- **Evidence**: *reproduced* = observed by running it; *from source* = read in code, not run; *xxx agent* = observed by that agent only.

## Build and packaging

### Scaffolded plugins lose their JeKa compatibility range
- **Symptom:** a plugin created from the scaffold templates publishes a jar whose manifest has no `Jeka-Lowest-Compatible-Version` nor `Jeka-Breaking-Change-Url`. The released `openapi-plugin` 0.11.38-0 and `javafx-plugin` 0.11.59-0, written the same way, lack them too.
- **Cause:** the templates call `JkJekaVersionRanges.setCompatibilityRange(<getter>, ...)`, but `BaseKBean.getManifest()` and `JkProjectPackaging.getManifest()` build a new manifest on each call: the attributes are added to a copy that is thrown away.
- **Where:** `core/src/main/java/dev/jeka/core/tool/builtins/base/BuildPlugin.snippet:22`, `core/src/main/java/dev/jeka/core/api/project/scaffold/custom-class-plugin.snippet:18`.
- **Workaround:** `baseKBean.manifestCustomizers.append(JkJekaVersionRanges.manifestCustomizer(lowest, url))`, or `project.packaging.manifestCustomizer.append(...)`.
- **Evidence:** from source (templates); reproduced in the two external plugins by the plugin-developer agent on 2026-11-28 (released manifests lack the entries, fixed builds have them: openapi-plugin#2, javafx-plugin#2, open).

## Publication and Maven

## Versioning (Git)

## Engine and command line

### Plugin compatibility with the running JeKa is never checked
- **Symptom:** JeKa never warns that a plugin needs a newer JeKa (`Jeka-Lowest-Compatible-Version`) or is broken by the running one (`breaking_versions.txt` at `Jeka-Breaking-Change-Url`). A plugin jar declaring lowest 0.11.59, run on JeKa 0.11.58, prints nothing.
- **Cause:** `JkJekaVersionRanges.checkCompatibility` has no caller since commit 2fdf3d274 (2021-11-13, "Refactor to JkBean #159"), which removed the call made when loading plugin KBeans.
- **Where:** `core/src/main/java/dev/jeka/core/tool/JkJekaVersionRanges.java:76`.
- **Workaround:** none; plugin READMEs must state the JeKa versions they need.
- **Evidence:** reproduced on 0.11.58 by the plugin-developer agent (2026-11-28); no caller on master 2ec229b30, from source.

### `@JkCompileOption` array form is ignored
- **Symptom:** `@JkCompileOption({"--release", "17"})` in `jeka-src` has no effect, without warning: classes are compiled for the running JDK (class version 65 on Java 21). A fully qualified `@dev.jeka.core.tool.JkCompileOption("...")` is ignored too.
- **Cause:** `jeka-src` annotations are read from source with a regex that only matches `@JkCompileOption("...")` (or `value = "..."`), although `value()` is a `String[]` and the Javadoc shows the array form.
- **Where:** `core/src/main/java/dev/jeka/core/tool/SourceParser.java:35`; Javadoc at `core/src/main/java/dev/jeka/core/tool/JkCompileOption.java:27`.
- **Workaround:** one string holding all the options: `@JkCompileOption("--release 17")`.
- **Evidence:** reproduced on 0.11.71 by the plugin-developer agent (2026-11-28): class version 65 with the array form, 61 with the single string.

## KBeans

### `jeka -p` may run the wrong jar after `wrapPackage`
- **Symptom:** possibly runs `app-plain.jar` instead of the Spring Boot `app.jar`, or a jar of a previous version. Not reproduced.
- **Cause:** `maven: wrapPackage` and `gradle: wrapBuild` copy every file of `target/` or `build/libs/` to `jeka-output/`, which isn't emptied first, and `AppBuilder` runs the first `.jar` it finds there. A Spring Boot Gradle build writes both `app.jar` and `app-plain.jar`.
- **Where:** `core/src/main/java/dev/jeka/core/tool/builtins/app/AppBuilder.java` (`findFirst(buildDir, ".jar")`), `MavenKBean.wrapPackage`, `plugins/plugins.gradle/src/dev/jeka/plugins/gradle/GradleKBean.java`.
- **Workaround:** `jeka-output` cleaned before the build, and a Gradle build producing one jar (e.g. `jar { enabled = false }` for Spring Boot).
- **Evidence:** from source, plugin-developer agent (2026-11-28).

## Tests and CI

### `JkTestProcessorNoMatchTest.noTestMatchesIncludePattern_warn` fails when run alone
- **Symptom:** `jeka project: test test.includePatterns='.*JkTestProcessorNoMatchTest'` in `core/` fails with `expected: <true> but was: <false>`: the captured log lacks "No test matches the include patterns". The full core test run, as in CI, passes it.
- **Cause:** not investigated. The test redirects `JkLog` and runs an in-process `JkTestProcessor`; the outer include pattern or the log state of the forked test JVM may differ when run alone.
- **Where:** `core/src/test/java/dev/jeka/core/api/testing/JkTestProcessorNoMatchTest.java`.
- **Workaround:** run it with the whole test suite.
- **Evidence:** reproduced on master 4ea37d789 (2026-11-28), alone and with the `JkTestProcessor*` tests.


## Not bugs, but to plan
- Material for MkDocs reaches end of life on 2027-05-05.
- Known limitation: core tests fail with `test.fork=false` (`IllegalAccessError` on package-private classes). In-process, `JkTestProcessor.launch` loads tests in a child of the JeKa classloader, so core main classes come from the running JeKa: two runtime packages. Only projects on the JeKa classpath, as core, are affected; `test.fork=true` (the default) avoids it. A fix would need child-first loading, which loads JeKa twice.
