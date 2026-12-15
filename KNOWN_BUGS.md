# Known Bugs

Bugs found but not fixed yet. Last updated on 2026-12-15; `git log -- KNOWN_BUGS.md` gives the history.

- Read this before diagnosing a failure or documenting a feature: the problem may already be known.
- Don't fix an entry as a side effect of another task. Report it instead.
- Remove an entry in the same commit that fixes it. Add new ones with their evidence.
- **Evidence**: *reproduced* = observed by running it; *from source* = read in code, not run; *xxx agent* = observed by that agent only.

## KBeans

- **A Spring Boot native executable using springdoc 3.x stops at startup on macOS** (`NoClassDefFoundError: Could
  not initialize class org.slf4j.MarkerFactory`). Upstream bug of the GraalVM reachability metadata repository
  (`1.1.18`, `1.1.20`): the `3.0.3` folder of `org.springdoc:springdoc-openapi-starter-webmvc-ui`, applied to
  springdoc 3.x as `latest`, registers logback's `BasicConfigurator` only under a `typeReached` condition, so its
  reflective instantiation at startup fails. `native: compile` applies the same folders as the GraalVM Maven and
  Gradle plugins (#495), which fail the same way. Where: the repository folder, not JeKa. Workaround:
  `@native.metadataRepoExcludedModules=org.springdoc:springdoc-openapi-starter-webmvc-ui`. Evidence: *reproduced*
  with Maven and Gradle in the build benchmark (#495), and with JeKa (`native: compile` of a scaffolded Spring Boot
  4.2.0 app with springdoc 3.2.1, macOS arm64, repository 1.1.18).

- **`setup: addShorthand` adds a second `jeka.cmd.<name>` line instead of replacing the existing one** when you answer
  `y` to `Do you want to update ? [y/N]`, and prints `Property jeka.cmd.<name>=... updated.` The last line wins, so
  the shorthand works, but stale duplicates pile up in `global.properties`. Where: `PropFile.insertProp` (setup
  package): on update it still calls `insertBeforeFirst`, which inserts a line and removes none. Workaround: remove
  the old lines by hand. Evidence: *reproduced* by the naive agent (3 `jeka.cmd.build=` lines after 2 updates), cause
  *from source*.
- **`jeka base: test` in a folder without `jeka-src` fails** with `java.nio.file.NoSuchFileException: <dir>/jeka-src`,
  with 0.11.81 and master-SNAPSHOT. Where: not investigated (the `base` KBean test step). Workaround: create
  `jeka-src`, or don't run `base: test` there. Evidence: *naive agent* (doc-cycle of 2026-12-15, through a
  `jeka.cmd.build=base: test` shorthand).

## Engine and launcher

- **An undefined `${X}` in the credentials of a repository of `jeka.repos.download` makes every `jeka` command that
  runs a KBean fail, admin KBeans included**
  (`Property 'jeka.repos.company-nexus.username' references '${NEXUS_MYCOMPANY_USERNAME}' which is not defined.`),
  even when nothing is downloaded. Undefined references of repositories not listed in `jeka.repos.download` don't
  fail these commands. `setup: importMavenSettings` writes such references for every credential, so JeKa is unusable
  until the printed variables of the download repositories are defined. Admin KBeans (`setup:`, `app:`) don't read
  `jeka.local.properties`, so defining them there doesn't help those commands. Where: interpolation of the
  properties at startup; `MavenSettingsImport`. Workaround: define the variables in the environment before the next
  command, or remove the lines. Evidence: *naive agent* (doc-cycle of 2026-12-15, `setup: --doc` after the import).
- **`jeka --inspect` fails on a `${X}` reference whose value comes from the environment**
  (`Property 'my.plain' references '${MY_PLAIN}' which is not defined.`), while normal runs resolve it.
  `JkProperties.toColumnText` checks each key with `systemLess.get(key)`, which interpolates on the chain without the
  system properties and the environment. Where: `JkProperties.toColumnText` / `systemLess`. Workaround: define the
  value in `jeka.local.properties` or a property file. Evidence: *reproduced* by the naive agent
  (`MY_PLAIN=x jeka --inspect` with `my.plain=${MY_PLAIN}` in `global.properties`), cause *from source*.
- **The launchers don't resolve a repository name in `jeka.repos.download`** when they download JeKa: they use the
  first entry as a URL (`curl: (6) Could not resolve host: company-nexus`), ignoring `jeka.repos.<name>` and its
  credentials. `setup: importMavenSettings` always writes names. Where: `core/src/main/shell/jeka`
  (`distrib_repo=$(get_prop_value_from_base_dir ... "jeka.repos.download")`), likely `jeka.ps1` too. Workaround: set
  `jeka.distrib.repo=<url>` (with `jeka.repos.download.username` / `.password` or headers as needed). The launchers
  read these credentials as written: a `${X}` reference is not expanded (`compute_FILE_PROP_VALUE` returns the raw
  text), so they must be literal values or come from environment variables named after the properties. Evidence:
  *reproduced* by the naive agent (`jeka.repos.mc=https://repo1.maven.org/maven2`, `jeka.repos.download=mc`), bash
  *from source*; the `${X}` part *from source* (doc-writer agent).

- **`jeka.distrib.repo` in `global.properties` seemed ignored when placed after `jeka.repos.download`**: with
  `jeka.repos.download=<name>` and `jeka.distrib.repo=<url>` appended at the end of `global.properties`, `./jeka`
  still failed with `curl: (6) Could not resolve host: <name>`; the line at the top of the file, or in the project's
  `jeka.properties`, worked. Not confirmed: the failing and working runs downloaded different JeKa versions (0.11.80
  and 0.11.79). Where: `core/src/main/shell/jeka`, download of the distribution. Workaround: set
  `jeka.distrib.repo` in the project's `jeka.properties`. Evidence: *naive agent* (doc-cycle of 2026-12-15).

## Not bugs, but to plan

- To plan: with a single test JVM, the XML report is per test engine (`TEST-junit-jupiter.xml`), not per test class
  as with several JVMs (`TEST-<class name>.xml`): the layout of `jeka-output/test-report` depends on the fork mode. With
  forks, `JunitPlatformDoer` runs each class apart and renames its report (`moveUnitReport`); in a single JVM, JUnit's
  `LegacyXmlReportGeneratingListener` writes one file per engine. Splitting it per class there too would give one
  layout, as Maven Surefire does. `docs/how-to/tests.md` describes both layouts: update it with the change.
- Known limitation: the Jupiter 5.9.3 jars of `core/libs/test` stay old on purpose. They must match the JUnit Platform
  1.9.3 of `core/libs/compile-only`, which JeKa's test launcher is compiled against (see `JunitCompatibilityTest`):
  IntelliJ puts it on the test classpath of core, and newer Jupiter engines fail on it (5.14.5: `NoSuchMethodError` on
  `getOutputDirectoryCreator`, 6.1.3: `NoClassDefFoundError` on `DiscoveryIssueReporter`). JeKa itself would run
  core tests with a newer Jupiter, as it adds the matching Platform. Upgrade both together, or not at all.
- Known limitation: core tests fail with `test.fork=false` (`IllegalAccessError` on package-private classes). In-process, `JkTestProcessor.launch` loads tests in a child of the JeKa classloader, so core main classes come from the running JeKa: two runtime packages. Only projects on the JeKa classpath, as core, are affected; `test.fork=true` (the default) avoids it. A fix would need child-first loading, which loads JeKa twice.
- Known limitation: **the packages of core have cyclic dependencies.** 38 packages depend on each other, directly or not. Four causes:
  `api.utils` uses `api.file`, `api.http`, `api.java` and `api.system` (e.g. `JkUtilsZip` uses `JkProcess` and `JkLog`);
  some `api` packages use a higher one (e.g. `JkAnsiConsole` uses `api.depmanagement`); `api` uses `tool` (`JkException`,
  `JkDoc`, `JkConstants`); `tool` uses the KBeans of `tool.builtins` (`JkBeanDescription`, `JkRunbase`).
  `PackageCyclicDependencyTest` prevents new cycles, and ignores the dependencies closing these ones. Cycles involving
  `api.depmanagement.engine` are accepted, not part of this bug. The test can't see the uses of `JkConstants`: the
  compiler inlines its constants. Where: the 33 entries of `KNOWN_CYCLIC_DEPENDENCIES`, in
  `core/src/test/java/dev/jeka/core/PackageCyclicDependencyTest.java`; remove those fixed. Workaround: none needed, no
  effect for users. Evidence: *reproduced* (`jdeps` and ArchUnit on d2bbfa210).
