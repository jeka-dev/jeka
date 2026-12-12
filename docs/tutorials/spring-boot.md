---
description: "Create, build, run and package a Spring Boot application with JeKa and its Spring Boot plugin."
---

# Build a Spring Boot Application

To create a new Spring Boot project, execute:
```bash
jeka -cp=dev.jeka:springboot-plugin project: scaffold springboot:
```

Without version, JeKa uses the plugin version matching its own version.

This generates the following project structure:
```
.
├── src                  
│   ├── main             
│   │   ├── java
│   │   │   └── app
│   │   │       ├── Application.java      <- Spring Boot app class
│   │   │       └── Controller.java       <- REST controller
│   │   └── resources
│   │       └── application.properties
│   └── test             
│       └── java
│           └── app
│               └── ControllerIT.java     <- Integration Test for REST controller 
├── jeka-src             
│   └── Custom.java      <- Optional build class (if needed)
├── jeka.project.deps    <- Spring Boot and extra dependencies
├── jeka.properties      <- Build configuration 
├── jeka.ps1             
├── jeka                 
├── AGENTS.md            <- Describes build commands and conventions, for coding agents and humans
└── README.md            <- Points to AGENTS.md
```
This contains a minimal workable project with production and test code. 

## Modify Layout
You can choose a simpler code layout structure when scaffolding:
```bash
jeka -cp=dev.jeka:springboot-plugin project: scaffold layout.style=SIMPLE layout.mixSourcesAndResources=true springboot:
```
You'll end up with the following code layout:
```
.
├── src       <- Contains both Java code and resources    
├── test      <- Contains both Java code and resources for testing
```
To convert an existing project, see [Simple Layout](build-projects.md#simple-layout).

## Modify Dependencies
The dependencies are generated with the latest Spring Boot version:
```ini title="jeka.project.deps"
[version]
org.springframework.boot:spring-boot-dependencies:4.2.0@pom

[compile]
org.springframework.boot:spring-boot-starter-webmvc

[test]
org.springframework.boot:spring-boot-starter-webmvc-test
```
You can start from here for modifying, adding code, tests and dependencies.

## Execute Commands

These are the most useful commands for developing Spring Boot applications.

```text title="Common Commands"
jeka project: test       # Compiles and run tests
jeka project: pack       # Compiles and creates Bootable Jar, without running tests
jeka project: runJar     # Runs the bootable JAR
jeka project: build      # Full build, as 'mvn verify': clean, compile, test, pack, quality checks, e2e tests
jeka project: depTree    # Displays the dependency tree

jeka docker: build       # Creates Docker image containing the Spring Boot application
jeka docker: buildNative # Creates Docker image for the native-compiled application
```

## What Next?

Explore more advanced topics and real-world examples:

- **[Source-Runnable Applications](source-runnable-apps.md)**: Run or install apps directly from Git.
- **[Spring Boot + Angular + SonarQube Example](https://github.com/jeka-dev/demo-project-springboot-angular)**: A complete full-stack example.
- **[Kotlin + Spring Boot + ReactJS Example](https://github.com/jeka-dev/working-examples/tree/master/springboot-kotlin-reactjs)**: Using Kotlin with modern web frameworks.
- **[JeKa + Spring Boot + GraalVM Video](https://youtu.be/yfmaAwAjJ2w)**: Watch JeKa in action.
- **[Basics Tutorial](basics.md)**: Deep dive into JeKa core concepts.
