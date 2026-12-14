---
description: "Every standard property of JeKa, the command shorthands, the repository properties, and the properties that set KBean fields."
---

# Properties

Every property JeKa reads. Where properties are read from, and which value wins, is explained in
[Properties and Their Resolution](../concepts/properties.md).

## Property Files

| File | Location | Precedence |
|---|---|---|
| `jeka.local.properties` | Root of the build, next to the topmost `jeka.properties`. Not committed. | Wins over every `jeka.properties`; loses to `-D` options and environment variables. |
| `jeka.properties` | Each base directory, inherited by sub-directories. | The nearest file wins. |
| `global.properties` | `~/.jeka`, or `JEKA_USER_HOME`. | Lowest. |

See [Local Values](../concepts/properties.md#local-values-jekalocalproperties) for `jeka.local.properties`.

## Standard Properties

| Property | Default | Description |
|---|---|---|
| `jeka.version` | The installed JeKa | JeKa version running the directory, downloaded if needed. `.` forces the installed one. |
| `jeka.distrib.repo` | First of `jeka.repos.download` | Repository to download the JeKa distribution from. |
| `jeka.distrib.location` | | Folder of a JeKa distribution to use. `jeka.version` is then ignored. |
| `jeka.distrib.sha256` | | SHA-256 checksum that the downloaded distribution zip (`jeka-core-<version>-distrib.zip`) must have, or it is refused. Checked on download only. Change it along with `jeka.version`. |
| `jeka.java.version` | `JAVA_HOME`, else 21 | JDK version running JeKa and compiling `jeka-src`; projects target it too, unless `@project.javaVersion` is set. 21 or higher. See [JDK Selection](../concepts/properties.md#jdk-selection). |
| `jeka.java.distrib` | `temurin` | JDK distribution to download. Checked against the checksum that [foojay](https://foojay.io) publishes for `temurin`, `zulu` and `liberica`; others, such as `corretto` and `graalvm`, are downloaded without this check. |
| `jeka.jdk.<version>` | | Location of a JDK, used instead of downloading it, and to compile projects targeting another version than the one running JeKa. `JkProject.of()` in code reads it from the command line, the environment and `global.properties` only. It takes precedence over `jeka.java.distrib`: a project setting `jeka.java.distrib=graalvm` gets this JDK, without `native-image`, when it points to another distribution. |
| `jeka.kotlin.version` | | Kotlin version compiling `jeka-src` and Kotlin sources. |
| `jeka.classpath` | | Space-separated coordinates or paths (relative to the base directory) added to the classpath of `jeka-src`: plugins, libraries. |
| `jeka.kbean.default` | | Name or class name of the [default KBean](kbeans.md#default-kbean). |
| `jeka.child-bases` | | Comma-separated child bases of a multi-module build, `*` for all. Usually `_jeka.child-bases`. See [Multi-Module Builds](../how-to/multi-module.md). |
| `jeka.parallel` | `false` | `true`, or a number of threads: runs the child bases of a multi-module build in parallel, as `--parallel`. A number sets the threads, otherwise one per processor. See [Run the Modules in Parallel](../how-to/multi-module.md#run-the-modules-in-parallel). |
| `jeka.test.skip` | `false` | Skips the tests. |
| `jeka.dep.offline` | `false` | Resolves dependencies from the cache only. |
| `jeka.dep.updatePolicy` | `daily` | How often snapshots and dynamic versions are checked: `always`, `daily`, `never` or `interval:<minutes>`. `always` is `mvn -U`. |
| `jeka.repos.download` | `mavenCentral` | Repositories to download dependencies from. See [Repositories](#repositories). |
| `jeka.repos.publish` | | Repository to publish to. See [Repositories](#repositories). |
| `jeka.program.build` | See [source-runnable](../how-to/source-runnable.md#make-a-jeka-project-runnable) | Command building the application when it is run or installed from source. |
| `jeka.program.build.native` | | The same, for a native executable. |
| `jeka.program.build.bundle` | | The same, for a desktop bundle. |
| `jeka.program.bundle.dist` | | Location of the bundle built by `jeka.program.build.bundle`. |
| `jeka.app.url.trusted` | | Space-separated Git URL prefixes to trust. Read from `global.properties` only (or the `JEKA_APP_URL_TRUSTED` environment variable, by the launcher). See [Trust a Repository](../tutorials/source-runnable-apps.md#trust-a-repository). |
| `jeka.gpg.secret-key`, `jeka.gpg.passphrase` | | Armored GPG secret key and its passphrase, to sign published artifacts. Also read from `JEKA_GPG_SECRET_KEY` and `JEKA_GPG_PASSPHRASE`. |
| `jeka.cmd.<name>` | | A [command shorthand](#command-shorthands). |

JeKa also provides these properties, to use in other values (`${jeka.platform.os}`):

| Property | Values |
|---|---|
| `jeka.platform.os` | `linux`, `windows` or `mac` |
| `jeka.platform.arch` | The architecture of the machine, such as `x86 64-bit` or `AArch64 64-bit` |
| `maven.classifier.os` | `linux`, `windows` or `osx`, as Maven classifiers name them |
| `maven.classifier.arch` | `aarch_64`, `x86_64` or `x86` |

## Command Shorthands

* `jeka.cmd.xxx=` defines an alias that can be substituted for its value in the command line using the `::` symbol.
    Example: `jeka.cmd.myBuild=project: pack sonarqube: run` allows you to simply execute `jeka ::myBuild`.
    Single or double quotes group words into one argument, and are removed: `jeka.cmd.hi=-p "Hello World"` passes `Hello World` to the program.

*  `jeka.cmd._append=` will append the argument to every Jeka execution command.
   Example: `jeka.cmd._append=-cp=dev.jeka:springboot-plugin` will add springboot plugin to Jeka classpath for each execution.
   This property can be split when the argument line becomes too long. In fact, every property starting with `jeka.cmd._append` will 
   be taken in account to assemble the extra command line arguments. For example, we can define `jeka.cmd._append.0=`, `jeka.cmd._append.1=`, and so on.

Shorthands let many projects build with properties only, without build code.

## Repositories

The repositories used to download and publish artifacts can be defined using _properties_.
The download repositories are set using the `jeka.repos.download` property, while the publish repository is defined using `jeka.repos.publish`.

Use the [JkRepoProperties class](https://github.com/jeka-dev/jeka/blob/master/core/src/main/java/dev/jeka/core/api/depmanagement/JkRepoProperties.java)
to get the repositories defined by _properties_.

!!! Note
    By default, when no repository is configured, artifacts are downloaded from the _Maven Central_ repo.

Using a single repo
```properties
jeka.repos.download=https://my.company/repo
```

Using multiple repos
```properties
jeka.repos.download=https://my.company/repo1, file://path/to/a/local/repo 
```

Using a single repo with credentials
```properties
jeka.repos.download=https://my.company/repo
jeka.repos.download.username=myUsername
jeka.repos.download.password=myPassword
```
Don't commit credentials: put them in an environment variable, referenced as `${MY_REPO_PASSWORD}`, in
`global.properties`, or in the
[`jeka.local.properties`](../concepts/properties.md#local-values-jekalocalproperties) of the build.

Specifying HTTP headers to include in each request towards the repo
```properties
jeka.repos.download.headers.my-header-name=myHeaderValue
jeka.repos.download.headers.another-header-name=anotherHeaderValue
```

Same for the publish repo
```properties
jeka.repos.publish=https://my.company/myrepo
jeka.repos.publish.username=myUsername
jeka.repos.publish.password=myPassword
jeka.repos.publish.headers.Authorization=Bearer XHrU8hHKJHJ454==67g
```

Publishing options, for any publish repo (default: off)
```properties
# Publish snapshots with timestamped file names, as Maven does, instead of overwriting the same files
jeka.repos.publish.unique-snapshot=true
# Upload a checksum file next to each published file: any of md5, sha1, sha256, sha512
jeka.repos.publish.checksums=md5, sha1
```
Use `unique-snapshot` when the repository refuses to overwrite files (HTTP 409 on the second snapshot publication).

For convenience, we can define multiple repositories and reference them using aliases:
```properties
jeka.repos.myRepo1=https://my.company/repo
jeka.repos.myRepo1.username=myUsername
jeka.repos.myRepo1.password=myPassword

jeka.repos.myRepo2=https://my.company/repo2
jeka.repos.myRepo2.username=myUsername2
jeka.repos.myRepo2.password=myPassword2

jeka.repos.download=myRepo1, myRepo2
jeka.repos.publish=myRepo2
```
When the publish repo is an alias, its options are read from the alias: `jeka.repos.myRepo2.unique-snapshot`,
`jeka.repos.myRepo2.checksums`.

To declare the repositories, mirrors and credentials of your Maven *settings.xml* as named repositories in
*global.properties*, run `jeka setup: importMavenSettings`: credentials become references to environment variables.
See [Import Maven Settings](kbeans-setup.md#import-maven-settings).

Aliases are predefined for _Maven Central_ and JeKa GitHub Repos:
```properties
jeka.repos.download=https://my.company/repo1, mavenCentral, jekaGithub
jeka.repos.jekaGithub.username=myGithubAccountName
jeka.repos.jekaGithub.password=myGithubPersonalAccessToken
```

## KBean Field Value Injection

If a property is named as `@xxx.yyyyy` then Jeka will inject its value 
in field `yyyyy` of KBean `xxx`. If no such KBean or field exists, JeKa displays a warning, or fails when running with the `--strict` option.

Examples:
```properties
@springboot.exposedPorts=8081
@project.test.skip=true
```

The same field can be set from the command line, either as a system property or scoped to the KBean:
```shell
jeka project: test -D@project.test.skip=true
jeka project: test test.skip=true
```

!!! note
    In multi-module projects, these two forms differ: with `-D@project.test.skip=true`, the value is injected in every module.
    With `test.skip=true`, the value is injected only in the root module.

For map-like fields, set with `@<kbean>.<field>.<key>=`, see [Multi-Value Fields](kbeans.md#multi-value-fields).
