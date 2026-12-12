---
description: "Common errors when building with JeKa, with their cause and fix."
---

# Troubleshooting

Run the failing command again with `--stacktrace` (`-st`) or `--verbose` (`-v`) for details. Known bugs are listed in
[KNOWN_BUGS.md](https://github.com/jeka-dev/jeka/blob/master/KNOWN_BUGS.md).

## UnsupportedClassVersionError When Running the JAR

The JAR is compiled for the JDK set in `jeka.java.version` (25 in the scaffold). `runJar` uses that JDK; to run the
JAR yourself with `java -jar jeka-output/<directory-name>.jar`, use that JDK or a newer one, or lower
`jeka.java.version` and run `jeka base: pack` again (see [Change Java Version](../quick-start.md#change-java-version)): the JAR
already built stays compiled for the former version. Otherwise `java` fails, here with Java 21 on the `PATH`:
```
Error: LinkageError occurred while loading main class app.App
	java.lang.UnsupportedClassVersionError: app/App has been compiled by a more recent version of the Java Runtime (class file version 69.0), this version of the Java Runtime only recognizes class file versions up to 65.0
```
The cause is on the second line: class file version 69 is Java 25, 65 is Java 21.

`runJar` logs a line like `start-program >java -Dhttp.nonProxyHosts=... -jar .../myapp.jar`. The `java` there is
the `bin/java` of that JDK, not the `java` on your `PATH`: run `jeka -v base: runJar` to see its full path on the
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
