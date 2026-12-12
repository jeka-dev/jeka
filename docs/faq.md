# Frequently Asked Questions

## Network - Security

### My organization prevents access to Maven Central. What can I do?

You can [configure Maven repositories](reference/properties.md#repositories) in a central place by editing the `[USER HOME]/.jeka/global.properties` file.

```properties
jeka.repos.download=https://my.company/repo

# You can specify username/password
jeka.repos.download.username=myName
jeka.repos.download.password=myPassw0rd!

# ... or specify Authorization header to avoid password in clear
jeka.repos.download.headers.Authorization=Basic hKXhhtggjREfg4P=
```

To fetch JeKa distributions, specify the `jeka.distrib.location` property, pointing to a folder. 
This property is better placed in the `jeka.properties` file, as it may vary from one project to another.

### My organization prevents downloading JDKs. What can I do?

You can specify a local location for each JDK version you are using as follows:
```properties
jeka.jdk.11=/my/path/to/jdk11/home
jeka.jdk.17=/my/path/to/jdk17/home
...
```
This information can be stored in the project's `jeka.properties` file, in `[USER HOME]/.jeka/global.properties`, or passed as environment variables.

### I'm behind a proxy, how should I configure JeKa?

JeKa just leverages the standard Java mechanism to handle proxies. For example, you can:

- Set the `JAVA_TOOL_OPTIONS` environment variable to `-Dhttps.proxyHost=my.proxy.host -Dhttps.proxyPort=8888`.
- Or specify proxy properties to the JeKa command line, such as: `-Dhttps.proxyHost=my.proxy.host -Dhttps.proxyPort=8888`.

See [here](https://stackoverflow.com/questions/120797/how-do-i-set-the-proxy-to-be-used-by-the-jvm) for more details on arguments.

## Legacy Tools

### How can I use Maven/Gradle in conjunction with JeKa?

Nothing prevents using JeKa alongside Maven or Gradle in the same project, except that in an IDE, synchronization may interfere between the two systems.

To avoid this, the `jeka-src` folder should exist in its own IntelliJ module. JeKa provides a simple way to achieve this.

From an existing *Maven*/*Gradle* project, execute:
```bash
jeka base: scaffold
```
This will generate a `jeka-src` folder,along with a `jeka.properties` file.

Edit the `jeka.properties` file, and add:
```properties
@intellij.splitModule=true
```
Generate the `.iml` file by synchronizing within the IDE, or by running:
```bash
jeka intellij: sync
```
In IntelliJ, go to `Project Settings` -> `Modules` -> `Import Module` -> choose `[project dir]/.idea/xxxx-jeka.iml`.


### How can I run my Maven or Gradle build from JeKa?

The `maven` KBean, built in, runs Maven with the JDK selected by JeKa, using the Maven wrapper (`mvnw`) when present:
```bash
jeka maven: wrap args="clean install"
```

For Gradle, add the [Gradle plugin](https://github.com/jeka-dev/jeka/tree/master/plugins/plugins.gradle). It runs the
Gradle wrapper (`gradlew`) when present:
```bash
jeka -cp=dev.jeka:gradle-plugin gradle: wrap args="clean build"
```

Both offer `wrapPackage`, which builds the application and copies it to `jeka-output`, so that `jeka -p` can run a
Maven or Gradle project from its sources. See [Maven Projects](tutorials/source-runnable-apps.md#maven-projects) and
[Gradle Projects](tutorials/source-runnable-apps.md#gradle-projects).

### What is the JeKa equivalent of `mvn verify` or `gradle build`?

`jeka project: build`. It cleans, compiles, runs the tests, creates the JAR, then runs the quality checkers 
(e.g. SonarQube, when the plugin is activated) and the end-to-end tests, if any. 
`jeka project: pack` alone doesn't run the tests. See [Build the Project](tutorials/build-projects.md#build-the-project) 
and the [command equivalents](comparison.md#common-commands).

### How can I migrate my project from Maven?

Follow [Migrate a Maven Project](tutorials/migrate-from-maven.md). 
The `jeka maven: migrateDeps` command translates the dependencies of the `pom.xml` file.

## Performance—Caching

### How can I run tests in parallel?

Run them in several JVMs with `@project.test.forkCount=4` in *jeka.properties* (or `0.5C`, half the CPU cores), as
Gradle's `maxParallelForks` or Maven Surefire's `forkCount`. Otherwise, enable the parallel execution of JUnit Jupiter
in *src/test/resources/junit-platform.properties*: `junit.jupiter.execution.parallel.enabled=true`, and set the
execution mode to `concurrent`. See [Run Tests in Parallel](tutorials/build-projects.md#run-tests-in-parallel).

### How to cache downloaded dependencies in GitHub Actions?

*JeKa* caches downloaded dependencies (JDKs, JeKa distributions, Maven artifacts, Node.js executables, etc.) in a single 
directory at `[USER HOME]/.jeka/cache`.

When running as a *GitHub Action*, this directory is empty at the start of the build. We need to save/restore it in 
order to make it persist from one build to another.

For this, we can use the [cache action](https://github.com/actions/cache) as follows:
```yaml
    - name: Restore JeKa cache
      uses: actions/cache/restore@v4
      with:
        path: ~/.jeka/cache
        key: ${{ runner.os }}

    - name: Run some JeKa commands
      run: "./jeka project: build ..."
      
    - name: Save JeKa cache
      uses: actions/cache/save@v4
      with:
        path: ~/.jeka/cache
        key: ${{ runner.os }}
```

## Errors

### JUnit Platform

I see this error message when I launch tests. What can I do?
```text
OutputDirectoryProvider not available; probably due to unaligned versions of the junit-platform-engine and junit-platform-launcher jars on the classpath/module path.
```
You can explicitly declare the JUnit component versions in `jeka.project.deps` as:
```ini
[test]
org.junit.platform:junit-platform-launcher:1.12.2
org.junit.jupiter:junit-jupiter:5.12.2
```

## Misc

### How do I configure projects from code?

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

### How can I use the Eclipse compiler in JeKa?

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

### How can I sync Eclipse/IntelliJ without using `ProjectKBean`?

[`ProjectKBean`](reference/kbeans-project.md) and [`BaseKBean`](reference/kbeans-base.md) provide IDE synchronization out-of-the-box, but you may prefer not to use them.

If you use a different structure to build your project, simply let your `KBean` implement `JkIdeSupportSupplier` and implement its `getJavaIdeSupport()` method to provide the information necessary to generate IDE metadata files.

For synchronization, just execute `jeka intellij: sync` as usual.









