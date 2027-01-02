<img src="./docs/images/logo-plain-gradient.svg" width="100" align="right" hspace="15"  />

# JeKa

**The build tool that speaks Java.** Configure with properties. Customize with Java.

![Build Status](https://github.com/jeka-dev/jeka/actions/workflows/push-master.yml/badge.svg)
[![Maven Central](https://img.shields.io/maven-central/v/dev.jeka/jeka-core)](https://search.maven.org/search?q=g:%22dev.jeka%22%20AND%20a:%22jeka-core%22)
[![Twitter Follow](https://img.shields.io/twitter/follow/JekaBuildTool.svg?style=social)](https://twitter.com/JekaBuildTool)

**⚡ Fast and light: one JAR of about 2 MB, no daemon, no dependency.**

|                                   | JeKa (no daemon) | Gradle (with daemon) | Maven  |
|-----------------------------------|------------------|----------------------|--------|
| Fresh machine: first test run     | **11.0 s**       | 27.7 s               | 14.9 s |
| Warm machine: JAR build, macOS    | 4.3 s            | **4.0 s**            | 5.4 s  |
| Warm machine: JAR build, Windows  | **16.6 s**       | 19.3 s               | 20.1 s |

Far ahead of Gradle on a fresh machine, neck and neck once warm. See the [benchmark](#-performance).

**🤝 Made for humans, and for AI agents.**

- **Humans**: a properties file, plain Java when you need more, one command to build.
- **Agents**: `jeka --llms` prints a guide for the installed version, offline. Claude Code created five Android apps and
  made them evolve in 15 to 25 min each with JeKa, against 20 to 38 min with Gradle, at a lower cost
  ([benchmark](#in-the-hands-of-an-ai-agent)).

JeKa builds Java projects as Maven or Gradle do, runs Java code as scripts, and runs applications straight from their
Git repository. No XML, no DSL: standard needs go in a properties file, the rest is plain Java in your repo. Nothing to
preinstall: JeKa downloads the JDK each project pins.

## 🚀 Try It

Install the `jeka` command (no JDK needed: JeKa downloads the one each project pins):

```shell
# macOS and Linux
curl -sL https://jeka.dev/install.sh | bash -s - install check

# Windows (PowerShell)
iex "& { $(iwr -useb https://jeka.dev/install.ps1) } install check"

# SDKMAN!
sdk install jeka
```

Then run an application straight from its Git repository. JeKa clones it, builds it, and runs it:

```shell
jeka -r https://github.com/jeka-dev/demo-cowsay#0.0.6 -p "Hello JeKa!"
```

Next: the [Quick Start](https://jeka-dev.github.io/jeka/quick-start/), or the
[JeKa plugin for IntelliJ IDEA](https://plugins.jetbrains.com/plugin/24505-jeka), which creates projects from templates
without installing the CLI.

## 👀 What It Looks Like

The complete build of a Spring Boot microservice: 12 lines. The
[same build](https://github.com/jeka-dev/benchmark-jeka-maven-gradle/tree/master/minimal-builds) takes 22 with Gradle and
45 with Maven.

```properties
# jeka.properties
jeka.version=0.12.5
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

When properties are not enough, write a Java method in `jeka-src`, with any third-party library:

```java
@JkDep("commons-codec:commons-codec:1.17.1")
class Task extends KBean {

    @JkInject
    private ProjectKBean projectKBean;

    @JkDoc("Print the SHA-256 checksum of the application jar")
    public void checksum() throws IOException {
        Path jar = projectKBean.project.artifactLocator.getMainArtifactPath();
        System.out.println(DigestUtils.sha256Hex(Files.readAllBytes(jar)));
    }
}
```

Run it from the command line, without compiling it first:

```shell
jeka project: pack task: checksum
```

## ✨ Why JeKa

- **Properties first, Java when you need it.** No plugin does what you need? Write it in your repo, or let your coding
  agent write it: no plugin project to set up, nothing to publish.
- **Made for fresh machines.** JeKa fetches the exact JDK, GraalVM and Node.js versions a build needs: a CI runner, a
  container or an AI agent's sandbox builds with nothing preinstalled. Agents learn it from `jeka --help`, which
  documents the installed version.
- **Ship from source, no binaries.** `jeka -r` runs an application from Git, and `jeka app: install` turns it into a
  command on your `PATH`, as a JVM app or a native executable: a package manager for source code.
- **Batteries included.** Dependencies, tests, uber JARs, Git versioning, native executables and optimized Docker images
  out of the box.

## ⚡ Performance

No daemon to start, nothing to warm up. An [open benchmark](https://jeka-dev.github.io/benchmark-jeka-maven-gradle/)
builds the same Spring Boot 4.2 microservice with Maven, JeKa, Gradle and Mill, each with its defaults, except for the
Docker image: all of them build it with Jib, to compare the same thing.

|                                                           | Maven  | JeKa      | Gradle | Mill   |
|-----------------------------------------------------------|--------|-----------|--------|--------|
| Cold start: first test run in a fresh sandbox             | 14.9 s | **11.0 s** | 27.7 s | 19.7 s |
| JVM Docker image with Jib: GitHub Actions, no cache       | 21 s   | **16 s**  | 34 s   | 33 s   |
| JAR build, warm: macOS workstation, daemons running       | 5.4 s  | 4.3 s     | **4.0 s** | 7.1 s |
| JAR build, warm: Windows laptop, daemons running          | 20.1 s | **16.6 s** | 19.3 s | 30.2 s |

No tool wins everywhere. Once warm, Gradle is fastest to compile and to rerun tests after an edit, and Mill answers
fastest on most of the shortest commands: both keep a daemon in memory. JeKa runs without one, stays close to Gradle once
warm, and leads when nothing is warm yet: a new CI runner, a new sandbox. Without its daemon, Gradle takes 11.2 s for the
same JAR on macOS, and 31.7 s on Windows.

### In the hands of an AI agent

Claude Code creates an application, then makes it evolve, in one session. Medians with Opus 5.6.

**Android**, with the experimental [Android plugin](https://github.com/jeka-dev/android-plugin)
([open benchmark](https://github.com/jeka-dev/benchmark-agent-dev-loop/blob/master/android/README.md)):

| Application | Time, JeKa / Gradle | Cost, JeKa / Gradle | Tokens, JeKa / Gradle |
|-------------|---------------------|---------------------|-----------------------|
| Notes       | **21** / 27 min     | **$1.75** / $2.21   | **1.61 M** / 2.22 M   |
| Weather     | **15** / 20 min     | **$1.47** / $1.60   | 1.33 M / 1.34 M       |
| Expenses    | **20** / 38 min     | **$1.89** / $2.49   | **1.53 M** / 2.54 M   |
| Bookmarks   | 25 / 26 min         | **$2.14** / $2.45   | **1.76 M** / 2.18 M   |
| Flashcards  | **22** / 26 min     | **$1.79** / $2.09   | **1.40 M** / 1.91 M   |

On a large existing application, AntennaPod, JeKa takes less time (14.1 min against 17.1) but costs about 10 % more.

**Spring Boot** ([open benchmark](https://jeka-dev.github.io/benchmark-agent-dev-loop/)): 639 s with JeKa, 715 s with
Gradle and 803 s with Maven. JeKa uses the most tokens there, for a similar cost.

Read them with their limits: five to ten runs per tool, whose ranges overlap, and a JeKa improved with some of these
applications in view. In Expenses, only the Gradle agents wrote device tests, which takes time.

## 🔄 Coming from Maven or Gradle

| Maven                 | Gradle                       | JeKa                                      |
|-----------------------|------------------------------|-------------------------------------------|
| `mvn test`            | `gradle test`                | `jeka project: test`                      |
| `mvn package -DskipTests` | `gradle assemble`        | `jeka project: pack`                      |
| `mvn verify`          | `gradle build`               | `jeka project: build`                     |
| `mvn install`         | `gradle publishToMavenLocal` | `jeka project: pack maven: publishLocalM2` |
| `mvn deploy`          | `gradle publish`             | `jeka project: pack maven: publish`       |
| `mvn dependency:tree` | `gradle dependencies`        | `jeka project: depTree`                   |
| `mvn clean`           | `gradle clean`               | `jeka --clean`                            |

Beyond these, `jeka native: compile` builds a native executable and `jeka docker: build` a Docker image. `jeka --help`
shows the options, `jeka --doc` the KBeans, JeKa's plugin unit, available in the current directory.

See [Coming from Maven or Gradle](https://jeka-dev.github.io/jeka/comparison/) and
[Migrate a Maven Project](https://jeka-dev.github.io/jeka/how-to/migrate-from-maven/).

## 🔌 Plugins

Plugins are JARs on Maven Central, imported with `jeka.classpath`.

- **Frameworks and languages:** [Spring Boot](plugins/plugins.springboot), [Kotlin](plugins/plugins.kotlin),
  [JavaFX](https://github.com/jeka-dev/javafx-plugin), [Node.js](plugins/plugins.nodejs),
  [Protobuf](plugins/plugins.protobuf), [OpenAPI](plugins/plugins.openapi)
- **Quality and security:** [JaCoCo](plugins/plugins.jacoco), [SonarQube](plugins/plugins.sonarqube),
  [Checkstyle](https://github.com/jeka-dev/checkstyle-plugin), [PMD](https://github.com/jeka-dev/pmd-plugin),
  [SpotBugs](https://github.com/jeka-dev/spotbugs-plugin), [Spotless](plugins/plugins.spotless),
  [PIT](https://github.com/jeka-dev/pitest-plugin), [OWASP Dependency-Check](plugins/plugins.owasp)
- **Packaging and publishing:** [Jib](plugins/plugins.jib), [OSGi](plugins/plugins.osgi),
  [Nexus](plugins/plugins.nexus), [Central Portal](plugins/plugins.centralportal)
- **Interoperability:** [Gradle](plugins/plugins.gradle)

`jeka --doc-plugins` lists them, with their KBean name and Maven coordinate. See
[Plugins](https://jeka-dev.github.io/jeka/reference/plugins/).

## 📚 Documentation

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

## 👥 Community

If you find JeKa useful, a ⭐ on GitHub helps other developers discover it.

- **Contribute:** [Contribution Guide](https://github.com/jeka-dev/jeka/blob/master/CONTRIBUTING.md)
- **Issues:** [Report or track issues](https://github.com/jeka-dev/jeka/issues)
- **Discussions:** [Join discussions](https://github.com/orgs/jeka-dev/discussions)
- **Twitter:** [Follow us](https://twitter.com/JekaBuildTool)
- **Email Support:** <a href="mailto:support@jeka.dev">support@jeka.dev</a>

This project is supported by the OW2 Consortium.

<a class="btn btn-link btn-neutral" href="https://projects.ow2.org/view/jeka">
  <img src="docs/images/ow2.svg" alt="OW2 Logo" width="80" />
</a>

JeKa follows [Semantic Versioning 2.0](https://semver.org/spec/v2.0.0.html) and is released under the
[Apache License 2.0](LICENSE).
