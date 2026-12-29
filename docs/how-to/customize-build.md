---
description: "Customize a build with Java code in jeka-src: configure the project, add a custom task that generates resources or Java sources, or runs once the jar is created, use a library in it, download a file with its checksum, extract files from a zip, add commands and settings, call other KBeans, change the compiler."
---

# Customize a Build in Java

When properties are not enough, write a KBean in `jeka-src` that configures the others. The scaffolds create one,
`Custom.java`, initialized by `@custom=on` in `jeka.properties`. Another KBean of `jeka-src` runs its `@JkPreInit` and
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

## Add a Custom Task to the Build

To run your own code as part of the build, insert an action in the compilation. This one embeds generated resources in
the jar: the Markdown files of `src/main/help`, and an index of their names. `@custom=on` in `jeka.properties` initializes
it, and no extra command is needed.

Only `postInit`, which plugs the action in, depends on JeKa. The action is plain Java: use the JDK or any library
([`@JkDep`](../reference/kbeans.md)) in it, and the `Jk*` classes only where they save code.

```java title="jeka-src/Custom.java"
import dev.jeka.core.api.file.JkPathFile;
import dev.jeka.core.api.file.JkPathTree;
import dev.jeka.core.api.project.JkProjectCompilation;
import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.tool.JkPostInit;
import dev.jeka.core.tool.KBean;
import dev.jeka.core.tool.builtins.project.ProjectKBean;

import java.nio.file.Path;
import java.util.List;

class Custom extends KBean {

    @JkPostInit(required = true)
    private void postInit(ProjectKBean projectKBean) {
        JkProjectCompilation compilation = projectKBean.project.compilation;

        // jeka-output/generated-resources. Absolute: a relative path is resolved against the base directory
        Path generatedDir = compilation.layout.resolveGeneratedResourceDir().toAbsolutePath();
        compilation.layout.addResources(generatedDir);
        compilation.preCompileActions.insertBefore("generate-help", JkProjectCompilation.RESOURCES_PROCESS_ACTION,
                () -> generateHelp(generatedDir.resolve("help")));
    }

    private void generateHelp(Path helpDir) {
        JkPathTree pages = JkPathTree.of(getBaseDir().resolve("src/main/help")).andMatching("**.md");
        JkPathTree.of(helpDir).createIfNotExists().deleteContent();   // nothing left from the previous build
        pages.copyTo(helpDir);
        List<String> names = pages.stream().excludeDirectories().relativizeFromRoot()
                .map(path -> path.toString().replace('\\', '/'))
                .sorted()
                .toList();
        JkPathFile.of(helpDir.resolve("index.txt")).write(String.join("\n", names));
        JkLog.info("%s help pages embedded.", names.size());
    }
}
```

```bash
jeka project: pack
```

```text
Task: generate-help
      2 help pages embedded.
Task: process-resources
Task: compile-java-sources
      1 Java source files compiled successfully.
Task: create-jar
      Jar created at: jeka-output/org.acme.demo.jar
```

The application reads them from the classpath, at `/help/index.txt`. In a Spring Boot application, generate them in
`static/help` to have them served at `/help/`.

Where to plug an action, on the `JkProject`. For the test code, use `test.compilation` instead of `compilation`:

| To | Use |
|---|---|
| Generate resources | `compilation.preCompileActions.insertBefore(name, JkProjectCompilation.RESOURCES_PROCESS_ACTION, action)`, as above |
| Generate Java sources | `compilation.addSourceGenerator(name, dir -> ...)`, see [below](#generate-java-sources) |
| Change the compiled classes | `compilation.postCompileActions.append(name, action)` |
| Use the jar, or create other files | `pack.actions.append(name, action)`, see [below](#run-code-once-the-jar-is-created) |

What you can rely on:

- The order is: source generators, `preCompileActions`, compilation, `postCompileActions`, then `pack.actions`. In each
  list, actions run in the order they were added, one at a time.
- They run on each build, also when the classes and the jar are up to date. `project: compile` and `project: test` don't
  run `pack.actions`; `project: runJar` runs them only when the jar doesn't exist yet.
- An action that throws an exception fails the build, with the message of the exception.
- The directories given by JeKa may hold the files of the previous build, until `--clean`.

With a source generator or an action added to `preCompileActions`, the Java sources are compiled only when something
changed for the compiler: a source, a resource, the classpath, an option, or a file written by the action in the class
directory. So write the same content when nothing changed: a generated file holding the time of the build makes the
sources compiled each time. With an action added to `postCompileActions`, the Java sources are always compiled.

To skip an expensive action, see
[Skip work when inputs are unchanged](../reference/api-files.md#skip-work-when-inputs-are-unchanged).

## Generate Java Sources

Register a source generator. JeKa runs it before the compilation, with the directory to write in, and compiles this
directory with the other sources. This one gives the version of the project to the application:

```java title="jeka-src/Custom.java"
import dev.jeka.core.api.file.JkPathFile;
import dev.jeka.core.api.project.JkProject;
import dev.jeka.core.tool.JkPostInit;
import dev.jeka.core.tool.KBean;
import dev.jeka.core.tool.builtins.project.ProjectKBean;

import java.nio.file.Path;

class Custom extends KBean {

    @JkPostInit(required = true)
    private void postInit(ProjectKBean projectKBean) {
        JkProject project = projectKBean.project;
        project.compilation.addSourceGenerator("build-info", dir -> generateBuildInfo(project, dir));
    }

    private void generateBuildInfo(JkProject project, Path dir) {
        // The path follows the package. 'write' creates the parent directories
        JkPathFile.of(dir.resolve("org/acme/BuildInfo.java")).write("""
                package org.acme;

                public class BuildInfo {
                    public static final String VERSION = "%s";
                }
                """.formatted(project.getVersion()));
    }
}
```

`dir` is `jeka-output/generated-sources/java/build-info`, named after the generator: the sources of the project are not
touched. The code of the project uses `BuildInfo` as any other class. `dir` keeps the files of the previous build until
`--clean`: when the names of the generated files vary, empty it first with
`JkPathTree.of(dir).createIfNotExists().deleteContent()`.

## Run Code Once the Jar Is Created

Append an action to `project.pack.actions`: they run in order, and the first one creates the jar.
`project.artifactLocator.getMainArtifactPath()` gives the path of this jar, in its final form (a bootable jar with the
Spring Boot plugin). This action gathers the jar and a start script in `jeka-output/dist`:

```java title="jeka-src/Custom.java"
import dev.jeka.core.api.file.JkPathFile;
import dev.jeka.core.api.project.JkProject;
import dev.jeka.core.tool.JkPostInit;
import dev.jeka.core.tool.KBean;
import dev.jeka.core.tool.builtins.project.ProjectKBean;

import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

class Custom extends KBean {

    @JkPostInit(required = true)
    private void postInit(ProjectKBean projectKBean) {
        JkProject project = projectKBean.project;
        project.pack.actions.append("create-dist", () -> createDist(project.artifactLocator.getMainArtifactPath()));
    }

    private void createDist(Path jar) {
        Path dist = jar.resolveSibling("dist");
        JkPathFile.of(jar).copyToDir(dist, StandardCopyOption.REPLACE_EXISTING);
        JkPathFile.of(dist.resolve("start.sh")).write("java -jar " + jar.getFileName() + "\n");
    }
}
```

```bash
jeka project: pack
```

```text
Task: create-jar
      Jar created at: jeka-output/org.acme.demo.jar
Task: create-dist
```

The action runs on each `pack` or `build`, also when the jar is up to date and not created again. To run an action before
the jar is created, use `project.pack.actions.insertBefore(name, JkProjectPackaging.CREATE_JAR_ACTION, action)`.

## Use a Library in a Custom Task

Declare it with `@JkDep` on the class that uses it, as many times as needed. JeKa downloads it with its transitive
dependencies to compile and run `jeka-src`. It is neither on the classpath of the application nor in its jar. This action
converts `CHANGELOG.md` to HTML with commonmark, and embeds the result in the jar:

```java title="jeka-src/Custom.java"
import dev.jeka.core.api.file.JkPathFile;
import dev.jeka.core.api.project.JkProjectCompilation;
import dev.jeka.core.tool.JkDep;
import dev.jeka.core.tool.JkPostInit;
import dev.jeka.core.tool.KBean;
import dev.jeka.core.tool.builtins.project.ProjectKBean;
import org.commonmark.parser.Parser;
import org.commonmark.renderer.html.HtmlRenderer;

import java.nio.file.Path;

@JkDep("org.commonmark:commonmark:0.24.0")
class Custom extends KBean {

    @JkPostInit(required = true)
    private void postInit(ProjectKBean projectKBean) {
        JkProjectCompilation compilation = projectKBean.project.compilation;
        Path generatedDir = compilation.layout.resolveGeneratedResourceDir().toAbsolutePath();
        compilation.layout.addResources(generatedDir);
        compilation.preCompileActions.insertBefore("changelog", JkProjectCompilation.RESOURCES_PROCESS_ACTION,
                () -> convert(getBaseDir().resolve("CHANGELOG.md"), generatedDir.resolve("changelog.html")));
    }

    private void convert(Path markdown, Path html) {
        String text = JkPathFile.of(markdown).readAsString();
        JkPathFile.of(html).write(HtmlRenderer.builder().build().render(Parser.builder().build().parse(text)));
    }
}
```

The other classes of `jeka-src` can use the library too. When a task grows, move its code to a class of its own there.

## Download a File with Its Checksum

Download a file once, check its SHA-256, and keep it in `.jeka-work`, which survives `--clean`. Call this method from an
action as above, or from a command:

```java
import dev.jeka.core.api.file.JkPathFile;

import java.nio.file.Files;
import java.nio.file.Path;

private Path download(String url, String sha256) {
    Path file = getBaseDir().resolve(".jeka-work/downloads/" + sha256);
    if (!Files.exists(file)) {
        // Under another name until it is complete and checked
        JkPathFile part = JkPathFile.of(file.resolveSibling(sha256 + ".part")).fetchContentFrom(url);
        String actual = part.checksum("SHA-256");
        if (!sha256.equals(actual)) {
            throw new IllegalStateException("Expected SHA-256 " + sha256 + " for " + url + " but got " + actual);
        }
        part.move(file);
    }
    return file;
}
```

`fetchContentFrom` creates the parent directories, follows redirects, and fails on an HTTP error such as 404. The other
methods of `JkPathFile` are `readAsString()`, `readAsLines()`, `write(String)`, `write(byte[])`, `copyToDir(dir)`,
`move(target)`, `deleteIfExists()`, `exists()` and `get()`, which returns the `Path`.

## Extract Files from a Zip

Open the zip as a tree of files, select some with a pattern, and copy them. This puts the fonts of any directory of the
zip directly in `targetDir`:

```java
import dev.jeka.core.api.file.JkPathFile;
import dev.jeka.core.api.file.JkZipTree;

import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

private void extractFonts(Path zipFile, Path targetDir) {
    try (JkZipTree zip = JkZipTree.of(zipFile)) {
        zip.andMatching("**/*.ttf", "*.ttf").getFiles()
                .forEach(font -> JkPathFile.of(font).copyToDir(targetDir, StandardCopyOption.REPLACE_EXISTING));
    }
}
```

`copyToDir` creates `targetDir` when it doesn't exist. It copies from a zip since JeKa 0.12.3. To keep
the directories of the zip, use `zip.andMatching("**/*.ttf").copyTo(targetDir)`.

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
