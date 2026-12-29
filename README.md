![Build Status](https://github.com/jeka-dev/jeka/actions/workflows/push-master.yml/badge.svg)
[![Maven Central](https://img.shields.io/maven-central/v/dev.jeka/jeka-core)](https://search.maven.org/search?q=g:%22dev.jeka%22%20AND%20a:%22jeka-core%22)
[![Twitter Follow](https://img.shields.io/twitter/follow/JekaBuildTool.svg?style=social)](https://twitter.com/JekaBuildTool)  


<img src="./docs/images/logo-plain-gradient.svg" width="100" align="right" hspace="15"  />

_____
**⭐ Support the Project ⭐**

If you find this project useful, please consider giving it a ⭐ on GitHub! Your support helps the project grow and reach more developers. 😊
_____

# JeKa

**The build tool that speaks Java.** Configure with properties. Customize with Java.

JeKa builds Java projects as Maven or Gradle do, runs Java code as scripts, and runs applications straight from their
Git repository. No XML, no DSL: standard needs go in a properties file, the rest is plain Java in your repo.

- **< 2 MB**: a single zero-dependency JAR, no daemon.
- **11.0 s**: first test run in a fresh sandbox (Maven 14.9 s, Mill 19.7 s, Gradle 27.7 s).
- **4.3 s**: warm JAR build with its tests, no daemon (Gradle 4.0 s with its daemon, 11.2 s without; Maven 5.4 s,
  Mill 7.1 s).

## 👀 What It Looks Like

The complete build of a Spring Boot microservice: 12 lines. The
[same build](https://github.com/jeka-dev/benchmark-jeka-maven-gradle/tree/master/minimal-builds) takes 22 with Gradle and
45 with Maven.

```properties
# jeka.properties
jeka.version=0.12.4
jeka.java.version=25
jeka.classpath=dev.jeka:springboot-plugin
@springboot=on
```

```ini
# jeka.project.deps
[version]
org.springframework.boot:spring-boot-dependencies:4.2.0@pom

[compile]
org.springframework.boot:spring-boot-starter-webmvc
org.springframework.boot:spring-boot-starter-graphql
org.springdoc:springdoc-openapi-starter-webmvc-ui:3.2.1

[test]
org.springframework.boot:spring-boot-starter-test
```

Build it, the equivalent of `mvn verify`:

```shell
jeka project: build
```

## ✨ Why JeKa

**Properties first, Java when you need it.** Start with zero configuration and tune standard needs in a properties
file. When no plugin does what you need, write it in plain Java in your repo's `jeka-src` folder, or let your coding
agent write it: no plugin project to set up, nothing to publish.

**Made for fresh machines.** JeKa fetches the exact JDK, GraalVM and Node.js versions a build needs, so a new CI
runner, a container or an AI agent's sandbox builds with nothing preinstalled. Agents learn it from `jeka --help`, which
documents the installed version.

**Ship from source, no binaries.** `jeka -r <repo> -p <args>` clones an application from Git and builds it on the
first run, with the JDK it needs, then reuses the build. `jeka app: install` turns it into a command on your `PATH`, as
a JVM app or a native executable, and `app: update` keeps it current: a package manager for source code.

**Batteries included, open ecosystem.** Compilation, dependencies, tests, uber JARs, Git versioning, native
executables and optimized Docker images out of the box. A lean component model, KBeans, makes plugins easy.

## 💻 Show Me the Code

Properties for the usual, plain Java for the rest. That's the whole model.

**Configure the build in `jeka.properties`.** Keys starting with `@` configure a KBean, JeKa's plugin unit:
`@jacoco.htmlReport=false` sets the `htmlReport` field of the `jacoco` KBean.

```properties
# JeKa and Java versions, installed on the fly if missing
jeka.version=0.12.4
jeka.java.version=25

# import plugins by their coordinates, and initialize their KBeans on every run
jeka.classpath=dev.jeka:springboot-plugin dev.jeka:jacoco-plugin
@springboot=on
@jacoco=on

# configure the different aspects of the build
@project.gitVersioning.enable=true
@jacoco.htmlReport=false
@docker.jvmBaseImage=amazoncorretto:25
```

**Declare dependencies in `jeka.project.deps`.** `[version]` pins versions: `*` covers a whole group and `@pom`
imports a BOM. An indented `!` line excludes a transitive dependency.

```ini
[version]
org.springframework.boot:spring-boot-dependencies:4.2.0@pom
org.projectlombok:*:1.18.44

[compile]
org.springframework.boot:spring-boot-starter-webmvc
com.google.guava:guava:33.5.0-jre
  !com.google.errorprone:error_prone_annotations

[compile-only]
org.projectlombok:lombok

[runtime]
org.postgresql:postgresql

[test]
org.springframework.boot:spring-boot-starter-test

[processor]
org.projectlombok:lombok
```

**Write tasks as plain Java methods in `jeka-src`.** Call any third-party library from your build code, and run the
method from the command line without compiling it first: `jeka task: deployFtp`.

```java
@JkDep("commons-net:commons-net:3.11.1")
class Task extends KBean {

    @JkPropValue("FTP_PWD")
    public String ftpPassword;

    @JkInject
    private ProjectKBean projectKBean;

    @JkDoc("Deploy Spring-Boot application on remote server")
    public void deployFtp() throws IOException {
        Path jar = projectKBean.project.artifactLocator.getMainArtifactPath();
        FTPClient ftp = new FTPClient();
        ftp.connect("my.ftp.server", 21);
        ftp.login("myUser", ftpPassword);
        try (InputStream input = Files.newInputStream(jar)) {
            ftp.storeFile("/usr/local/myapp/app.jar", input);
        }
        ftp.logout();
        ftp.disconnect();
    }
}
```

## ⚡ Fast from the First Command

No daemon to start, nothing to warm up. An [open benchmark](https://jeka-dev.github.io/benchmark-jeka-maven-gradle/)
builds the same Spring Boot 4.2 microservice with Maven, JeKa, Gradle and Mill, each with its defaults, except for the
Docker image: all of them build it with Jib, to compare the same thing.

|                                                           | Maven  | JeKa      | Gradle | Mill   |
|-----------------------------------------------------------|--------|-----------|--------|--------|
| Cold start: first test run in a fresh sandbox             | 14.9 s | **11.0 s** | 27.7 s | 19.7 s |
| JVM Docker image with Jib: GitHub Actions, no cache       | 21 s   | **16 s**  | 34 s   | 33 s   |
| JAR build, warm: workstation, caches and daemons warm     | 5.4 s  | 4.3 s     | **4.0 s** | 7.1 s |

No tool wins everywhere. Once warm, Gradle is fastest to compile, build the JAR and rerun tests after an edit, and Mill
answers fastest on the shortest commands: both keep a daemon in memory. JeKa runs without one, and leads whenever
nothing is warm yet: a new CI runner, a new sandbox.

**In the hands of an AI agent.** In a [second open benchmark](https://jeka-dev.github.io/benchmark-agent-dev-loop/),
Claude Code creates a Spring Boot application, then makes it evolve, in 8 steps, starting with empty caches. Median time of
a whole session, over 5 runs per tool and model:

|            | Maven | JeKa      | Gradle |
|------------|-------|-----------|--------|
| Opus 5.6   | 803 s | **639 s** | 715 s  |
| Sonnet 5.6 | 751 s | **608 s** | 789 s  |

Read it with its limits: few runs, whose ranges overlap, one small application, and three steps out of eight asking for
custom build logic, which suits JeKa. JeKa sessions also used the most tokens (2.25M with Opus, against 1.76M
with Maven and 1.61M with Gradle, mostly cache reads), for a similar cost.

## 🚀 Get Started

Install the `jeka` command (no JDK needed: JeKa downloads the one each project pins):

```shell
# macOS and Linux
curl -sL https://jeka.dev/install.sh | bash -s - install check

# Windows (PowerShell)
iex "& { $(iwr -useb https://jeka.dev/install.ps1) } install check"

# SDKMAN!
sdk install jeka
```

Then try running an application straight from its Git repository:

```shell
jeka -r https://github.com/jeka-dev/demo-cowsay#0.0.6 -p "Hello JeKa!"
```

In IntelliJ IDEA, the [JeKa plugin](https://plugins.jetbrains.com/plugin/24505-jeka) creates projects from templates
and runs KBean methods from the editor, without installing the CLI.

| You want to…                                           | Read                                                                                                                                                                                  |
|--------------------------------------------------------|---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| Try JeKa in 10 minutes                                 | [Installation](https://jeka-dev.github.io/jeka/installation/), then [Quick Start](https://jeka-dev.github.io/jeka/quick-start/)                                                         |
| Build a Java project, as with Maven or Gradle          | [Build a Java Project](https://jeka-dev.github.io/jeka/tutorials/build-projects/)                                                                                                     |
| Write Java scripts to automate tasks                   | [Write and Run Java Scripts](https://jeka-dev.github.io/jeka/tutorials/basics/)                                                                                                       |
| Build a Spring Boot application                        | [Build a Spring Boot Application](https://jeka-dev.github.io/jeka/tutorials/spring-boot/)                                                                                             |
| Move from Maven or Gradle                              | [Coming from Maven or Gradle](https://jeka-dev.github.io/jeka/comparison/), [Migrate a Maven Project](https://jeka-dev.github.io/jeka/how-to/migrate-from-maven/)                     |
| Run or install an application from its Git repository  | [Run Applications from Git](https://jeka-dev.github.io/jeka/tutorials/source-runnable-apps/)                                                                                          |
| Do a specific task (tests, Docker, publish, proxy…)    | [How-to Guides](https://jeka-dev.github.io/jeka/how-to/)                                                                                                                              |
| Understand how JeKa works                              | [Core Concepts](https://jeka-dev.github.io/jeka/concepts/)                                                                                                                            |
| Look up a command, option or property                  | [Reference](https://jeka-dev.github.io/jeka/reference/command-line/)                                                                                                                  |

Working projects: [Examples](https://jeka-dev.github.io/jeka/examples/). Videos:
[YouTube channel](https://www.youtube.com/@JeKaBuildTool).

## 💡 Common Commands

| Maven                 | Gradle                       | JeKa                                      |
|-----------------------|------------------------------|-------------------------------------------|
| `mvn test`            | `gradle test`                | `jeka project: test`                      |
| `mvn package -DskipTests` | `gradle assemble`        | `jeka project: pack`                      |
| `mvn verify`          | `gradle build`               | `jeka project: build`                     |
| `mvn install`         | `gradle publishToMavenLocal` | `jeka project: pack maven: publishLocalM2` |
| `mvn deploy`          | `gradle publish`             | `jeka project: pack maven: publish`       |
| `mvn dependency:tree` | `gradle dependencies`        | `jeka project: depTree`                   |
| `mvn clean`           | `gradle clean`               | `jeka --clean`                            |

Beyond Maven and Gradle: `jeka native: compile` builds a native executable, `jeka docker: build` and
`jeka docker: buildNative` build JVM and native Docker images. `jeka --help` shows the options, `jeka --doc` the
KBeans available in the current directory.

## 🔌 Plugins

Plugins are JARs on Maven Central, imported with `jeka.classpath`.

These are part of this repository and released with JeKa, so their version is managed for you:
- [Spring Boot Plugin](plugins/plugins.springboot)
- [SonarQube Plugin](plugins/plugins.sonarqube)
- [JaCoCo Plugin](plugins/plugins.jacoco)
- [Node.js Plugin](plugins/plugins.nodejs)
- [Kotlin Plugin](plugins/plugins.kotlin)
- [Protobuf Plugin](plugins/plugins.protobuf)
- [Nexus Plugin](plugins/plugins.nexus)
- [Central Portal Plugin](plugins/plugins.centralportal)
- [Gradle Plugin](plugins/plugins.gradle)
- [Jib Plugin](plugins/plugins.jib) (container images without a Docker daemon)
- [OSGi Plugin](plugins/plugins.osgi) (bundle headers computed with bnd)
- [OpenAPI Plugin](plugins/plugins.openapi) (code generated from OpenAPI definitions)
- [Spotless Plugin](plugins/plugins.spotless) (Java source formatting: google-java-format, palantir-java-format)
- [OWASP Dependency-Check Plugin](plugins/plugins.owasp) (known vulnerabilities of the dependencies)

These are maintained in their own repository:
- [JavaFX Plugin](https://github.com/jeka-dev/javafx-plugin)
- [SpotBugs Plugin](https://github.com/jeka-dev/spotbugs-plugin)
- [Checkstyle Plugin](https://github.com/jeka-dev/checkstyle-plugin)
- [PMD Plugin](https://github.com/jeka-dev/pmd-plugin)
- [PIT Plugin](https://github.com/jeka-dev/pitest-plugin) (mutation testing)
- [Android Plugin](https://github.com/jeka-dev/android-plugin) (experimental: builds Android Studio projects, not yet released)

`jeka --doc-plugins` lists them, with their KBean name, Maven coordinate and description. See
[Plugins](https://jeka-dev.github.io/jeka/reference/plugins/).

## 🏷️ Versioning

JeKa follows [Semantic Versioning 2.0](https://semver.org/spec/v2.0.0.html).

## 👥 Community

- **Contribute:** [Contribution Guide](https://github.com/jeka-dev/jeka/blob/master/CONTRIBUTING.md)
- **Issues:** [Report or track issues](https://github.com/jeka-dev/jeka/issues)
- **Discussions:** [Join discussions](https://github.com/orgs/jeka-dev/discussions)
- **Twitter:** [Follow us](https://twitter.com/JekaBuildTool)
- **Email Support:** <a href="mailto:support@jeka.dev">support@jeka.dev</a>

This project is supported by the OW2 Consortium.

<a class="btn btn-link btn-neutral" href="https://projects.ow2.org/view/jeka">
  <img src="docs/images/ow2.svg" alt="OW2 Logo" width="80" />
</a>

## 🗺️ Roadmap

- Enhance existing functionality based on user feedback.
- Develop a dedicated plugin for Kubernetes.
- Provide examples showcasing JeKa's use for provisioning cloud platforms via their SDKs.
