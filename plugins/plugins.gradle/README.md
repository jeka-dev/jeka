# Gradle Plugin for JeKa

A plugin to execute Gradle projects from JeKa, in the same way the built-in `maven` KBean wraps Maven builds:
same commands (`wrap`, `wrapPackage`) and properties (`args`, `appModule`).

It provides a [KBean](src/dev/jeka/plugins/gradle/GradleKBean.java) to run Gradle commands from JeKa,
with the current JVM and environment forwarded automatically. The Gradle wrapper (`gradlew`/`gradlew.bat`)
is used when present in the project directory, otherwise falls back to the system `gradle`.

It also exposes [`JkGradle`](src/dev/jeka/plugins/gradle/JkGradle.java) and
[`JkGradleProject`](src/dev/jeka/plugins/gradle/JkGradleProject.java) for programmatic usage.

The plugin is released with JeKa, on Maven Central since JeKa 0.11.69: `jeka.classpath=dev.jeka:gradle-plugin`
takes the version of the JeKa running it.

## Run a Gradle Application from Source

Add a `jeka.properties` file at the root of your Gradle project:

```properties
jeka.java.version=21

jeka.classpath=dev.jeka:gradle-plugin
jeka.program.build=gradle: wrapPackage
```

For multi-module projects, specify which sub-module contains the application:

```properties
jeka.java.version=21

jeka.classpath=dev.jeka:gradle-plugin
jeka.program.build=gradle: wrapPackage appModule=app
```

Then run:

```bash
jeka -p
```

JeKa invokes `wrapPackage`, which runs `gradle clean build -x test`, empties `jeka-output/`, copies the produced JAR
from `build/libs/` (or `<appModule>/build/libs/`) there, and runs it.

> **Requirement:** The Gradle build must produce an executable fat JAR (with `Main-Class` set in the manifest).
> See [sample/app/build.gradle](sample/app/build.gradle) for an example.
> It must produce a single runnable JAR in `build/libs/`: JeKa runs the first one it finds, skipping the `-plain.jar`
> of a Spring Boot build, and `-sources.jar` or `-javadoc.jar`. With JeKa 0.11.71 or older, which doesn't skip
> `-plain.jar`, disable it with `jar { enabled = false }`.

For native builds (requires GraalVM and the `org.graalvm.buildtools.native` plugin):

```properties
jeka.program.build.native=gradle: wrapNative appModule=app -Djeka.java.distrib=graalvm -Djeka.java.version=21
```

See [sample/](sample/) for a complete working example.

## KBean Fields

| Field       | Type   | Default | Description                                                                              |
|-------------|--------|---------|------------------------------------------------------------------------------------------|
| `args`      | String | `""`    | Extra arguments forwarded to the `gradle` command. Example: `--info -Pprofile=prod`      |
| `appModule` | String | (root)  | Sub-module containing the application in multi-module projects.                           |

## Tasks

| Task          | Description                                                                                                                                   |
|---------------|-----------------------------------------------------------------------------------------------------------------------------------------------|
| `wrap`        | Runs Gradle using the arguments defined in `args`.                                                                                            |
| `wrapPackage` | Runs `clean build -x test`, empties `jeka-output/`, and copies produced artifacts from `build/libs/` (or `<appModule>/build/libs/`) there. |
| `wrapBuild`   | Deprecated: use `wrapPackage`, which does the same.                                                                                           |
| `wrapNative`  | Runs `nativeCompile -x test` and copies the native executable from `build/native/nativeCompile/` to `jeka-output/`. Requires GraalVM and `org.graalvm.buildtools.native`. |

## Programmatic Usage

Use `JkGradle` or `JkGradleProject` directly for lower-level control:

```java
// Run an arbitrary Gradle command
JkGradle.of(myProjectDir)
        .addParams("clean", "build", "--info")
        .exec();

// Use the project wrapper
JkGradleProject project = JkGradleProject.of(myProjectDir);
project.cleanBuild().exec();
project.publishToMavenLocal().exec();
```

### From a KBean

```java
@JkDep("dev.jeka:gradle-plugin")
class Build extends KBean {

    @JkInject
    GradleKBean gradle;

    public void buildAndPackage() {
        gradle.wrapPackage();
    }
}
```

## Upgrade

- **After JeKa 0.11.71:** `wrapBuild` is renamed `wrapPackage`, as in the `maven` KBean. `wrapBuild` still works, does
  the same, and is deprecated. With JeKa 0.11.71 or older, use `wrapBuild`.

Source code: [GradleKBean](src/dev/jeka/plugins/gradle/GradleKBean.java)
