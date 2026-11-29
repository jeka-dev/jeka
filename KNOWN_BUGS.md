# Known Bugs

Bugs found but not fixed yet. Listed on 2026-11-24, after PR #261; updated on 2026-11-28, after fixing the bugs found by the sample-maintainer run of that day, and with those found by the plugin-developer runs.

- Read this before diagnosing a failure or documenting a feature: the problem may already be known.
- Don't fix an entry as a side effect of another task. Report it instead.
- Remove an entry in the same commit that fixes it. Add new ones with their evidence.
- **Evidence**: *reproduced* = observed by running it; *from source* = read in code, not run; *xxx agent* = observed by that agent only.

## Build and packaging

- **Core Javadoc generation fails, silently.** `javadoc` exits with status 1 on `@see JkPathMatcher##addInterpolator(PathMatcher, Map)` ("missing reference label": `##` instead of `#`, and the method belongs to `JkResourceProcessor`). JeKa only warns "An error occurred when generating Javadoc ... Maybe there is no public class to document", even with `-v`: the tool's own error message is not shown. The publication goes on with a `-javadoc.jar` built from that failed run. Seen in every `maven: publishLocal` of core, whatever the dependency engine. Location: `core/src/main/java/dev/jeka/core/api/file/JkResourceProcessor.java:100`; the hidden message in `core/.../api/java/JkJavadocProcessor.java`. Workaround: none needed to build; run `javadoc` by hand to see the error. Evidence: reproduced (2026-11-29).

## Publication and Maven

## Versioning (Git)

## Engine and command line

- **Ivy resolves a dependency that Maven does not.** Resolving `io.dropwizard:dropwizard-core:4.0.10` on Maven Central with the default (Ivy) engine includes `com.google.code.findbugs:jsr305:3.0.2`, absent from `mvn dependency:tree` (Maven 3.9.9) and from the native engine (`-Djeka.dep.engine=native`). Cause not analyzed (likely an exclusion or an optional dependency that Ivy does not honor on some path). Location: `core/.../depmanagement/embedded/ivy/`. Workaround: exclude it, or use the native engine. Evidence: reproduced (2026-11-29).

## KBeans

- **The Docker KBean downloads its agents from Maven Central, ignoring `jeka.repos.download`.** `DockerKBean#jvmDockerBuild` builds a `JkDockerJvmBuild` whose download repos default to `JkRepo.ofMavenCentral()`, and `adaptTo(buildable)` does not replace them with the buildable's resolver repos. On a network reaching only a company repository, agent jars can't be fetched. Location: `core/.../tooling/docker/JkDockerJvmBuild.java` (field `repos`), `core/.../builtins/tooling/docker/DockerKBean.java`. Workaround: call `setDownloadMavenRepos(...)` in a `jvmImageCustomizer`. Evidence: from source (2026-11-29).

## Tests and CI


## Not bugs, but to plan
- Material for MkDocs reaches end of life on 2027-05-05.
- Known limitation: core tests fail with `test.fork=false` (`IllegalAccessError` on package-private classes). In-process, `JkTestProcessor.launch` loads tests in a child of the JeKa classloader, so core main classes come from the running JeKa: two runtime packages. Only projects on the JeKa classpath, as core, are affected; `test.fork=true` (the default) avoids it. A fix would need child-first loading, which loads JeKa twice.
