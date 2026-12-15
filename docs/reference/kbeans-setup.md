---
description: "The setup KBean: edits global properties, imports the installed JDKs and Maven settings, adds command shorthands and updates the JeKa scripts, from any directory."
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
JeKa first asks for an extra folder to explore, one level deep (pass `dir=/opt/jdks` to skip the question), then
looks in:

- the usual install folders: `/Library/Java/JavaVirtualMachines` and `~/Library/Java/JavaVirtualMachines` on macOS,
  `/usr/lib/jvm`, `/usr/java` and `/opt` on Linux, the vendor folders of `C:\Program Files` on Windows;
- the folders of SDKMAN, asdf, mise and jabba, and `~/.jdks` (the JDKs downloaded by IntelliJ);
- `JAVA_HOME`;
- the JDK table of IntelliJ IDEA, Ultimate and Community (its most recent version), which also lists the JDKs added by hand.

Only folders with `bin/java` and `bin/javac` are taken: a JRE is skipped. The JDKs that JeKa downloaded itself, in
the `cache/jdks` folder of the current JeKa user home (`JEKA_USER_HOME`, `~/.jeka` by default), are not listed. A
`dir=` folder that does not exist is skipped, with the warning `Folder ... not found: ignored.`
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
- The JDKs listed under `already configured` are replacement candidates. In the example, the configured
  `/opt/jdk-21` is not among the JDKs found, so `2` takes Corretto 21 and asks to replace `/opt/jdk-21`.
- Choosing another JDK for a configured version shows the old and the new path and asks `Replace? (y/N)`.

Only the `jeka.jdk.<version>` lines are added or replaced: the rest of *global.properties* is kept.

Without an interactive terminal (CI, redirection), JeKa lists the JDKs and writes nothing, unless the selection is
given as an option:
```shell
jeka setup: importJdks select=all          # or all=true
jeka setup: importJdks select=1,2b dir=/opt/jdks
```
A configured version is never replaced without an interactive terminal.

## Import Maven Settings

Declare the repositories of Maven's *settings.xml* in *global.properties*, as
[named repositories](properties.md#repositories) (`jeka.repos.<name>`), and set `jeka.repos.download`:
```shell
jeka setup: importMavenSettings
```
JeKa reads *~/.m2/settings.xml* and the global settings of the Maven installation (`MAVEN_HOME`, `M2_HOME`, or the
`mvn` of the `PATH`), the user settings winning, as with Maven. Pass `file=/path/to/settings.xml` to read another
file: only that file is read, without the global settings of the Maven installation.

It lists:

- the mirrors, the one mirroring everything (`mirrorOf=*`) first;
- the repositories and plugin repositories of the active profiles (`activeProfiles`, and `activeByDefault`);
- the credentials of each, from the `server` with the same id: username, password and the HTTP headers of
  `configuration/httpHeaders`. A `passphrase` is not imported: JeKa repositories have no private key setting.

```text
Repositories found in /Users/me/.m2/settings.xml:
  1  [ ] company-nexus  mirror of *         https://nexus.mycompany.com/repository/maven-public  credentials: server 'company-nexus'
  2  [ ] snapshots      profile 'dev'       https://nexus.mycompany.com/repository/snapshots     credentials: same as 1
  3  [x] partner        already configured  https://repo.partner.com/maven2

Import all of them? [Y]es / [n]o / [c]hoose:
```

`[x]` marks a repository whose name is already set in *global.properties* (`jeka.repos.partner=...` here). For
these rows, `already configured` replaces the source (`mirror of *`, `profile 'dev'`), and the URL shown is the one of
*settings.xml*, even when it differs from the configured one: the two values are compared only when you select the
row (see `Replace? (y/N)` below).

- **Enter** (or `y`) imports every repository not configured yet, `n` changes nothing, `c` asks for a selection:
  `all`, `none`, or numbers such as `1,2`.
- A mirror of `*` replaces every repository in Maven: when it is imported, it is the only download repository, and
  the other repositories are not imported. Mirrors of other patterns (`external:*`, lists) are listed with their
  pattern: you choose.
- JeKa has no mirror rules: a mirror of another pattern becomes one more download repository, at its place in the
  list (mirrors come first). Its `mirrorOf` pattern is not applied.
- `jeka.repos.download` lists the imported repositories, and those already configured, in the order of the list.
- Replacing a configured repository, or an existing `jeka.repos.download`, shows the old and the new value and asks
  `Replace? (y/N)`.

Only `jeka.repos.*` lines are added or replaced: the rest of *global.properties* is kept. The Maven ids become the
repository names, with `-` for the characters a name can't hold (`.`...).

!!! warning "The `jeka` launcher can't download JeKa from a repository name"
    The `jeka` script uses the first entry of `jeka.repos.download` as a URL when it downloads the JeKa version of a
    project (`curl: (6) Could not resolve host: company-nexus`), and doesn't use the credentials of the named
    repository. After the import, set the URL for it in *global.properties*:
    ```properties
    jeka.distrib.repo=https://nexus.mycompany.com/repository/maven-public
    ```
    This is a [known bug](https://github.com/jeka-dev/jeka/blob/master/KNOWN_BUGS.md). See
    [Get JeKa from a Company Location](../how-to/network-ci.md#get-jeka-from-a-company-location).

### Credentials

Passwords are never written to *global.properties*, nor printed. Each credential becomes a reference to an environment
variable:

```properties title="global.properties"
jeka.repos.company-nexus=https://nexus.mycompany.com/repository/maven-public
jeka.repos.company-nexus.username=${NEXUS_MYCOMPANY_USERNAME}
jeka.repos.company-nexus.password=${NEXUS_MYCOMPANY_PASSWORD}
jeka.repos.gitlab=https://gitlab.com/api/v4/projects/1234/packages/maven
jeka.repos.gitlab.headers.Private-Token=${GITLAB_PRIVATE_TOKEN}
jeka.repos.download=company-nexus
```

- The variables are named after the host of the repository (`NEXUS_MYCOMPANY`), or after the server id when the
  value is shared by repositories of several hosts. They end with `_USERNAME` or `_PASSWORD`. For an HTTP header,
  the host is followed by the header name, then `_TOKEN` unless the name already ends with `TOKEN`, `SECRET` or
  `PASSWORD`: `Private-Token` on `gitlab.com` gives `GITLAB_PRIVATE_TOKEN`. JeKa masks the values of passwords and
  headers in the property listings, such as `--inspect`.
- A value shared by several servers gets one variable, so that the secret is defined in one place.
- A value written `${env.X}` in *settings.xml* is kept as `${X}`, without a new variable: JeKa doesn't print it in
  the list below, but `X` must be defined as well.
- A password encrypted with Maven's master password (`{...}`) is not decrypted: JeKa writes the reference and
  tells you to set the value by hand.

At the end, JeKa prints the `export` lines (`setx` on Windows) defining the variables, without their values. Put
them in your shell profile or a password manager. The
[`jeka.local.properties`](../concepts/properties.md#local-values-jekalocalproperties) of a build works too, for the
commands run in that build: write the lines there without `export` and quotes (`NEXUS_MYCOMPANY_PASSWORD=...`).
It then asks `Copy the variable definitions, with their values, to the clipboard? (y/N)`: on `y`, the lines with the
real values are copied to the clipboard, ready to paste, and are never printed nor written to a file. Clipboard
managers often keep a history: clear it once pasted. Without a clipboard (`pbcopy`, `wl-copy`, `xclip`, `xsel`,
`clip` or a display), JeKa says so.

!!! warning "Define the variables before your next `jeka` command"
    Until every variable is defined, each `jeka` command that runs a KBean fails (`jeka --version` still works), from
    any directory and even when it doesn't use the repository:
    ```text
    ERROR: Property 'jeka.repos.company-nexus.username' references '${NEXUS_MYCOMPANY_USERNAME}' which is not defined.
    ```
    This includes `setup:` itself: admin KBeans don't read `jeka.local.properties`, so define the variables in the
    environment (shell profile), or remove the lines from *global.properties*. When a value is in the environment
    only, `jeka --inspect` fails on it with the same error, while the other commands work: this is a
    [known bug](https://github.com/jeka-dev/jeka/blob/master/KNOWN_BUGS.md).

### Without a Terminal

Without an interactive terminal (CI, redirection), JeKa lists the repositories and writes nothing, unless the
selection is given as an option. Configured repositories are then never replaced:
```shell
jeka setup: importMavenSettings all=true          # or select=all
jeka setup: importMavenSettings select=1,2 file=ci-settings.xml
```

## Add a Command Shorthand

```shell
jeka setup: addShorthand content="build=project: pack sonarqube: run"
```
This adds `jeka.cmd.build=project: pack sonarqube: run` to *global.properties*. You can now run `jeka ::build` in any project.
See [Command shorthands](properties.md#command-shorthands).

When the shorthand already exists, JeKa shows its current value and asks `Do you want to update ? [y/N]`. Without an
interactive terminal, the shorthand is kept.

!!! warning "Updating a shorthand leaves the old line"
    On `y`, JeKa adds a new `jeka.cmd.<name>` line but doesn't remove the old one. The shorthand works, because the
    last line wins, but the old lines pile up: remove them by hand (`jeka setup: editGlobalProps`). This is a
    [known bug](https://github.com/jeka-dev/jeka/blob/master/KNOWN_BUGS.md).

## Update Shell Scripts

Add or update the `jeka` and `jeka.ps1` scripts in the current directory, so the project can be built without installing JeKa:
```shell
jeka setup: updateLocalScripts
```
This only copies the two scripts, without printing anything. To download and run JeKa, the scripts also need the
version in the project's *jeka.properties* (`base: scaffold` and `project: scaffold` write it):
```properties title="jeka.properties"
jeka.version=0.11.81
```
Use the version the project must be built with: the one printed by `jeka --version`, or the latest release, listed
on [Maven Central](https://central.sonatype.com/artifact/dev.jeka/jeka-core/versions). Without it, `./jeka` fails
with `Cannot find Jeka jar file`.

## Summary

<!-- body-autogen-doc -->


