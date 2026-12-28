<img src="../../docs/images/plugins/sonarqube.png" alt="Sonarqube + JeKa" width="360">

# SonarQube Plugin for JeKa
Runs Sonarqube analysis and checks quality gates.

The properties prefixed with 'sonar.', such as '-Dsonar.host.url=http://myserver/..', will be appended to the SonarQube configuration.

Resources:
  - Source Code: [Visit here](src/dev/jeka/plugins/sonarqube/SonarqubeKBean.java).
  - SonarQube: [Visit here](https://www.sonarsource.com/fr/products/sonarqube/).
  - Sonarqube properties: [Visit here](https://docs.sonarsource.com/sonarqube-server/10.6/analyzing-source-code/analysis-parameters/).

## Initialization

**Optional.** Its own methods work without it. Initialize the plugin to run it as part of the project build. Either:

- add `@sonarqube=on` to *jeka.properties*, to [initialize it](https://jeka-dev.github.io/jeka/concepts/kbean-lifecycle/#which-kbeans-are-initialized) on every run of `jeka`;
- or name it on the command line, to initialize it for that run only: `jeka project: build sonarqube:`.

| Command | Without initialization | With initialization |
|---|---|---|
| `jeka project: test pack sonarqube: run` | Runs the tests, then the analysis. | Same. |
| `jeka project: checkQuality` | Doesn't run the analysis. | Runs the analysis, and checks the quality gate if `@sonarqube.gate=true`. |
| `jeka project: build` | Doesn't run the analysis. | Same as `checkQuality`, after the tests and the packaging. |

Don't write `project: build sonarqube: run`: naming `sonarqube` initializes it, so the analysis runs twice, in `build` then in
`run`.

## Configuration

```properties
jeka.classpath=dev.jeka:sonarqube-plugin
@sonarqube=on

# Optional: also check the quality gate, and fail the build if it is not met
@sonarqube.gate=true

# Optional properties
@sonarqube.scannerVersion=8.5.0.16571
@sonarqube.logOutput=false
@sonarqube.pingServer=false

# Sonar properties passed to SonerScanner
sonar.host.url=http://my.sonar.server:9000
sonar.projectDescription=A demo project for showcasing JeKa.
```

`@sonarqube=on` is optional: see [Initialization](#initialization).

All properties in `jeka.properties` starting with `sonar.` are taken in account by the Sonar scanner.
It is also possible to pass system props as `jeka sonarqube: run -Dsonar.token=Xxxxxxxx`.
They take precedence over the values computed from the project, such as `sonar.projectKey` (the module id by default),
`sonar.projectName`, `sonar.projectVersion`, `sonar.sources` or `sonar.coverage.jacoco.xmlReportPaths`.

## Properties

| Property                        | Description                                                                                                                                                                                                                                                                      |
|---------------------------------|----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| provideProductionLibs [boolean] | If true, the list of production dependency files will be provided to sonarqube.                                                                                                                                                                                                  |
| provideTestLibs [boolean]       | If true, the list of test dependency files will be provided to sonarqube.                                                                                                                                                                                                        |
| scannerVersion [String]         | Version of the SonarQube client to run. It can be '+' for the latest one (at the price of a greater process time). The version will be resolved against 'org.sonarsource.scanner.cli:sonar-scanner-cli' coordinate. Use a blank string to use the client embedded in the plugin. |
| logOutput [boolean]             | If true, displays sonarqube output on console.                                                                                                                                                                                                                                   |
| pingServer [boolean]            | Ping the sonarqube server prior running analysis.                                                                                                                                                                                                                                |
| gate [boolean]                  | If true, the quality gate will be registered alongside analysis in project quality checkers.                                                                                                                                                                                     |

## Commands

| Command  | Description                                                                                                          |
|----------|----------------------------------------------------------------------------------------------------------------------|
| check    | Checks if the analysed project passes its quality gates. The 'run' method is expected to have already been executed. |
| run      | Runs a SonarQube analysis and sends the results to a Sonar server.                                                   |

## Token

The sonar token can be passed using properties `sonar.token` or via the `SONAR_TOKEN` environment variable.

## Programmatic Usage

We can run Sonar scanner programmatically as below:

```java
JkProject project = myProject();
JkSonarqube.ofVersion("8.5.0.16571")
        .setProperties(getRunbase().getProperties())  // Take Sonar properties from jeka.properties, environment variables and system properties
        .configureFor(project)
        .run();
```

### Advanced scenario

We might analysis projects containing both Java and Javascript code. 
This is possible using the programmatic configuration, as used in [this example](https://github.com/jeka-dev/demo-build-templates/blob/b0b3940068bc96a02c9f4e2e46766355466b1df4/jeka-src/dev/jeka/demo/templates/SpringBootTemplateBuild.java#L109).

## Examples

[`samples/basic`](samples/basic) is a complete project using this plugin, run by the build of JeKa (`SamplesTest`).
