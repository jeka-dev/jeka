---
description: "Create a Spring Boot web application with the Spring Boot plugin, build and test it, run it, and package it as a Docker image."
---

# Build a Spring Boot Application

In this tutorial, you create a Spring Boot web application, build and test it, run it, and package it as a Docker
image. It takes about 15 minutes. The Spring Boot support comes from the
[Spring Boot plugin](https://github.com/jeka-dev/jeka/blob/master/plugins/plugins.springboot/README.md), whose README is
the reference.

You need the `jeka` command (see [Installation](../installation.md)), and a Docker daemon for the last step, or the
Jib plugin, which needs none (see [Without a Docker Daemon](#without-a-docker-daemon)).
[Build a Java Project](build-projects.md) explains the `project` KBean used here.

## Create the Application

In an empty directory:

```bash
mkdir myweb && cd myweb
jeka -cp=dev.jeka:springboot-plugin project: scaffold springboot:
```

`-cp` adds the plugin to the classpath for this command, and `springboot:` initializes it, so that `project: scaffold`
generates a Spring Boot application. Without a version, the plugin takes the one of JeKa. If `jeka --version` prints
a `-SNAPSHOT` version (a build from source), the plugin can't be resolved, and JeKa fails with
`Artifact dev.jeka:springboot-plugin:...-SNAPSHOT ... not found`. Give the latest released version instead, listed on
[Maven Central](https://central.sonatype.com/artifact/dev.jeka/springboot-plugin/versions), e.g.
`-cp=dev.jeka:springboot-plugin:0.12.4`.

```text
.
├── src
│   ├── main
│   │   ├── java/app
│   │   │   ├── Application.java       <- Spring Boot application class
│   │   │   └── Controller.java        <- REST controller
│   │   └── resources
│   │       └── application.properties
│   └── test/java/app
│       └── ControllerIT.java          <- Test of the controller
├── jeka-src/Custom.java               <- Optional build code
├── jeka.project.deps                  <- Spring Boot dependencies
├── jeka.properties                    <- Build configuration
├── jeka, jeka.ps1                     <- Launcher scripts
├── AGENTS.md                          <- Build commands and conventions, for coding agents and humans
├── README.md                          <- Points to AGENTS.md
└── .gitignore
```

```properties title="jeka.properties"
jeka.version=0.12.4
jeka.java.version=25

jeka.classpath=dev.jeka:springboot-plugin
jeka.kbean.default=project

@custom=on
@springboot=on
```

`jeka.version` pins the JeKa version that builds the project: `jeka`, or `./jeka` which needs no install, downloads it
on first use. `jeka.classpath` keeps the plugin on the classpath for every command, and `@springboot=on` initializes it on every run:
it makes `project: pack` create a bootable JAR, and compiles the Java code with `-parameters`, as the Spring Boot plugins of
Maven and Gradle do. Spring reads parameter names by reflection: `@PathVariable long id` works without repeating the
name, and without setting `@project.compilation.compilerOptions` (needed before JeKa 0.12.1).

The dependencies import the Spring Boot BOM, which gives the versions of the starters (empty sections omitted):

```ini title="jeka.project.deps"
[version]
org.springframework.boot:spring-boot-dependencies:4.2.0@pom

[compile]
org.springframework.boot:spring-boot-starter-webmvc

[test]
org.springframework.boot:spring-boot-starter-webmvc-test
```

The controller answers `Hello World` on `/`:

```java title="src/main/java/app/Controller.java"
package app;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
class Controller {

    @GetMapping("/")
    public String helloWorld() {
        return "Hello World";
    }

}
```

## Build and Test

```bash
jeka project: build
```

Excerpt of the output:

```text
...
Task: execute-tests
      ALL TESTS PASSED: Test Found: 1, Run: 1, Fail: 0, Success: 1, Skipped: 0, Aborted: 0
Task: create-jar
      Bootable jar created at: jeka-output/myweb.jar
...
```

`ControllerIT` starts the application and calls `/`. To add a dependency, such as
`org.springframework.boot:spring-boot-starter-actuator`, add it under `[compile]` without version: the BOM gives it.
Some starters need configuration: `spring-boot-starter-data-jpa` needs a database, or `ControllerIT` fails to start
the application.

## Run It

```bash
jeka project: runJar
```

```text
Tomcat started on port 8080 (http) with context path '/'
Started Application in 0.557 seconds
```

In another terminal:

```bash
curl localhost:8080/
```

```text
Hello World
```

Stop the application with *Ctrl+C*.

## Package It as a Docker Image

With Docker running:

```bash
jeka docker: build
```

The image is made of the compiled classes and the dependency jars, not of the JAR file, so `project: pack` is not
needed. `docker: build` compiles only when there are no compiled classes yet: after changing the code, run
`jeka project: compile docker: build`.

Without a module id, the image is named after the directory, `myweb:latest`. JeKa prints the command to run it:

```text
Run docker image with: docker run --rm -p 8080:8080 myweb:latest
```

```bash
docker run --rm -p 8080:8080 myweb:latest
```

`curl localhost:8080/` answers `Hello World` again.

With `@project.moduleId=org.example:myweb` and `@project.version=1.0.0` in `jeka.properties`, the image is
`org.example-myweb:1.0.0`. To choose the name, pass it: `jeka docker: build jvmImage.name=myorg/myweb:1.0`.

`jeka docker: buildNative` creates an image of a native executable
instead, compiled with GraalVM: see [Docker and Native Images](../how-to/docker-native.md).

### Without a Docker Daemon

The [Jib plugin](https://github.com/jeka-dev/jeka/blob/master/plugins/plugins.jib/README.md) builds the image without
Docker: it writes it to a tar file, or pushes it to a registry. Add it to `jeka.properties`:

```properties title="jeka.properties"
jeka.classpath=dev.jeka:springboot-plugin dev.jeka:jib-plugin
```

```bash
jeka jib: buildToTar        # writes jeka-output/jib-image.tar
jeka jib: buildToRegistry   # needs @jib.imageName, as ghcr.io/acme/myweb:1.0
```

Load the tar file with `docker load --input jeka-output/jib-image.tar`, or with Podman. The plugin README explains the
registry credentials.

## Next Steps

- The [Spring Boot plugin README](https://github.com/jeka-dev/jeka/blob/master/plugins/plugins.springboot/README.md):
  all its settings.
- [Project Layout](../how-to/layout.md#use-a-flat-layout): scaffold with a flat `src`/`test` layout, adding
  `layout.style=SIMPLE layout.mixSourcesAndResources=true` to the scaffold command.
- [Code Quality and Coverage](../how-to/quality.md): JaCoCo and SonarQube.
- Examples: [Spring Boot + Angular + SonarQube](https://github.com/jeka-dev/demo-project-springboot-angular),
  [Kotlin + Spring Boot + ReactJS](https://github.com/jeka-dev/working-examples/tree/master/springboot-kotlin-reactjs),
  and the [JeKa + Spring Boot + GraalVM video](https://youtu.be/yfmaAwAjJ2w).
