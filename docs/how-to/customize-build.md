---
description: "Customize a build with Java code in jeka-src: configure the project, add commands and settings, call other KBeans, change the compiler."
---

# Customize a Build in Java

When properties are not enough, write a KBean in `jeka-src` that configures the others. The scaffolds create one,
`Custom.java`, activated by `@custom=on` in `jeka.properties`. Another KBean of `jeka-src` runs its `@JkPreInit` and
`@JkPostInit` methods only when it is initialized: add `@<name>=on` to `jeka.properties` (as `@build=on`), or name it on
the command line (`jeka build: ...`). [KBean Lifecycle](../concepts/kbean-lifecycle.md) explains when each hook runs.

## Configure the Project

Configure the `JkProject` of the `project` KBean in a `@JkPostInit` method. It runs once the KBean is initialized with
its properties and command-line values, so what it sets always applies:

```java title="jeka-src/Custom.java"
import dev.jeka.core.api.project.JkProject;
import dev.jeka.core.tool.JkPostInit;
import dev.jeka.core.tool.KBean;
import dev.jeka.core.tool.builtins.project.ProjectKBean;

class Custom extends KBean {

    @JkPostInit(required = true)
    private void postInit(ProjectKBean projectKBean) {
        JkProject project = projectKBean.project;
        project.compilation.addJavaCompilerOptions("-Xlint:unchecked");
        project.pack.runtimeDependencies.add("org.postgresql:postgresql:42.7.4");
    }
}
```

Change the `JkProject`, not the fields of `ProjectKBean`: the KBean has already copied its fields into the project
when `@JkPostInit` methods run. `required = true` initializes the `project` KBean even when the command doesn't name it.
The `JkProject` API is described in the [Project API](../reference/api-project.md).

## Change a Default that Users Can Override

Set fields of another KBean in a static `@JkPreInit` method. It runs before properties and command-line values are
injected, so they still override it:

```java title="jeka-src/Custom.java"
import dev.jeka.core.api.testing.JkTestProcessor;
import dev.jeka.core.tool.JkPreInit;
import dev.jeka.core.tool.KBean;
import dev.jeka.core.tool.builtins.project.ProjectKBean;

class Custom extends KBean {

    @JkPreInit
    private static void preInit(ProjectKBean projectKBean) {
        projectKBean.test.progress = JkTestProcessor.JkProgressStyle.PLAIN;
    }
}
```

`jeka project: test test.progress=BAR` still shows the bar.

## Add a Command and a Setting

Public void methods are commands, public fields are settings, of your KBean as of any other:

```java title="jeka-src/Custom.java"
import dev.jeka.core.api.project.JkProject;
import dev.jeka.core.tool.JkDoc;
import dev.jeka.core.tool.JkPostInit;
import dev.jeka.core.tool.KBean;
import dev.jeka.core.tool.builtins.project.ProjectKBean;

class Custom extends KBean {

    @JkDoc("If true, tests whose class name ends with 'IT' are skipped")
    public boolean skipIT;

    @JkPostInit(required = true)
    private void postInit(ProjectKBean projectKBean) {
        projectKBean.project.flatFacade.addTestExcludeSuffixIf(skipIT, "IT");
    }

    @JkDoc("Prints the version of the project")
    public void showVersion() {
        System.out.println(load(ProjectKBean.class).project.getVersion());
    }
}
```

```bash
jeka project: test custom: skipIT=true
jeka custom: showVersion
```

`@JkDoc` texts appear in `jeka custom: --doc`.

## Call Other KBeans from a Command

Inject the KBeans you need with `@JkInject`, then call their methods:

```java title="jeka-src/Build.java"
import dev.jeka.core.tool.JkDoc;
import dev.jeka.core.tool.JkInject;
import dev.jeka.core.tool.KBean;
import dev.jeka.core.tool.builtins.project.ProjectKBean;
import dev.jeka.core.tool.builtins.tooling.maven.MavenKBean;

@JkDoc("A simple example to illustrate KBean concept.")
class Build extends KBean {

    @JkInject
    private ProjectKBean projectKBean;
    
    @JkInject
    private MavenKBean mavenKBean;

    @JkDoc("Clean, compile, test, create jar files, and publish them.")
    public void packPublish() {
        projectKBean.clean();
        projectKBean.test();
        projectKBean.pack();
        mavenKBean.publishLocal();
    }

}
```

Both KBeans are created and initialized with `Build`. `jeka build: packPublish` then runs them in sequence. The
publication needs a module id and a version:

```properties title="jeka.properties"
@project.moduleId=org.acme:my-lib
@project.version=1.0.0-SNAPSHOT
```

A version without `-SNAPSHOT` can be published only once: the next publication fails with
`The main artifact already exist`.

To get a KBean only when a command needs it, call `load(Class)`. It initializes the KBean if it is not yet:

```java
import dev.jeka.core.tool.JkDoc;
import dev.jeka.core.tool.builtins.tooling.nativeimage.NativeKBean;

@JkDoc("Compiles application to native executable")
public void createNativeExec() {
    load(NativeKBean.class).compile();
}

```

`find(Class)` returns the KBean only if it is already initialized, as an `Optional`:

```java
import dev.jeka.core.tool.builtins.tooling.docker.DockerKBean;

public void cleanup() {
    find(DockerKBean.class).ifPresent(dockerKBean -> {
        // Do something
    });
}
```

## Customize the Published POM

See [Customize the Published POM in Java](publish.md#customize-the-published-pom-in-java).

## Use the Eclipse Compiler

JeKa compiles with any JSR 199 compiler. Set the compiler of the project:

```java title="jeka-src/Custom.java"
import dev.jeka.core.api.project.JkProject;
import dev.jeka.core.tool.JkDep;
import dev.jeka.core.tool.JkPostInit;
import dev.jeka.core.tool.KBean;
import dev.jeka.core.tool.builtins.project.ProjectKBean;
import org.eclipse.jdt.internal.compiler.tool.EclipseCompiler;

@JkDep("org.eclipse.jdt:ecj:3.42.0")
class Custom extends KBean {

    @JkPostInit(required = true)
    private void postInit(ProjectKBean projectKBean) {
        JkProject project = projectKBean.project;
        project.compilerToolChain.setCompileTool(new EclipseCompiler());
        
        // You may pass additional options to the compiler
        project.compilation.addJavaCompilerOptions("-nowarn");
    }
}
```

Check that it is used with `jeka project: compile --verbose`: the compilation of the project logs
`Compile in-process with org.eclipse.jdt.internal.compiler.tool.EclipseCompiler.` (`jeka-src` is still compiled
with `javac`).

Lombok doesn't work with the Eclipse compiler as a plain annotation processor: it needs a Java agent there.

## Pass Options to the jeka-src Compiler

JeKa compiles `jeka-src` before running. Pass options to the Java compiler with `@JkCompileOption`, on any class of
`jeka-src`:

```java title="jeka-src/Script.java"
import dev.jeka.core.tool.JkCompileOption;
import dev.jeka.core.tool.KBean;

@JkCompileOption("-Xlint:-options")
class Script extends KBean {
}
```
