# Known Bugs

Bugs found but not fixed yet. Listed on 2026-11-24, after PR #261; updated on 2026-11-28, after fixing the bugs found by the sample-maintainer run of that day.

- Read this before diagnosing a failure or documenting a feature: the problem may already be known.
- Don't fix an entry as a side effect of another task. Report it instead.
- Remove an entry in the same commit that fixes it. Add new ones with their evidence.
- **Evidence**: *reproduced* = observed by running it; *from source* = read in code, not run; *xxx agent* = observed by that agent only.

## Build and packaging

## Publication and Maven

## Versioning (Git)

## Engine and command line

## KBeans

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
