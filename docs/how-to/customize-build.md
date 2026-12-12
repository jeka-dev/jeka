---
description: "Customize a build with Java code in jeka-src: configure the project, call other KBeans, change the compiler."
---

# Customize a Build in Java

When properties are not enough, write a KBean in `jeka-src` that configures the others. See
[KBean Lifecycle](../concepts/kbean-lifecycle.md) for the order in which KBeans are initialized.

## Customize a Project

For complex logic, use `jeka-src/Custom.java`. This allows you to hook into the build lifecycle using `@JkPostInit`.

```java title="jeka-src/Custom.java"
import dev.jeka.core.tool.JkDoc;
import dev.jeka.core.tool.KBean;
import dev.jeka.core.tool.builtins.project.ProjectKBean;
import dev.jeka.core.tool.JkPostInit;

public class Custom extends KBean {

    @JkPostInit(required = true)
    private void postInit(ProjectKBean projectKBean) {
        // Customize compiler options
        projectKBean.project.compilation.addJavaCompilerOptions("-Xlint:unchecked");
        
        // Add a runtime dependency
        projectKBean.project.pack.runtimeDependencies.add("org.postgresql:postgresql:42.7.4");
    }

    @JkDoc("Custom action that can be called from CLI")
    public void myAction() {
        System.out.println("Hello from Custom KBean!");
    }
}
```

Run your custom action with: `jeka custom: myAction`.

!!! note
    The `JkProject` object is the heart of the `project` KBean. It provides a rich API for every aspect of the build. [See API Reference](../reference/api-project.md).

## Configure the JkProject, not the ProjectKBean

If you want to configure a project programmatically, either within the project itself or to create a plugin, you should access the `JkProject` instance directly instead of using the `ProjectKBean`.

The `ProjectKBean` initializes the project and configures it with its own settings in its `init` method. After that, it should not be modified. If you change the `ProjectKBean` instance in your code, the underlying `JkProject` instance will already have been configured by the `ProjectKBean`, meaning your changes will have no effect.

```java
import dev.jeka.core.api.project.JkProject;
import dev.jeka.core.api.testing.JkTestProcessor;
import dev.jeka.core.tool.JkPostInit;
import dev.jeka.core.tool.KBean;
import dev.jeka.core.tool.builtins.project.ProjectKBean;

public class Build extends KBean {

    @JkPostInit(required = true)
    private void postInit(ProjectKBean projectKBean) {
        JkProject project = projectKBean.project;
        project.test.processor.engineBehavior
                .setProgressDisplayer(JkTestProcessor.JkProgressStyle.STEP);
    }
}
```

## Invoke KBean from another KBean

### Using @JkInject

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
Both `ProjectKBean` and `MavenKBean` are created and injected into the `Build` KBean during initialization.

Publishing needs a module ID and a version. Set them, then run `jeka build: packPublish`:
```properties title="jeka.properties"
@project.moduleId=org.example:my-lib
@project.version=1.0.0-SNAPSHOT
```

### Using #load and #find methods

As we saw earlier, you can dynamically retrieve a `KBean` using the `KBean#load(Class)` method.  
This method forces the initialization of the `KBean` if it is not already present.  
It is useful when you need a specific `KBean` only within certain methods.

```java
import dev.jeka.core.tool.JkDoc;
import dev.jeka.core.tool.builtins.tooling.nativ.NativeKBean;

@JkDoc("Compiles application to native executable")
public void createNativeExec() {
    load(NativeKBean.class).compile();
}

```

On the other hand, the `KBean#find(Class)` method returns an `Optional<? extends KBean>`,  
which is empty if the specified `KBean` is not initialized.  
This is helpful for performing conditional tasks based on the presence of a `KBean`.

```java
import dev.jeka.core.tool.builtins.tooling.docker.DockerKBean;

public void cleanup() {
    find(DockerKBean.class).ifPresent(dockerKBean -> {
        // Do something
    });
}
```

## Configure a KBean from another KBean

Whether you want to create a JeKa plugin or simply configure a build, the approach is the same: 
create a `KBean` and configure an existing one.

For example, to configure a build, you can create a `Build` class as follows:

```java title="jeka-src/Build.java"
import dev.jeka.core.api.depmanagement.JkTransitivity;
import dev.jeka.core.api.project.JkProject;
import dev.jeka.core.api.testing.JkTestProcessor;
import dev.jeka.core.tool.JkPostInit;
import dev.jeka.core.tool.JkPreInit;
import dev.jeka.core.tool.KBean;
import dev.jeka.core.tool.builtins.project.ProjectKBean;
import dev.jeka.core.tool.builtins.tooling.maven.MavenKBean;

class Build extends KBean {

    public boolean skipIT;

    @JkPreInit
    private static void preInit(ProjectKBean projectKBean) {
        projectKBean.test.progress = JkTestProcessor.JkProgressStyle.PLAIN;
    }

    @JkPostInit(required = true)
    private void postInit(ProjectKBean projectKBean) {
        JkProject project = projectKBean.project;
        project.flatFacade.dependencies.compile
                .add("com.google.guava:guava:33.3.1-jre")
                .add("org.openjfx:javafx-base:21");
        project.flatFacade.dependencies.test
                .add("org.junit.jupiter:junit-jupiter:5.8.1");
        project.flatFacade
                .addTestExcludeSuffixIf(skipIT, "IT");
    }

    @JkPostInit
    private void postInit(MavenKBean mavenKBean) {

        // Customize the published pom dependencies
        mavenKBean.getPublication().customizeDependencies(deps -> deps
                .withTransitivity("com.google.guava:guava", JkTransitivity.RUNTIME)
                .minus("org.openjfx:javafx-base")
        );
    }

}
```
This KBean defines a `Build` class that customizes the `project` and `maven` KBeans. 

See [KBean Lifecycle](../concepts/kbean-lifecycle.md#which-value-wins) for when `@JkPreInit` and `@JkPostInit` methods run.

## Use the Eclipse Compiler

JeKa can use any JSR199 Java compiler to compile your Java code. Just set the compiler instance you need as follows:

```java
import dev.jeka.core.api.project.JkProject;
import dev.jeka.core.tool.JkDep;
import dev.jeka.core.tool.JkPostInit;
import dev.jeka.core.tool.KBean;
import dev.jeka.core.tool.builtins.project.ProjectKBean;
import org.eclipse.jdt.internal.compiler.tool.EclipseCompiler;

@JkDep("org.eclipse.jdt:ecj:3.42.0")
public class Build extends KBean {

    @JkPostInit(required = true)
    private void postInit(ProjectKBean projectKBean) {
        JkProject project = projectKBean.project;
        project.compilerToolChain.setCompileTool(new EclipseCompiler());
        
        // You may pass additional options to the compiler
        project.compilation.addJavaCompilerOptions("-nowarn");
    }
}
```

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
