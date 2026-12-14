---
description: "The setup KBean: edits global properties, imports the installed JDKs, adds command shorthands and updates the JeKa scripts, from any directory."
---

# Setup KBean

<!-- header-autogen-doc -->

[`SetupKBean`](https://github.com/jeka-dev/jeka/blob/master/core/src/main/java/dev/jeka/core/tool/builtins/setup/SetupKBean.java) 
is an [admin KBean](../concepts/index.md#admin-kbeans): it can be run from any directory, whether it contains a JeKa project or not.

## Edit Global Properties

Open the *global.properties* file in an editor. It contains [properties](properties.md) shared by all your projects, such as repositories or credentials.
```shell
jeka setup: editGlobalProps
```

Open the JeKa user home directory (`~/.jeka` by default), which contains this file:
```shell
jeka setup: openHomeDir
```

## Import Installed JDKs

Declare the JDKs already installed on your machine in *global.properties*, as `jeka.jdk.<version>=<path>`, so that
JeKa uses them instead of downloading its own:
```shell
jeka setup: importJdks
```
JeKa first asks for an extra folder to explore (pass `dir=/opt/jdks` to skip the question), then looks in:

- the usual install folders: `/Library/Java/JavaVirtualMachines` and `~/Library/Java/JavaVirtualMachines` on macOS,
  `/usr/lib/jvm`, `/usr/java` and `/opt` on Linux, the vendor folders of `C:\Program Files` on Windows;
- the folders of SDKMAN, asdf, mise and jabba, and `~/.jdks` (the JDKs downloaded by IntelliJ);
- `JAVA_HOME`;
- the JDK table of IntelliJ IDEA, Ultimate and Community (its most recent version), which also lists the JDKs added by hand.

Only folders with `bin/java` and `bin/javac` are taken: a JRE is skipped. The JDKs of JeKa's cache are not listed.
The list has one line per major version:
```text
JDKs found:
  1  [ ] 17   Temurin 17.0.13              /Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home
  2  [x] 21   already configured: /opt/jdk-21
              Corretto 21.0.5              /Users/me/.jdks/corretto-21
  3  [ ] 25   a) Temurin 25.0.1 (default)  /Users/me/.sdkman/candidates/java/25.0.1-tem
              b) Zulu 25.0.0               /Users/me/.jdks/azul-25

Import which JDKs? (all, none, or numbers such as 1,2b):
```

- `all` imports each version that is not configured yet; `none` changes nothing.
- `2` takes the default JDK of version 2: the configured one if it was found, otherwise the most recent. `2b` takes
  a given JDK. Only one JDK per version can be chosen.
- Choosing another JDK for a configured version shows the old and the new path and asks `Replace? (y/N)`.

Only the `jeka.jdk.<version>` lines are added or replaced: the rest of *global.properties* is kept.

Without an interactive terminal (CI, redirection), JeKa lists the JDKs and writes nothing, unless the selection is
given as an option:
```shell
jeka setup: importJdks select=all          # or all=true
jeka setup: importJdks select=1,2b dir=/opt/jdks
```
A configured version is never replaced without an interactive terminal.

## Add a Command Shorthand

```shell
jeka setup: addShorthand content="build=project: pack sonarqube: run"
```
This adds `jeka.cmd.build=project: pack sonarqube: run` to *global.properties*. You can now run `jeka ::build` in any project.
See [Command shorthands](properties.md#command-shorthands).

## Update Shell Scripts

Add or update the `jeka` and `jeka.ps1` scripts in the current directory, so the project can be built without installing JeKa:
```shell
jeka setup: updateLocalScripts
```

## Summary

<!-- body-autogen-doc -->


