---
description: "The jekasrc KBean: builds an application or a library whose code is all in jeka-src; its methods and fields."
---

# Jekasrc KBean

<!-- header-autogen-doc -->

[`JekasrcKBean`](https://github.com/jeka-dev/jeka/blob/master/core/src/main/java/dev/jeka/core/tool/builtins/jekasrc/JekasrcKBean.java) is similar to `ProjectKBean`, but it facilitates building JVM-based code hosted entirely in the *jeka-src* folder with a simpler classpath organization.

- **Single Classpath**: By default, there is a single classpath. However, if a `_dev` package exists in the code structure, its contents are excluded when creating JARs, native executables, or Docker images. Typically, build and test classes are placed in `_dev` for application builds.
- **Dependency Declaration**: Dependencies are declared by annotating any class with the `@JkDep` annotation. Dependencies within the `_dev` package are excluded from production artifacts.

**Key Features**

- Resolves dependencies, compiles code, and runs tests.
- Creates various types of JAR files out-of-the-box: regular, fat, shaded, source, and Javadoc JARs.
- Infers project versions from Git metadata.
- Executes packaged JARs.
- Displays dependency trees and project setups.
- Scaffolds skeletons for new projects.
- **Plugin Development**: Particularly well-suited for developing reusable JeKa plugins (KBeans), as it allows you to write your plugin code directly in `jeka-src` and test it immediately.

## Usage

Create an application, a JeKa plugin, or a simple script:
```shell
jeka jekasrc: scaffold scaffold.kind=APP
jeka jekasrc: scaffold scaffold.kind=PLUGIN
jeka jekasrc: scaffold
```

Build and run:
```shell
jeka jekasrc: build              # run tests, then create the JAR
jeka jekasrc: pack               # create the JAR only
jeka jekasrc: runMain            # run the application from its classes
jeka jekasrc: runJar programArgs="arg1 arg2"
jeka jekasrc: info               # show the main class, classpath, manifest, ...
```

## Configuration

```properties title="jeka.properties"
# Make 'jekasrc:' optional on the command line (e.g. 'jeka pack')
jeka.kbean.default=jekasrc

# Needed for publishing
@jekasrc.moduleId=org.example:my-app
@jekasrc.gitVersioning.enable=true

# FAT by default
@jekasrc.jarType=REGULAR

# Used by runMain and runJar
@jekasrc.jvmOptions=-Xmx256m
@jekasrc.programArgs=arg1 arg2
```

There is no `version` property. Use `@jekasrc.gitVersioning.enable=true` as above, or `@maven.pub.version` for publishing. 
See [Maven KBean](kbeans-maven.md).

### Dependencies

Declare dependencies by annotating classes. Those declared in the `_dev` package are for tests and build only:

```java title="jeka-src/_dev/Custom.java"
package _dev;

import dev.jeka.core.tool.JkDep;
import dev.jeka.core.tool.JkPostInit;
import dev.jeka.core.tool.KBean;
import dev.jeka.core.tool.builtins.jekasrc.JekasrcKBean;

@JkDep("org.junit.jupiter:junit-jupiter")
@JkDep("org.junit:junit-bom:6.1.3@pom")
class Custom extends KBean {

    @JkPostInit(required = true)
    private void postInit(JekasrcKBean jekasrcKBean) {
        jekasrcKBean.setModuleId("org.example:my-app").setVersion("1.0.0");
        jekasrcKBean.packActions.append("say-done", () -> System.out.println("Packed!"));
    }
}
```

The `postInit` method customizes the build. Add `@custom=on` to *jeka.properties* to have `Custom` always initialized.

!!! note
    `@JkDep` values are read from the source code before compilation: write them as string literals, not constants.

**Example**

- [Base Application](https://github.com/jeka-dev/demo-base-application): The `JekasrcKBean` is set as the default KBean in `jeka.properties`. The accompanying `README.md` file details the available `jekasrc:` methods that can be invoked.

## Summary

<!-- body-autogen-doc -->