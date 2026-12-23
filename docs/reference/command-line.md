---
description: "Syntax of the jeka command line, its options, and how to address KBeans, methods and fields."
---

# Command Line

The syntax of the `jeka` command and its options. The principle is explained in
[Core Concepts](../concepts/index.md#command-line).

## Syntax

```text
jeka [options] [<kbean>:] [<method>...] [<field>=<value>...] [<kbean>: ...] [-p <program arguments>]
```

```bash
jeka project: info pack test.fork=false pack.jarType=FAT sonarqube: run
```

- `<kbean>:` names a KBean (see [Names](kbeans.md#names)). The methods and fields after it belong to it, up to the next
  KBean name.
- Methods run in the order given, after all KBeans are initialized.
- `<field>=<value>` sets a field; a dot reaches a nested field (`pack.jarType`). A boolean field alone is set to `true`.
- Methods and fields before any KBean name go to the [default KBean](kbeans.md#default-kbean). A lone `:` goes back
  to it.
- `::<name>` is replaced by the [command shorthand](properties.md#command-shorthands) `jeka.cmd.<name>`.
- `-p` ends the JeKa arguments: those after it go to the program.

## Useful Commands

```bash
jeka --help                # options of the command line
jeka --doc                 # KBeans available here, with their methods and fields
jeka <kbean>: --doc        # methods and fields of one KBean
jeka --doc-plugins         # official plugins (coverage, SonarQube, Spring Boot, Kotlin...)
jeka --llms                # guide for AI agents, offline: how to start, key facts and topics
jeka --llms topics         # what each page of this guide is about
jeka --inspect             # versions, properties, locations, classpath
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
| `--llms [<topic>]` | Display the guide for AI agents shipped with the installation: its summary and the names of its topics, or the page of a topic, as `jeka --llms kbeans-project`. `jeka --llms topics` describes each topic. It is this documentation, for the installed version, and works offline. |
| `--llms-full` | Display the whole guide for AI agents: all the pages of this documentation. |
| `-i`, `--inspect` | Display the runtime setup: versions, properties, locations, classpaths, KBeans. |
| `-c`, `--clean` | Delete the `jeka-output` directory before running. |
| `-cw`, `--clean-work` | Delete the `.jeka-work` directory before running. |
| `-cp`, `--classpath=<COORDINATE\|PATH>` | Add `groupId:artifactId[:version]` coordinates or paths to the classpath (comma-separated). |
| `-p`, `--program` | Run the built program directly when present, without the JeKa engine. The arguments that follow go to the program. |
| `-r`, `--remote=<LOCATION>` | Run in another base directory: a path, a Git URL or an alias. |
| `-u`, `--update` | With `-r`, delete the cached clone of the Git repository and clone it again. |
| `-kb`, `--kbean=<NAME>` | Set the default KBean. |
| `-cb`, `--child-base=<PATH>` | Run only in the given child base of a multi-module project. |
| `--parallel` | Run the child bases of a multi-module project in parallel, each one once the child bases it depends on are done. See `jeka.parallel`. |
| `-sk`, `--skip-compile` | Don't compile `jeka-src`. |
| `-f`, `--force` | Keep running even if the compilation of `jeka-src` fails. |
| `--strict` | Fail if a KBean property set doesn't match an existing field. |
| `-D<key>=<value>` | Set a system property. |
| `-v`, `--verbose` | Log verbose messages. |
| `--debug` | Log at debug level (very verbose). |
| `-q`, `--quiet` | Turn off logs. |
| `-st`, `--stacktrace` | Log stack traces. |
| `-ld`, `--log-duration` | Log task durations. |
| `-ls`, `--log-style=<STYLE>` | Set the log style. |
| `-la`, `--log-animations` | Display animations on the console. |
| `--no-ansi` | Disable ANSI output. |
| `--log-stderr` | Log on stderr instead of stdout. |
