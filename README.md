![Build Status](https://github.com/jerkar/jeka/actions/workflows/push-master.yml/badge.svg)
[![Maven Central](https://img.shields.io/maven-central/v/dev.jeka/jeka-core)](https://search.maven.org/search?q=g:%22dev.jeka%22%20AND%20a:%22jeka-core%22)
[![Twitter Follow](https://img.shields.io/twitter/follow/JekaBuildTool.svg?style=social)](https://twitter.com/JekaBuildTool)  


<img src="./docs/images/logo-plain-gradient.svg" width="100" align="right" hspace="15"  />

_____
**⭐ Support the Project ⭐**

If you find this project useful, please consider giving it a ⭐ on GitHub! Your support helps the project grow and reach more developers. 😊
_____

# JeKa

**The Next-Gen Build Tool for Java & Co**


JeKa is a modern Java build tool designed for simplicity, combining ease of use with robust handling of complex scenarios.

It targets a generation of Java developers who prefer simple, Java-centric tools over complex XML-based 
or external DSL-based solutions for building their applications.

## 🛒 Use Cases
- **Replace Maven or Gradle:** Build Java projects with simple properties or Java code instead of XML or complex DSLs. No pre-installed JDK needed.
- **Complement Maven or Gradle:** Integrate full portability and Java scripting into your existing Maven or Gradle build, enabling scripts, JDK download, DevOps pipelines, or deployment logic in full Java code, runnable directly from source.
- **Source-Runnable Java apps:** Run applications from Git-hosted source code in JVM or native mode without packaging or deployment process. Register in a catalog for a source-based application management system.

## ✨ Features
- **Zero-Config Builds:** Build Java projects with zero setup — no configuration or JDK installation required. 
- **Java-Based Configuration:** Customize builds with simple properties or fine-tune with plain Java code — no XML, No DSL.
- **Fully Portable builds:** Automatically downloads required JDK versions and tools — no pre-installed JDK or Jeka needed.
- **Cloud-Native Ready:** Effortless native compilation and Docker image creation — no setup or configuration needed.
- **Run Java/Kotlin Scripts:** Execute simple scripts or full applications directly from source code — no compilation and dep management needed.
- **Instant App Deployment:** Push application code to Git, and it's ready to run — no pipeline required.
- **Simple Extensions:** Integrate third-party tools or handle complex scenarios with minimal effort.
- **Super Lightweight:** Comes as a zero-dependency JAR of less than 2MB.
- **Multi-Module Project Support:** Enables configuration of multi-module projects with minimal configuration required.
- **Supported Technologies:** Java, Kotlin, Git, Docker, GraalVM, Spring-Boot, Node.js, OpenAPI, Jacoco, SonarQube, Protobuf, Maven, and more.

## ⚖️ Comparison

|                           | Maven                         | Jeka                          | Gradle                          |
|---------------------------|-------------------------------|-------------------------------|---------------------------------|
| Declarative Configuration | 🟢 XML                        | 🟢 Properties                 | 🟠 DSL                          |
| Scriptability             | 🔴 None                       | 🟢 Plain Java or Kotlin       | 🟢 Kotlin or Groovy DSL         |
| Full Portability          | 🔴 Requires JDK installed     | 🟢 Zero installation required | 🔴 Requires JDK installed       |
| IDE Support               | 🟢 All Mainstream IDEs        | 🟢 IntelliJ  🟠 Eclipse       | 🟢 All Mainstream IDEs          |
| Runs project from sources | 🟠 Slow. Not from remote Git. | 🟢 Fast. Natively supported   | 🟠 Slow. Not natively supported |
| 3rd Party Tech Support    | 🟢 Almost all tech            | 🟠 Only popular tech          | 🟢 Almost all tech              |
| Distrib Size              | 🟢 8.8 MB                     | 🟢 2.2 MB                     | 🔴 129 MB                       |

**Benchmark:** See the [Spring Boot Build Benchmark report](https://jeka-dev.github.io/benchmark-jeka-maven-gradle/) for build times measured on a workstation, in CI and in an AI-agent sandbox.

## 🔌 External Plugins

External plugins must be explicitly imported and are provided as JAR files on Maven Central.  

The following plugins are included in JeKa's monorepo and are released together, so their version is automatically managed and does not need to be specified during import:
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

The following plugins are maintained in their own repository:
- [OpenAPI Plugin](https://github.com/jeka-dev/openapi-plugin)
- [JavaFX Plugin](https://github.com/jeka-dev/javafx-plugin)
- [FindBugs Plugin](https://github.com/jeka-dev/findbugs-plugin) (SpotBugs)
- [Checkstyle Plugin](https://github.com/jeka-dev/checkstyle-plugin)
- [PIT Plugin](https://github.com/jeka-dev/pitest-plugin) (mutation testing)

Execute `jeka --doc-plugins` to list them, with their KBean name, Maven coordinate and description.

## 📦 Installation
Visit the [installation page](https://jeka-dev.github.io/jeka/installation/).

## 💡 CommandLine Usage (Examples)

**Execute build methods**
- **Compile, test, and create JAR**: `jeka project: test pack` or `jeka project: build`
- **Compile to native executable**: `jeka native: compile`
- **Create a JVM-based Docker image**: `jeka docker: build`
- **Create a native-based Docker image**: `jeka docker: buildNative`

**Execute Java applications**
- **Run a Java application directly from its Git repository**: `jeka -r <git url> -p [program args...]`
- **Example:** `jeka -r https://github.com/jeka-dev/demo-cowsay#0.0.6 -p Hello JeKa`

**Help**
- Display help on console: `jeka --help`
- Display docs on KBeans: `jeka --doc`.

## ⚙️ Configure

**Configure builds using properties**
```properties
jeka.classpath=dev.jeka:jacoco-plugin  dev.jeka:sonarqube-plugin

@project=on
@project.moduleId=my-org:my-lib
@project.gitVersioning.enable=true
@project.pack.jarType=SHADE

@jacoco=on
@sonarqube=on
@sonarqube.gate=true
```
> The `@` symbol identifies a KBean, such as `@project` for the `project` KBean.  
> This configures KBeans for Git-based versioning, and sets up Sonar and Jacoco analysis for the project.

**Create specific tasks with Java code**

```java
import dev.jeka.core.tool.JkInject;
import dev.jeka.core.tool.builtins.project.ProjectKBean;

@JkDep("commons-net:commons-net:3.11.1")
class Build extends KBean {

    @JkDoc("Deploy Spring-Boot application on remote server")
    public void deployFtp() {
        Path jar = load(ProjectKBean.class).project.artifactLocator.getMainArtifactPath();
        this.sendThroughFtp(jar);
        this.sendRestartCommand();
    }
  ...
```
> Java sources in *jeka-src* can be executed directly from the command line, with third-party libraries automatically resolved.  
> To run this method, execute: `jeka build: deployFtp`.

Visit the [documentation](https://jeka-dev.github.io/jeka/), and explore the [examples](https://jeka-dev.github.io/jeka/examples/).

## 🏷️ Versioning

JeKa follows [Semantic Versioning 2.0](https://semver.org/spec/v2.0.0.html).

## 👥 Community

- **Contribute:** [Contribution Guide](https://github.com/jeka-dev/jeka/blob/master/CONTRIBUTING.md)
- **Issues:** [Report or track issues](https://github.com/jeka-dev/jeka/issues)
- **Discussions:** [Join discussions](https://github.com/orgs/jeka-dev/discussions)
- **Twitter:** [Follow us](https://github.com/jeka-dev/jeka)
- **Email Support:** <a href="mailto:support@jeka.dev">support@jeka.dev</a>

This project is supported by the OW2 Consortium.

<a class="btn btn-link btn-neutral" href="https://projects.ow2.org/view/jeka">
  <img src="docs/images/ow2.svg" alt="OW2 Logo" width="80" />
</a>


## 🗺️ Roadmap

- Improve documentation
- Enhance existing functionality based on user feedback.
- Develop a dedicated plugin for Kubernetes.
- Provide examples showcasing JeKa's use for provisioning cloud platforms via their SDKs.
 

