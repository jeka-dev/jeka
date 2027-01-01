<img src="../../docs/images/plugins/owasp.png" alt="OWASP Dependency-Check + JeKa" width="360">

# OWASP Dependency-Check Plugin for JeKa

Finds the known vulnerabilities (CVE) of the dependencies of a project with
[OWASP Dependency-Check](https://owasp.org/www-project-dependency-check/), as its Maven and Gradle plugins do, writes
the reports, and can fail the build above a CVSS score.

- It analyzes the runtime dependencies of the project, and optionally the test dependencies.
- The vulnerability data comes from the [NVD](https://nvd.nist.gov/) (National Vulnerability Database). It is
  downloaded into a local database in the JeKa cache, shared by all the projects, and updated when older than 4 hours.
- dependency-check-core is downloaded at first use, and runs isolated from the build classpath.

## NVD API key

The first download of the NVD data takes 10 to 20 minutes with an
[NVD API key](https://nvd.nist.gov/developers/request-an-api-key), and hours without one: the NVD limits the rate of
the requests without a key. The later updates take seconds.

The key is free: request it with your email address, and activate it with the link you receive. Pass it with the
`NVD_API_KEY` environment variable (a secret in CI), or with `@owasp.nvdApiKey` in your user's `global.properties`.
Don't commit it in the `jeka.properties` of a project.

## Initialization

**Optional.** Its own methods work without it. Initialize the plugin to run it as part of the project build. Either:

- add `@owasp=on` to *jeka.properties*, to [initialize it](https://jeka-dev.github.io/jeka/concepts/kbean-lifecycle/#which-kbeans-are-initialized) on every run of `jeka`;
- or name it on the command line, to initialize it for that run only: `jeka project: build owasp:`.

| Command | Without initialization | With initialization |
|---|---|---|
| `jeka owasp: check` | Runs the analysis. | Same. |
| `jeka project: checkQuality` | Doesn't run the analysis. | Runs the analysis. |
| `jeka project: build` | Doesn't run the analysis. | Runs the analysis, after the tests and the packaging. |

## Configuration

In `jeka.properties`:

```properties
jeka.classpath=dev.jeka:owasp-plugin
@owasp=on

# Fails on a vulnerability with a CVSS score of 7 (high) or more
@owasp.failOnCvss=7
```

`@owasp=on` is optional: see [Initialization](#initialization).

Then:

```shell
jeka owasp: check
```

It lists the vulnerabilities found, writes the reports in `jeka-output/owasp`, and fails when one reaches
`failOnCvss`.

## Properties

| Property | Description | Default |
|---|---|---|
| `nvdApiKey` | NVD API key. | `NVD_API_KEY` environment variable |
| `failOnCvss` | Fails when a vulnerability has a CVSS score at least this high (0 to 10). An unscored vulnerability counts with its severity: 9 for `CRITICAL`, 7 for `HIGH`, 4 for `MEDIUM`. | `11` (never fails) |
| `formats` | Report formats, comma-separated: `HTML`, `XML`, `JSON`, `CSV`, `SARIF`, `JUNIT`, `JENKINS`, `GITLAB` or `ALL`. | `HTML` |
| `includeTestDependencies` | Also analyzes the test dependencies. | `false` |
| `autoUpdate` | Updates the vulnerability data before the analysis, when older than 4 hours. Set it to `false` offline. | `true` |
| `failOnError` | Fails when an error occurs, as the failed update of the vulnerability data: the results may then miss vulnerabilities. With `false`, errors are logged as warnings. | `true` |
| `suppressionFile` | [Suppression file](https://dependency-check.github.io/DependencyCheck/general/suppression.html), relative to the base directory: the vulnerabilities to ignore (false positives, accepted risks). | |
| `dataDirectory` | Directory of the vulnerability database. | `[JeKa cache]/owasp-dependency-check` |
| `ossIndexUser`, `ossIndexPassword` | Credentials of [Sonatype OSS Index](https://ossindex.sonatype.org/), which completes the NVD data. OSS Index is not queried without them. | |
| `settings.<key>` | Other [Dependency-Check settings](https://dependency-check.github.io/DependencyCheck/dependency-check-cli/arguments.html), as `@owasp.settings.analyzer.central.enabled=false`. | |
| `owaspVersion` | Version of `org.owasp:dependency-check-core`. | `13.1.0` |

The analyzers that need tools a Java build doesn't have (.NET assembly, npm, yarn and pnpm audits) are turned off; turn
one on with `settings.<key>=true`. Run `jeka owasp: --doc` to list the properties.

## Programmatic Usage

```java
@JkPostInit
private void postInit(ProjectKBean projectKBean) {
    JkProject project = projectKBean.project;
    JkOwasp owasp = JkOwasp.of(project.dependencyResolver)
            .setNvdApiKey(System.getenv("NVD_API_KEY"))
            .setFormats(List.of(JkOwasp.Format.HTML, JkOwasp.Format.SARIF));
    project.qualityCheck.add("owasp", () -> {
        List<JkOwasp.Vulnerability> vulnerabilities = owasp.analyze(
                project.pack.resolveRuntimeDependenciesAsFiles(), "my-app",
                project.getOutputDir().resolve("owasp"));
        if (!JkOwasp.atLeast(vulnerabilities, 7).isEmpty()) {
            throw new IllegalStateException("Vulnerable dependencies: " + vulnerabilities);
        }
    });
}
```

## Examples

[samples/basic](samples/basic): a project depending on a vulnerable library on purpose.
