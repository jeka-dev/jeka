# Known Bugs

Bugs found but not fixed yet. Listed on 2026-11-24, after PR #261; updated on 2026-11-28, after fixing the bugs found by the sample-maintainer run of that day, and with those found by the plugin-developer runs.

- Read this before diagnosing a failure or documenting a feature: the problem may already be known.
- Don't fix an entry as a side effect of another task. Report it instead.
- Remove an entry in the same commit that fixes it. Add new ones with their evidence.
- **Evidence**: *reproduced* = observed by running it; *from source* = read in code, not run; *xxx agent* = observed by that agent only.

## Build and packaging

## Publication and Maven

- **The `base` KBean fails to create the Javadoc jar of code that uses the JeKa API (every external plugin).**
  `jeka base: pack maven: publishLocal`, from a clean `jeka-output`, fails with "Javadoc generation failed (exit code 1)"
  and "cannot find symbol" errors on JeKa types. `centralportal: publish` builds the same jar for non-SNAPSHOT versions,
  so tagging an external plugin built with JeKa ≥ 0.11.73 can't publish. Cause: `BaseKBean.createJavadocJar`
  (`BaseKBean.java:402`) passes `getAppLibs()`, which lacks the JeKa jar that `jeka-src` is compiled against; since
  0.11.73 the run uses `setFailOnError(true)` (before, it only warned and produced an empty Javadoc jar). Workaround:
  none without changing the build. Fix: add the JeKa jar (the `jeka-src` compile classpath) to the Javadoc classpath.
  Evidence: *plugin-developer agent* (reproduced on pitest-plugin and javafx-plugin with 0.11.74; javafx-plugin on
  0.11.71 only warns).


## Versioning (Git)

## Engine and command line

## KBeans

## Tests and CI


## Not bugs, but to plan
- Material for MkDocs reaches end of life on 2027-05-05.
- Known limitation: core tests fail with `test.fork=false` (`IllegalAccessError` on package-private classes). In-process, `JkTestProcessor.launch` loads tests in a child of the JeKa classloader, so core main classes come from the running JeKa: two runtime packages. Only projects on the JeKa classpath, as core, are affected; `test.fork=true` (the default) avoids it. A fix would need child-first loading, which loads JeKa twice.
