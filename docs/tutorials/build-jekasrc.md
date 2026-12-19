---
description: "Learn jeka-src mode: an application with all its code in jeka-src, tested, packaged as a JAR and run, without a src/main/java layout."
---

# Build in jeka-src Mode

In this tutorial, you build an application in *jeka-src mode*: all the code, production and tests, lives in `jeka-src`,
and dependencies are declared in the code. It sits between a script and a [Maven-like project](build-projects.md), and
suits small applications, command-line tools and JeKa plugins. It takes about 15 minutes.

You need the `jeka` command: see [Installation](../installation.md). [Write and Run Java Scripts](basics.md) introduces
`jeka-src` and `@JkDep`, used here.

## Create the Application

In an empty directory:

```bash
mkdir mytool && cd mytool
jeka jekasrc: scaffold scaffold.kind=APP
```

```text
.
├── jeka-src
│   ├── app
│   │   └── App.java         <- Production code
│   └── _dev                 <- Development code: tests and build, never in the JAR
│       ├── test
│       │   └── MyTest.java
│       └── Custom.java
├── jeka.properties          <- JeKa and JDK versions; 'jekasrc' is the default KBean
├── jeka, jeka.ps1           <- Launcher scripts
├── AGENTS.md                <- Build commands and conventions, for coding agents and humans
├── README.md                <- Points to AGENTS.md
└── .gitignore               <- Ignores jeka-output and .jeka-work, the work folder of JeKa
```

`jeka.properties` pins the JeKa version: the first command downloads it if needed, whichever `jeka` you call.

Production code goes in any package of `jeka-src`, here `app`. The `_dev` package holds what the application doesn't
ship: tests, build code, and their dependencies.

```java title="jeka-src/app/App.java"
package app;

import com.github.lalyos.jfiglet.FigletFont;
import dev.jeka.core.tool.JkDep;

// Declare here, production dependencies

@JkDep("com.github.lalyos:jfiglet:0.0.9")
public class App {

    public static void main(String[] args) throws Exception {
        System.out.println(FigletFont.convertOneLine("Hello JeKa"));
    }

}
```

`@JkDep` on a production class declares a production dependency: here JFiglet, which draws ASCII-art text.

## Test, Package and Run

The generated `jeka.properties` makes `jekasrc` the default KBean: `jeka test` would do. This tutorial writes `jekasrc:` so
that commands work everywhere.

```bash
jeka jekasrc: test
```

```text
      ALL TESTS PASSED: Test Found: 1, Run: 1, Fail: 0, Success: 1, Skipped: 0, Aborted: 0
```

```bash
jeka jekasrc: pack
```

`pack` creates a fat JAR, `jeka-output/mytool.jar`, named after the directory and including JFiglet. It doesn't run the
tests: `jeka jekasrc: build` runs `test`, then `pack`.

```bash
jeka jekasrc: runJar
```

```text
  _   _      _ _             _      _  __
 | | | | ___| | | ___       | | ___| |/ /__ _
 | |_| |/ _ \ | |/ _ \   _  | |/ _ \ ' // _` |
 |  _  |  __/ | | (_) | | |_| |  __/ . \ (_| |
 |_| |_|\___|_|_|\___/   \___/ \___|_|\_\__,_|
```

## Add Code and a Test

Add a class that builds the greeting from the program arguments, and call it from `App` (highlighted line):

```java title="jeka-src/app/Greeter.java"
package app;

public class Greeter {

    public static String greet(String[] args) {
        return "Hello " + (args.length == 0 ? "JeKa" : String.join(" ", args));
    }
}
```

```java title="jeka-src/app/App.java" hl_lines="12"
package app;

import com.github.lalyos.jfiglet.FigletFont;
import dev.jeka.core.tool.JkDep;

// Declare here, production dependencies

@JkDep("com.github.lalyos:jfiglet:0.0.9")
public class App {

    public static void main(String[] args) throws Exception {
        System.out.println(FigletFont.convertOneLine(Greeter.greet(args)));
    }

}
```

Test it with AssertJ. A test library is a development dependency: declare it on a class of `_dev`, next to JUnit, by
adding the highlighted line:

```java title="jeka-src/_dev/Custom.java" hl_lines="11"
package _dev;

import dev.jeka.core.tool.KBean;
import dev.jeka.core.tool.JkDep;
import dev.jeka.core.tool.JkPostInit;
import dev.jeka.core.tool.builtins.jekasrc.JekasrcKBean;

// Declare non-prod dependencies here (build, tests, compile-only deps)
@JkDep("org.junit.jupiter:junit-jupiter")
@JkDep("org.junit:junit-bom:6.1.3@pom")
@JkDep("org.assertj:assertj-core:3.27.3")
class Custom extends KBean {

    @JkPostInit(required = true)
    private void postInit(JekasrcKBean jekasrcKBean) {
        // configure jekasrcKBean here
    }

}
```

Tests go in the `_dev.test` package:

```java title="jeka-src/_dev/test/GreeterTest.java"
package _dev.test;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class GreeterTest {

    @Test
    void greetsWithArguments() {
        assertThat(app.Greeter.greet(new String[] {"Ana"})).isEqualTo("Hello Ana");
    }
}
```

```bash
jeka jekasrc: build
```

```text
      ALL TESTS PASSED: Test Found: 2, Run: 2, Fail: 0, Success: 2, Skipped: 0, Aborted: 0
```

The JAR contains `app` and JFiglet, but neither `_dev` nor JUnit and AssertJ.

## Run the Program

`-p` runs the built program, passing it the arguments that follow. The launcher runs the JAR without starting JeKa,
and builds it first if it is missing, with `pack`, so without running the tests:

```bash
jeka -p Ana Bob
```

```text
  _   _      _ _            _                  ____        _
 | | | | ___| | | ___      / \   _ __   __ _  | __ )  ___ | |__
 | |_| |/ _ \ | |/ _ \    / _ \ | '_ \ / _` | |  _ \ / _ \| '_ \
 |  _  |  __/ | | (_) |  / ___ \| | | | (_| | | |_) | (_) | |_) |
 |_| |_|\___|_|_|\___/  /_/   \_\_| |_|\__,_| |____/ \___/|_.__/
```

`-p` doesn't rebuild a JAR that exists: after changing the code, add `-c` to clean and rebuild, as `jeka -c -p Ana`.

## Work in the IDE

```bash
jeka intellij: sync
```

It writes `.idea/mytool.iml`, and `.idea/modules.xml` if missing: open the directory in IntelliJ. The scaffolded
`.gitignore` doesn't ignore `.idea`: add it if you don't commit IDE files. Run it again after changing a `@JkDep`. The
[JeKa plugin for IntelliJ](https://plugins.jetbrains.com/plugin/24505-jeka) does it for you. See
[IDE Setup](../how-to/ide.md).

IntelliJ shows `jeka-src` as a test source folder, even for the production code of `app`. This is expected: JeKa, not
IntelliJ, decides what goes in the JAR.

## Next Steps

`jeka jekasrc: --doc` lists the other methods of the `jekasrc` KBean, such as `info` and `depTree`. See the
[jekasrc KBean reference](../reference/kbeans-jekasrc.md). Then:

- [Docker and Native Images](../how-to/docker-native.md): `jeka docker: build`, `jeka native: compile`.
- [Package and Publish](../how-to/publish.md#publish-a-library-built-in-jeka-src-mode): build and publish a library.
- [Write a KBean or a Plugin](../how-to/write-kbean.md): jeka-src mode is the simplest way to develop a plugin.
- [Run Applications from Git](source-runnable-apps.md): others can run your application from its repository.
- [Dependencies and Repositories](../how-to/dependencies.md): local JARs, BOMs.
