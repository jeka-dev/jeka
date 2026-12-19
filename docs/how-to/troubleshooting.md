---
description: "Common errors when building with JeKa, with their cause and fix."
---

# Troubleshooting

Common errors, with their cause and fix. For any error, run the command again with `--stacktrace` (`-st`) or
`--verbose` (`-v`), and check `jeka --inspect` for the versions, properties and classpath in use. Known bugs are listed
in [KNOWN_BUGS.md](https://github.com/jeka-dev/jeka/blob/master/KNOWN_BUGS.md).

## Unmatched argument at index 0

```text
ERROR: Unmatched argument at index 0: 'hello'
```

A method or field given without KBean name goes to the default KBean, which doesn't have it. Name the KBean
(`jeka script: hello`), or set the default KBean with `jeka.kbean.default=script` in `jeka.properties`. The same error
comes when a field is placed after another KBean: in `jeka project: pack maven: publish javaVersion=21`,
`javaVersion` is looked for in `maven`. See [Default KBean](../concepts/index.md#default-kbean).

A field newer than the JeKa version your project pins gives this error too: see
[A Property or Field Is Ignored](#a-property-or-field-is-ignored).

## No KBean named 'myPlugin' found in classpath

```text
ERROR: No KBean named 'myPlugin' found in classpath (from cmd line). Check the jeka.classpath property, and that plugin jars list their KBeans in META-INF/jeka-kbeans.
```

The command line names a KBean that no class of `jeka-src` nor jar of the classpath provides. Check the spelling with
`jeka --doc`, the `jeka.classpath` property, and that the plugin jar lists its KBeans in `META-INF/jeka-kbeans` (see
[Declare the KBeans of a Plugin](write-kbean.md#declare-the-kbeans-of-a-plugin)).

## A Property or Field Is Ignored

JeKa logs a warning when a `@<kbean>.<field>` property names no existing KBean or field: check the spelling with
`jeka <kbean>: --doc`. Run with `--strict` to make it an error. If the value is right but not used, another source
may win: see [Which Value Wins](../concepts/kbean-lifecycle.md#which-value-wins).

A field described in these docs, but reported as not matching any field, may be newer than the JeKa your project runs:
`jeka.version` in `jeka.properties` pins it, whichever `jeka` you call. Raise `jeka.version`, or try the installed
JeKa with `jeka -Djeka.version=. <your command>`. If that JeKa is not a released version (`jeka --version` prints a
`-SNAPSHOT`), pin the `dev.jeka:` plugins of `jeka.classpath` to a released version, as
`dev.jeka:jacoco-plugin:0.11.79`: without a version, they take the one of JeKa, which Maven Central doesn't have.

## Git Versioning Needs a Git Repository with at Least One Commit

```text
ERROR: Git versioning needs a Git repository with at least one commit in <dir>. Commit, or disable Git versioning.
```

Git versioning (`gitVersioning.enable=true`) needs a Git repository with at least one commit. Run `git init` and commit,
or disable it. See [Versioning with Git](versioning.md).

## The Program Run by -p Is Not Up to Date

`jeka -p` runs the program already in `jeka-output`, without building it again. After changing the code, add `-c`:
`jeka -c -p`.

## UnsupportedClassVersionError When Running the JAR

The JAR is compiled for the JDK set in `jeka.java.version` (25 in the scaffold). `runJar` uses that JDK; to run the
JAR yourself with `java -jar jeka-output/<directory-name>.jar`, use that JDK or a newer one, or lower
`jeka.java.version` and build the JAR again (see [JDK Selection](../concepts/properties.md#jdk-selection)): the JAR
already built stays compiled for the former version. Otherwise `java` fails, here with Java 21 on the `PATH`:
```
Error: LinkageError occurred while loading main class app.App
	java.lang.UnsupportedClassVersionError: app/App has been compiled by a more recent version of the Java Runtime (class file version 69.0), this version of the Java Runtime only recognizes class file versions up to 65.0
```
The cause is on the second line: class file version 69 is Java 25, 65 is Java 21.

`runJar` logs a line like `start-program >java -Dhttp.nonProxyHosts=... -jar .../myapp.jar`. The `java` there is
the `bin/java` of that JDK, not the `java` on your `PATH`: run `jeka -v jekasrc: runJar` to see its full path on the
`command path` line. The `-D` options are the proxy settings of the JVM running JeKa, which JeKa passes on to the
program; you didn't set them.

JeKa may have downloaded that JDK itself: `jeka --inspect` shows where it is, on the `Java Home` line.
Run its `bin/java` directly:
```bash
jeka --inspect | grep 'Java Home'    # e.g. Java Home          : /Users/me/.jeka/cache/jdks/temurin-25
/Users/me/.jeka/cache/jdks/temurin-25/bin/java -jar jeka-output/<directory-name>.jar
```
Or in one line, without copying the path:
```bash
"$(jeka --inspect | grep 'Java Home' | sed 's/.*: //')/bin/java" -jar jeka-output/<directory-name>.jar
```
In PowerShell, on Windows:
```powershell
$javaHome = (jeka --inspect | Select-String 'Java Home').Line -replace '^.*?: ', ''
& "$javaHome\bin\java" -jar jeka-output\<directory-name>.jar
```

## OutputDirectoryProvider not available (JUnit Platform)

```text
OutputDirectoryProvider not available; probably due to unaligned versions of the junit-platform-engine and junit-platform-launcher jars on the classpath/module path.
```

The JUnit artifacts on the test classpath have mismatched versions. Import the JUnit BOM, which aligns them:

```ini title="jeka.project.deps"
[version]
org.junit:junit-bom:6.1.3@pom

[test]
org.junit.jupiter:junit-jupiter
```
