---
description: "Measure test coverage with JaCoCo, run a SonarQube analysis in the build, and fail the build when the quality gate is not met."
---

# Code Quality and Coverage

Quality tools come as [plugins](../reference/plugins.md). `jeka project: build` runs the quality checkers they
register, in its `checkQuality` step, after the tests and the JAR.

## Measure Test Coverage with JaCoCo

```properties title="jeka.properties"
jeka.classpath=dev.jeka:jacoco-plugin
@jacoco=on
```

Without a version, a `dev.jeka:` plugin takes the version of the JeKa running the build; write
`dev.jeka:jacoco-plugin:0.11.79` to pin it, e.g. when your `jeka` is not a released version.

`jeka project: test` and `jeka project: build` then run the tests with the JaCoCo agent. The reports go to
`jeka-output/jacoco`: `html/index.html` to read, `jacoco.xml` for SonarQube. See the
[JaCoCo plugin README](https://github.com/jeka-dev/jeka/blob/master/plugins/plugins.jacoco/README.md) for its settings,
such as `@jacoco.jacocoVersion`.

## Run a SonarQube Analysis in the Build

```properties title="jeka.properties"
jeka.classpath=dev.jeka:sonarqube-plugin dev.jeka:jacoco-plugin
@jacoco=on
@sonarqube=on
sonar.host.url=http://localhost:9000
```

`@sonarqube=on` registers the analysis as a quality checker: `jeka project: build` runs it in `checkQuality`, and sends
the JaCoCo coverage along. Properties starting with `sonar.` go to the scanner. Pass the token on the command line or
in the environment, not in `jeka.properties`:

```bash
jeka project: build -Dsonar.token=$SONAR_TOKEN
```

Without `@sonarqube=on`, the plugin is on the classpath but `checkQuality` doesn't run it: run the analysis yourself, as
`jeka project: test pack sonarqube: run`.

## Fail the Build when the Quality Gate Is Not Met

```properties title="jeka.properties"
@sonarqube.gate=true
```

`checkQuality` then waits for the quality gate of the analysis, and fails the build if it is not met. See the
[SonarQube plugin README](https://github.com/jeka-dev/jeka/blob/master/plugins/plugins.sonarqube/README.md).

## Other Checkers

Other plugins check the code: [Checkstyle](https://github.com/jeka-dev/checkstyle-plugin),
[PMD](https://github.com/jeka-dev/pmd-plugin), [SpotBugs](https://github.com/jeka-dev/spotbugs-plugin),
[PIT mutation testing](https://github.com/jeka-dev/pitest-plugin).
`jeka --doc-plugins` lists them all.
