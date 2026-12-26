---
description: "Make an application built with JeKa, Maven, Gradle or another tool runnable and installable from its Git repository."
---

# Make an Application Source-Runnable

When a user runs or installs an application from its Git repository (`jeka -r <url> -p`, `jeka app: install`), JeKa
builds it first, then runs what the build left in `jeka-output`. These recipes show what the repository needs, for each
build tool. To run such applications, see [Run Applications from Git](../tutorials/source-runnable-apps.md).

## Make a JeKa Project Runnable

Applications built with JeKa are "source-runnable" by default. 

When running or installing a remote application, JeKa clones the repository and builds it:

1. It tries to execute the command specified in the `jeka.program.build` property from the project's `jeka.properties`.
2. If this property is missing, it runs `jeka project: pack pack.jarType=FAT pack.detectMainClass=true -Djeka.test.skip=true` (for Java projects with a `src` directory).
3. Otherwise, it runs `jeka jekasrc: pack -Djeka.test.skip=true`.

For native execution (or when `runtime=NATIVE`), JeKa:

1. Tries to execute the command specified in `jeka.program.build.native`.
2. If missing, it uses `jeka.program.build` followed by `native: compile`. For a Maven or Gradle project, this compiles
   [the JAR they produced](#compile-a-maven-or-gradle-application-to-native).
3. If both are missing, it runs `native: compile`.

JeKa then looks in the `jeka-output` directory to run the resulting JAR or native binary.

## Make a Maven Project Runnable

Maven projects can be installed from source using the `maven:` KBean. 
Add a `jeka.properties` file to your Maven project root to configure the build delegation:

```properties
jeka.java.version=21

# Delegate build to Maven wrapper
jeka.program.build=maven: wrapPackage

```

For multi-module projects, specify which module contains the application:
```properties
jeka.program.build=maven: wrapPackage appModule=app
```

`wrapPackage` runs `mvn clean package -Dmaven.test.skip=true`, empties `jeka-output/`, and copies the files of `target/`
(or `<appModule>/target/`) there, where JeKa runs the JAR.

For desktop applications (installed using `runtime=BUNDLE`), specify the *Maven* command and the location of the distribution:
```properties
jeka.program.build.bundle=maven: wrapPackage args="-Pjpackage"
jeka.program.bundle.dist=target/dist
```

**Requirements:**

1. **Maven wrapper** (recommended): Include `mvnw` / `mvnw.cmd` in your repository, to make the build fully portable. Otherwise, `mvn` must be in the `PATH`.
2. **Fat JAR plugin**: Configure `maven-shade-plugin` to create an executable JAR, with a main class. Otherwise, running the application fails with `no main manifest attribute`.
    ```xml
    <plugin>
      <groupId>org.apache.maven.plugins</groupId>
      <artifactId>maven-shade-plugin</artifactId>
      <version>3.6.0</version>
      <executions>
        <execution>
          <phase>package</phase>
          <goals><goal>shade</goal></goals>
          <configuration>
            <transformers>
              <transformer implementation="org.apache.maven.plugins.shade.resource.ManifestResourceTransformer">
                <mainClass>com.example.app.App</mainClass>
              </transformer>
            </transformers>
          </configuration>
        </execution>
      </executions>
    </plugin>
    ```

See a complete example at [demo-maven-multimodule](https://github.com/jeka-dev/demo-maven-multimodule).

## Make a Gradle Project Runnable

Gradle projects can be made source-runnable using the `gradle:` KBean from the [Gradle plugin](https://github.com/jeka-dev/jeka/tree/master/plugins/plugins.gradle).
It works as the `maven:` KBean above: same commands (`wrap`, `wrapPackage`) and properties (`args`, `appModule`).

Add a `jeka.properties` file to your Gradle project root:

```properties
jeka.java.version=21

jeka.classpath=dev.jeka:gradle-plugin
jeka.program.build=gradle: wrapPackage
```

`wrapPackage` runs `gradle --no-daemon clean build -x test`, empties `jeka-output/`, and copies the files of `build/libs/` there, where JeKa runs the JAR.

For multi-module projects, specify which sub-module contains the application:
```properties
jeka.program.build=gradle: wrapPackage appModule=app
```

!!! note
    `wrapPackage` comes with JeKa 0.11.72. With JeKa 0.11.71 or older, use `gradle: wrapBuild`,
    which does the same and no longer exists in recent versions.

**Requirements:**

1. **Gradle wrapper**: Include `gradlew` / `gradlew.bat` in your repository (to make the build fully portable).
2. **Fat JAR**: Configure the `jar` task to produce an executable fat JAR with `Main-Class` in the manifest:

```groovy
jar {
    manifest {
        attributes 'Main-Class': 'com.example.app.App'
    }
    from {
        configurations.runtimeClasspath.collect { it.isDirectory() ? it : zipTree(it) }
    }
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
}
```

Make the build produce a single runnable JAR in `build/libs/`: JeKa runs the first one it finds, skipping the
`-plain.jar` of a Spring Boot build, and `-sources.jar` or `-javadoc.jar`. With JeKa 0.11.71 or older, which doesn't skip
`-plain.jar`, disable it with `jar { enabled = false }`.

See a complete example at [plugins/plugins.gradle/sample](https://github.com/jeka-dev/jeka/tree/master/plugins/plugins.gradle/sample).

## Compile a Maven or Gradle Application to Native

With JeKa 0.12.5 or later, the Maven or Gradle build needs no native configuration: JeKa compiles the fat JAR it produces,
and downloads GraalVM if needed. The `jeka.program.build` property above is enough to install the application as a native
executable:
```shell
jeka app: install repo=https://github.com/my-org/my-app runtime=NATIVE
```

From the project, to try it:
```shell
jeka gradle: wrapPackage native: compile
```

JeKa applies the [GraalVM reachability metadata](../reference/kbeans-native.md) of the libraries merged in the JAR. It finds
them from their `META-INF/maven/**/pom.properties` files: keep these files in the JAR. A library built without Maven has
none, so its metadata of the repository isn't applied. Set the options of the compilation in `jeka.properties`, for example
`@native.includeAllResources=true` if the application reads resources.

An application that needs its framework to prepare the native compilation, such as Spring Boot, can't be compiled from its JAR.
Use the GraalVM plugin of the build in this case (`native-maven-plugin` in a Maven profile, or
`org.graalvm.buildtools.native` in Gradle), and tell JeKa how to call it:
```properties
# Maven
jeka.program.build.native=maven: wrapPackage args="-Pnative" -Djeka.java.distrib=graalvm -Djeka.java.version=25

# Gradle
jeka.program.build.native=gradle: wrapNative appModule=app -Djeka.java.distrib=graalvm -Djeka.java.version=25
```

## Use a Custom Build Command

For other build tools or custom requirements, you can create a custom KBean to handle the build process:

```properties
jeka.program.build=custom: build
jeka.program.build.native=custom: buildNative
```

```java
import dev.jeka.core.api.file.JkPathTree;
import dev.jeka.core.api.system.JkLocator;
import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.api.system.JkProcess;
import dev.jeka.core.tool.JkDoc;
import dev.jeka.core.tool.KBean;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

class Custom extends KBean {

    @JkDoc("Build application and copy result to jeka-output")
    public void build() {
        gradle("clean assemble");
        copyToJekaOutput();
    }

    @JkDoc("Build native application")
    public void buildNative() {
        gradle("clean nativeCompile");
        copyToJekaOutput();
    }

    private void gradle(String gradleArguments) {
        JkLog.info("Executing gradlew " + gradleArguments);
        String distrib = getRunbase().getProperties().get("jeka.java.distrib", "graalvm");
        String javaVersion = getRunbase().getProperties().get("jeka.java.version", "21");
        String distribFolder = distrib + "-" + javaVersion;
        Path graalvmHome = JkLocator.getCacheDir().resolve("jdks").resolve(distribFolder);
        String newPath = graalvmHome.resolve("bin") + File.pathSeparator + System.getenv("PATH");
        JkProcess.ofWinOrUx("gradlew.bat", "./gradlew")
                .addParamsAsCmdLine(gradleArguments)
                .setWorkingDir(getBaseDir())
                .addEnv("JAVA_HOME", graalvmHome.toString())
                .addEnv("GRAALVM_HOME", graalvmHome.toString())
                .addEnv("PATH", newPath)
                .setInheritIO(true)
                .exec();
    }

    private void copyToJekaOutput() {
        JkPathTree.of(getBaseDir().resolve("build/libs"))
                .andMatching("*.jar")
                .copyTo(getBaseDir().resolve(JkLocator.OUTPUT_PATH),
                        StandardCopyOption.REPLACE_EXISTING);
        Path nativeDir = getBaseDir().resolve("build/native/nativeCompile");
        if (Files.exists(nativeDir)) {
            JkPathTree.of(nativeDir).copyTo(getBaseDir().resolve(JkLocator.OUTPUT_PATH),
                        StandardCopyOption.REPLACE_EXISTING);
        }
    }
}
```
