# Known Bugs

Bugs found but not fixed yet. Listed on 2026-11-24, after PR #261; updated on 2026-11-28, after fixing the bugs found by the sample-maintainer run of that day, and with those found by the plugin-developer runs.

- Read this before diagnosing a failure or documenting a feature: the problem may already be known.
- Don't fix an entry as a side effect of another task. Report it instead.
- Remove an entry in the same commit that fixes it. Add new ones with their evidence.
- **Evidence**: *reproduced* = observed by running it; *from source* = read in code, not run; *xxx agent* = observed by that agent only.

## Build and packaging

- **`native: compile` with `includeAllResources=true` crashes on Oracle GraalVM 25.** native-image ends with
  `Fatal error: java.lang.ArrayIndexOutOfBoundsException: Index 1 out of bounds for length 1` at
  `com.oracle.svm.hosted.EmbeddedResourceExporter.getResourceReportEntryList` (via
  `com.oracle.svm.enterprise.hosted.buildreport`); `app: install runtime=NATIVE` then fails too. Cause: JeKa always
  passes `--emit build-report`, and Oracle GraalVM's report generator crashes on the resources matched by
  `-H:IncludeResources=^(?!.*\.class$).*$`, a regex that also pulls in JDK resources (223 MB executable). Where:
  `JkNativeCompilation.getNativeImageParams` (`--emit build-report`, and the include-all regex). Also in 0.11.74.
  Workaround: `docker: buildNative` (community GraalVM image), or `JEKA_GRAALVM_HOME` on a community GraalVM. Fix: make
  `--emit build-report` opt-in (or skip it with `includeAllResources`), and exclude JDK resources from the regex.
  Evidence: *sample-maintainer agent* (reproduced on demo-zero-conf, demo-cowsay, micronaut-jeka-template with Oracle
  GraalVM 25.0.5.1, on 0.11.74 and the 0.11.75 candidate; native-image by hand succeeds without `--emit build-report`).
- **`bootstrap.sh` run with a JDK newer than 21 builds plugin jars that a JeKa on JDK 21 can't load.** With JDK 25 on
  PATH, `bash bootstrap.sh project: pack --clean` gives class version 69 in `plugins/*/jeka-output`; the built `jeka`
  (JDK 21) then fails with `UnsupportedClassVersionError` (seen with `samples.protobuf`). Cause: `bootstrap.sh` runs
  `dev.jeka.core.tool.Main` on the system `java`, and the plugins set no `@project.javaVersion`, so they compile
  without `--release`; #370 only fixed core. Where: `bootstrap.sh` (last line), `plugins/jeka.properties`.
  Workaround: bootstrap with a JDK 21 first on PATH. Fix: set `@project.javaVersion=21` for the plugins.
  Evidence: *tech-version-upgrader agent* (reproduced; class versions checked in the jars).

## Publication and Maven

## Versioning (Git)

## Engine and command line

## KBeans

- **`sonarqube: run check` can't find the report of a project analysis.** It fails with
  `No sonarqube report file jeka-output/sonarqube-scanner/report-task.txt found` after a successful analysis. Cause:
  for a project, the scanner's working directory is `.jeka-work/.sonarscanner`, while `checkQualityGate` reads
  `jeka-output/sonarqube-scanner`. Where: `plugins/plugins.sonarqube/.../JkSonarqube.java` (working dir set for
  projects vs. report path read by the gate check). Workaround: copy `.jeka-work/.sonarscanner/report-task.txt` to
  `jeka-output/sonarqube-scanner/` before `check`. Evidence: *tech-version-upgrader agent* (reproduced with scanner
  5.0.1.3006 and 8.5.0.16571 on `samples.sonarqube` against a local SonarQube 26.12).

## Tests and CI


## Not bugs, but to plan
- Material for MkDocs reaches end of life on 2027-05-05.
- Known limitation: core tests fail with `test.fork=false` (`IllegalAccessError` on package-private classes). In-process, `JkTestProcessor.launch` loads tests in a child of the JeKa classloader, so core main classes come from the running JeKa: two runtime packages. Only projects on the JeKa classpath, as core, are affected; `test.fork=true` (the default) avoids it. A fix would need child-first loading, which loads JeKa twice.
