<img src="../../docs/images/plugins/springboot.png" alt="Spring-Boot + JeKa" width="360">

# Spring Boot Plugin for JeKa

Adapt `project` or `jekasrc` KBean for Spring-Boot:

- Produce bootable jars
- Customize .war file for projectKBean
- Compile the project with `-parameters`, as Spring reads parameter names by reflection
- Adapt scaffolding
- Include Spring Maven repositories for resolution
- Adapt Docker image generator to include port exposure

To build the image without a Docker daemon, use the [jib plugin](../plugins.jib). It doesn't read `exposedPorts`:
set the ports on its side.

```properties
jeka.classpath=dev.jeka:springboot-plugin dev.jeka:jib-plugin
@jib.ports=8080
```

Resources:

- Command-line documentation: `jeka springboot: --doc`.
- Source Code: [Visit here](src/dev/jeka/plugins/springboot/SpringbootKBean.java).
- Example: [Simple app](https://github.com/jeka-dev/demo-springboot-simple).

## Quick Start

Create a Spring-Boot project from scratch:
```shell
jeka -cp=dev.jeka:springboot-plugin project: scaffold springboot:
```

This command downloads the plugin, in the same version as JeKa, and initializes a Spring Boot project in the current working directory.
The scaffolded project contains workable code and configuration based on the latest Spring-Boot version. Add
`scaffold.kind=EMPTY` to get the configuration only, without sample code.

## Initialization

**Required.** The plugin has no effect on the build until it is initialized. Having it in `jeka.classpath`, or setting its
properties, is not enough. Either:

- add `@springboot=on` to *jeka.properties*, to [initialize it](https://jeka-dev.github.io/jeka/concepts/kbean-lifecycle/#which-kbeans-are-initialized) on every run of `jeka`;
- or name it on the command line, to initialize it for that run only: `jeka project: pack springboot:`.

| Command | Without initialization | With initialization |
|---|---|---|
| `jeka project: pack` | Creates a plain jar, without the dependencies. | Creates a bootable JAR, and compiles with `-parameters`. Fails if no class is annotated with `@SpringBootApplication`. |
| `jeka project: test` | Runs the tests in a forked process, or in the one of JeKa with `@project.test.fork=false`. | Always runs them in a forked process. |
| `jeka project: scaffold` | Creates a plain Java project. | Creates a Spring Boot project. |
| `jeka docker: build` | Exposes no port, by default. | Exposes the ports of `exposedPorts` (`8080` by default). |
| `jeka native: compile` | Doesn't run the Spring Boot AOT processing. | Runs it before creating the native executable. |

Without a project (`jekasrc` KBean), it applies to `jekasrc: pack` and `jekasrc: scaffold` in the same way.

## Configuration

```properties
jeka.classpath=dev.jeka:springboot-plugin
@springboot=on

# Optional properties
@springboot.springRepo=MILESTONE
@springboot.aotProfiles=stage,mock
@springboot.exposedPorts=80
@springboot.createWarFile=true
```

`@springboot=on` is required: see [Initialization](#initialization).

With `createWarFile=true`, `project: pack` creates both the bootable JAR and the WAR file. 
For now, it also runs the tests, and may display a harmless `jeka-war... is empty or does not exists` warning.

## Properties

| Property                       | Description                                                                                      |
|--------------------------------|--------------------------------------------------------------------------------------------------|
| createBootJar [boolean]        | If true, create a bootable jar artifact.                                                         |
| createOriginalJar [boolean]    | If true, create original jar artifact for publication (jar without embedded dependencies).       |
| createWarFile [boolean]        | If true, create a .war file.                                                                     |
| springRepo [enum:JkSpringRepo] | Specific Spring repo where to download spring artifacts. Not needed if you use official release. |
| aotProfiles [String]           | The springboot profiles that should be activated while processing AOT.                           |
| exposedPorts [String]          | Space separated string of ports to expose. This is likely to be used by external tool as Docker. |

## Commands

| Command   | Description                                    |
|-----------|------------------------------------------------|
| info      | Provides info about this plugin configuration. |

## Programmatic Usage

We can also configure a `JkProject` instance programmatically for working with Spring-Boot.

```java title="jeka-src/Custom.java"
import dev.jeka.core.api.project.JkProject;
import dev.jeka.core.tool.JkDep;
import dev.jeka.core.tool.JkPostInit;
import dev.jeka.core.tool.KBean;
import dev.jeka.core.tool.builtins.project.ProjectKBean;
import dev.jeka.plugins.springboot.JkSpringbootProject;

@JkDep("dev.jeka:springboot-plugin")
class Custom extends KBean {

    @JkPostInit(required = true)
    private void postInit(ProjectKBean projectKBean) {
        JkProject project = projectKBean.project;
        JkSpringbootProject.of(project)
                .configure()
                .includeParentBom("4.2.0");
    }
}
```
With this configuration, `@springboot=on` is not needed.

## Examples

[`samples/basic`](samples/basic) is a complete project using this plugin, run by the build of JeKa (`SamplesTest`).
