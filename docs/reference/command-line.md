---
description: "Syntax of the jeka command line, its options, and how to address KBeans, methods and fields."
---

# Command Line

See [Core Concepts](../concepts/index.md#command-line) for the principle.

## Syntax

_KBean_ methods can be executed directly from the command line using the syntax:

```shell
jeka <kbeanName>: [methodName...] [attributeName=xxx...]
```

**Example:** 
```shell
jeka project: info pack test.fork=false pack.jarType=FAT sonarqube: run
```

You can call multiple methods and set multiple fields in a single command.

Methods and fields go to the KBean mentioned just before them. Those given before any KBean go to the
[default KBean](kbeans.md#default-kbean). Properties shorten long command lines: see
[Command shorthands](properties.md#command-shorthands).

## Useful Commands

```bash
jeka --help          # Displays help message
jeka --doc           # Displays documentation on available KBeans
jeka --doc-plugins   # Lists official plugins (coverage, SonarQube, Spring Boot, Kotlin...)
jeka --inspect       # Displays details about JeKa setup and properties
jeka base: depTree   # Show dependency tree
```

## Options

Options start with `-` and can be placed anywhere on the command line. `jeka --help` lists them.

| Option | Description |
|---|---|
| `-h`, `--help` | Display the help. |
| `-V`, `--version` | Display the version of JeKa used in this directory. |
| `--doc` | Display the documentation of the default KBean, or of a KBean given as `<kbean>: --doc`. |
| `--doc-md` | Same as `--doc`, as Markdown. |
| `--doc-plugins` | List the official plugins, with their KBean name, Maven coordinate and documentation URL. |
| `-i`, `--inspect` | Display the runtime setup: versions, properties, locations, classpaths, KBeans. |
| `-c`, `--clean` | Delete the `jeka-output` directory before running. |
| `-cw`, `--clean-work` | Delete the `.jeka-work` directory before running. |
| `-cp`, `--classpath=<COORDINATE\|PATH>` | Add `groupId:artifactId[:version]` coordinates or paths to the classpath (comma-separated). |
| `-p`, `--program` | Run the built program directly when present, without the JeKa engine. The arguments that follow go to the program. |
| `-r`, `--remote=<LOCATION>` | Run in another base directory: a path, a Git URL or an alias. |
| `-u`, `--update` | With `-r`, fetch the Git repository again. |
| `-kb`, `--kbean=<NAME>` | Set the default KBean. |
| `-cb`, `--child-base=<PATH>` | Run only in the given child base of a multi-module project. |
| `-sk`, `--skip-compile` | Don't compile `jeka-src`. |
| `-f`, `--force` | Keep running even if the compilation of `jeka-src` fails. |
| `--strict` | Fail if a KBean property set doesn't match an existing field. |
| `-D<key>=<value>` | Set a system property. |
| `-v`, `--verbose` | Log verbose messages. |
| `--debug` | Log at debug level (very verbose). |
| `-q`, `--quiet` | Turn off logs. |
| `-st`, `--stacktrace` | Log stack traces. |
| `-ld`, `--duration` | Log task durations. |
| `-ls`, `--log-style=<STYLE>` | Set the log style. |
| `-la`, `--animations` | Display animations on the console. |
| `--no-ansi` | Disable ANSI output. |
| `--stderr` | Log on stderr instead of stdout. |
