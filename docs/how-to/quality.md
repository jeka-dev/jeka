---
description: "Add code coverage with JaCoCo and static analysis with SonarQube to the build of a project."
---

# Code Quality and Coverage

Quality tools come as [official plugins](../reference/plugins.md). `jeka project: build` runs the quality checkers
they register in its `checkQuality` step.

## Measure Coverage and Run a SonarQube Analysis

JeKa plugins like **JaCoCo** and **SonarQube** can be added via `jeka.properties`.

```properties title="jeka.properties"
# Inject plugins into the build classpath
jeka.classpath=dev.jeka:sonarqube-plugin dev.jeka:jacoco-plugin

# Activate JaCoCo for the project
@jacoco=on

# Activate SonarQube: registers its analysis as a quality checker of the project
@sonarqube=on
sonar.host.url=http://localhost:9000

# Optional: also check the quality gate, failing the build if it is not met
@sonarqube.gate=true
```

Then `jeka project: build` runs the tests with the JaCoCo agent, packs, and runs the SonarQube analysis in its `checkQuality` step.
Without `@sonarqube=on`, the plugin is on the classpath but not registered: `checkQuality` does nothing, and 
you run the analysis explicitly, e.g. `jeka project: test pack sonarqube: run`.

See the [SonarQube](https://github.com/jeka-dev/jeka/blob/master/plugins/plugins.sonarqube/README.md) and 
[JaCoCo](https://github.com/jeka-dev/jeka/blob/master/plugins/plugins.jacoco/README.md) plugin pages.
