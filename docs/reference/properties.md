---
description: "Every standard property of JeKa, the command shorthands, the repository properties, and the properties that set KBean fields."
---

# Properties

Every property JeKa reads. Where properties are read from, and which value wins, is explained in
[Properties and Their Resolution](../concepts/properties.md).

## Property Files

| File | Location | Precedence |
|---|---|---|
| `jeka.local.properties` | Root of the build, next to the topmost `jeka.properties`. Not committed. Read by the versions after 0.11.81 only. | Wins over every `jeka.properties`; loses to `-D` options and environment variables. |
| `jeka.properties` | Each base directory, inherited by sub-directories. | The nearest file wins. |
| `global.properties` | `~/.jeka`, or `JEKA_USER_HOME`. | Lowest. |

See [Local Values](../concepts/properties.md#local-values-jekalocalproperties) for `jeka.local.properties`.

## Standard Properties

| Property | Default | Description |
|---|---|---|
| `jeka.version` | The installed JeKa | JeKa version running the directory, downloaded if needed. `.` runs the `jeka` installed on your PATH instead: use it with that command, usually as `jeka -Djeka.version=. <methods>`. The `./jeka` script of a project has no installed JeKa to fall back on, and fails with `Cannot find Jeka jar file`: with `./jeka`, use `jeka.distrib.location` instead. |
| `jeka.distrib.repo` | First of `jeka.repos.download` | Repository to download the JeKa distribution from. The launcher downloads it with the credentials of `jeka.repos.download`: `.username` and `.password`, or `.headers.Authorization`. When `jeka.distrib.repo` is not set and the first download repository is an alias, such as `myRepo1`, it uses those of `jeka.repos.myRepo1`. It sends no other header. |
| `jeka.distrib.location` | | Folder of a JeKa distribution to use: the folder that contains `bin/`, or `bin/` itself. `jeka.version` is then ignored. |
| `jeka.distrib.sha256` | | SHA-256 checksum that the downloaded distribution zip (`jeka-core-<version>-distrib.zip`) must have, or it is refused. Checked on download only. Change it along with `jeka.version`. Compute it with `shasum -a 256 jeka-core-<version>-distrib.zip` (`sha256sum` on Linux) on a copy you trust. On a mismatch, the error message shows the actual checksum. |
| `jeka.java.version` | `JAVA_HOME`, else 21 | JDK version running JeKa and compiling `jeka-src`. Projects target the JDK running JeKa, unless `@project.javaVersion` is set: usually this version, but the version of `JEKA_JDK_HOME` when it is set. 21 or higher: with a lower value, the `jeka` script stops with an error (the scripts of 0.11.81 and older print a warning, then JeKa fails with `UnsupportedClassVersionError`). To compile for an older Java, keep 21 or higher and set `@project.javaVersion`. See [JDK Selection](../concepts/properties.md#jdk-selection). |
| `jeka.java.distrib` | `temurin` | JDK distribution to download. Checked against the checksum that [foojay](https://foojay.io) publishes for `temurin`, `zulu` and `liberica`; others, such as `corretto` and `graalvm`, are downloaded without this check. |
| `jeka.jdk.<version>` | | Location of a JDK, used instead of downloading it, and to compile and test projects targeting another version than the one running JeKa. Tests of a project targeting a version below 21 run on the JDK running JeKa, as their launcher needs Java 21: see [JDK Selection](../concepts/properties.md#jdk-selection). `JkProject.of()` in code reads it from the command line, the environment and `global.properties` only. It takes precedence over `jeka.java.distrib`: a project setting `jeka.java.distrib=graalvm` gets this JDK, without `native-image`, when it points to another distribution. |
| `jeka.kotlin.version` | | Kotlin version compiling `jeka-src` and Kotlin sources. |
| `jeka.classpath` | | Space-separated coordinates or paths added to the classpath of `jeka-src`: plugins, libraries. Relative paths resolve against the base directory that runs, also when the value is inherited from a parent `jeka.properties`: in a parent file, prefer coordinates or absolute paths. Paths are not checked: a path to a missing file gives no warning, even with `--verbose`. |
| `jeka.kbean.default` | | Name or class name of the [default KBean](kbeans.md#default-kbean). |
| `jeka.child-bases` | | Comma-separated child bases of a multi-module build, `*` for all. Usually `_jeka.child-bases`. See [Multi-Module Builds](../how-to/multi-module.md). |
| `jeka.root` | `false` | `true` in a `jeka.properties` file: the directory inherits nothing from the `jeka.properties` of its parent directories, and its own `jeka.local.properties` is the one read. Read in that file only. See [Inheritance Between Directories](../concepts/properties.md#inheritance-between-directories). |
| `jeka.parallel` | `false` | `true`, or a number of threads: runs the child bases of a multi-module build in parallel, as `--parallel`. A number sets the threads, otherwise one per processor. See [Run the Modules in Parallel](../how-to/multi-module.md#run-the-modules-in-parallel). |
| `jeka.test.skip` | `false` | Skips the tests: the log shows `Tests Skipped`. |
| `jeka.dep.offline` | `false` | Resolves dependencies from the cache only. Doesn't apply to `file://` repositories, which are still read. |
| `jeka.dep.updatePolicy` | `daily` | How often snapshots and dynamic versions are checked: `always`, `daily`, `never` or `interval:<minutes>`. `always` is `mvn -U`: it also resolves again the classpath JeKa keeps in `.jeka-work`, as in `jeka project: pack -Djeka.dep.updatePolicy=always`. Doesn't apply to `file://` repositories, which are always read in place. |
| `jeka.repos.download` | `mavenCentral` | Repositories to download dependencies from. See [Repositories](#repositories). |
| `jeka.repos.publish` | The JeKa local repository | Repository to publish to. See [Repositories](#repositories). |
| `jeka.program.build` | See [source-runnable](../how-to/source-runnable.md#make-a-jeka-project-runnable) | Command building the application when it is run or installed from source. |
| `jeka.program.build.native` | | The same, for a native executable. |
| `jeka.program.build.bundle` | | The same, for a desktop bundle. |
| `jeka.program.bundle.dist` | | Location of the bundle built by `jeka.program.build.bundle`. |
| `jeka.app.url.trusted` | | Space-separated Git URL prefixes to trust. Read from `global.properties` only (or the `JEKA_APP_URL_TRUSTED` environment variable, by the launcher). See [Trust a Repository](../tutorials/source-runnable-apps.md#trust-a-repository). |
| `jeka.gpg.secret-key`, `jeka.gpg.passphrase` | | Armored GPG secret key and its passphrase, read like other properties: from `-D` options, the environment (`JEKA_GPG_SECRET_KEY`, `JEKA_GPG_PASSPHRASE`) or the property files. Keep them out of Git, in `jeka.local.properties` or `global.properties`. In build code, `JkGpgSigner.ofProperties(getRunbase().getProperties())` reads them the same way; `JkGpgSigner.ofStandardProperties()` reads `-D` options and the environment only. JeKa 0.11.81 and older read them from `-D` options and the environment only. `maven: publish` doesn't sign; to publish to Maven Central, see the [centralportal plugin](https://github.com/jeka-dev/jeka/blob/master/plugins/plugins.centralportal/README.md), which has its own signing fields. |
| `jeka.cmd.<name>` | | A [command shorthand](#command-shorthands). |

Each property can also be given as an environment variable, such as `JEKA_TEST_SKIP=true`, or as a `-D` option: see
[Where Properties Come From](../concepts/properties.md#where-properties-come-from).

Exception: `jeka.version`, `jeka.distrib.location`, `jeka.java.version`, `jeka.java.distrib` and `jeka.jdk.<version>`
are read by the launcher script, which only accepts their exact name in the environment (`jeka.java.version=21`), not
the upper case form (`JEKA_JAVA_VERSION`). With the upper case form, `jeka --inspect` lists the value, but JeKa runs
with the JDK selected without it, and projects compile for that JDK.

The `JEKA_OPTS` environment variable is not a property: the launcher reads it, and passes its options to the JVM running
JeKa, as in `JEKA_OPTS="-Xmx2g -Dmy.prop=value"`. Quotes group words. The versions after 0.12.2 put
`-XX:TieredStopAtLevel=1` before these options, for a faster startup, and from 0.12.5 `-XX:ReservedCodeCacheSize=240m`. `JEKA_OPTS="-XX:TieredStopAtLevel=4"` restores the
standard JIT compilation of the JVM: see [Speed Up Very Large Builds](../how-to/network-ci.md#speed-up-very-large-builds).

The `JEKA_CDS` environment variable, from 0.12.5, is read by the launcher too. `off` starts JeKa without its
[CDS archive](../under-the-hood.md#cds-archive), and `on` creates this archive even when the
distribution has just been downloaded, or is set with `jeka.distrib.location`.

JeKa also provides these properties, to use in other values (`${jeka.platform.os}`):

| Property | Values |
|---|---|
| `jeka.platform.os` | `linux`, `windows` or `mac` |
| `jeka.platform.arch` | `64-bit`, `32-bit` or `Unknown`. It doesn't tell x86 from ARM: use `maven.classifier.arch` for that |
| `maven.classifier.os` | `linux`, `windows` or `osx`, as Maven classifiers name them |
| `maven.classifier.arch` | `aarch_64`, `x86_64` or `x86` |

## Command Shorthands

* `jeka.cmd.xxx=` defines an alias that can be substituted for its value in the command line using the `::` symbol.
    Example: `jeka.cmd.myBuild=project: pack sonarqube: run` allows you to simply execute `jeka ::myBuild`.
    Single or double quotes group words into one argument, and are removed: `jeka.cmd.hi=-p "Hello World"` passes `Hello World` to the program
    (`-p` runs the built program with the arguments that follow). `-p` runs the JAR already built, and doesn't
    rebuild it after a change of the sources: run `jeka project: pack` first.

*  `jeka.cmd._append=` will append the argument to every Jeka execution command.
   Example: `jeka.cmd._append=-cp=dev.jeka:springboot-plugin` will add springboot plugin to Jeka classpath for each execution.
   This property can be split when the argument line becomes too long. In fact, every property starting with `jeka.cmd._append` will 
   be taken in account to assemble the extra command line arguments. For example, we can define `jeka.cmd._append.0=`, `jeka.cmd._append.1=`, and so on.
   The `-D` options added this way are applied, but the properties table of `jeka --inspect` doesn't show them: it
   shows the value of the file.

Shorthands let many projects build with properties only, without build code.

## Repositories

The repositories used to download and publish artifacts can be defined using _properties_.
The download repositories are set using the `jeka.repos.download` property, while the publish repository is defined using `jeka.repos.publish`.

In build code, the [JkRepoProperties class](https://github.com/jeka-dev/jeka/blob/master/core/src/main/java/dev/jeka/core/api/depmanagement/JkRepoProperties.java)
gives the repositories defined by _properties_, as in a KBean method:

```java
import dev.jeka.core.api.depmanagement.*;

JkRepoProperties repoProperties = JkRepoProperties.of(getRunbase().getProperties());
JkRepoSet downloadRepos = repoProperties.getDownloadRepos();
JkRepoSet publishRepos = repoProperties.getPublishRepository();
```

See [Dependency Management](api-dependency-management.md) for the `JkRepo` and `JkRepoSet` classes.

!!! Note
    By default, when no repository is configured, artifacts are downloaded from the _Maven Central_ repo.
    The JeKa local repository, `maven-publish-dir` in `~/.jeka` (or `JEKA_USER_HOME`), where `maven: publishLocal`
    writes, is always searched too, after the configured ones. It is also where `maven: publish` writes when
    `jeka.repos.publish` is not set.

Using a single repo
```properties
jeka.repos.download=https://my.company/repo
```

Using multiple repos
```properties
jeka.repos.download=https://my.company/repo1, file:///home/me/local-repo
```
A file repository needs an absolute URL, with three slashes: `file:///path/to/repo`. Relative paths are not supported:
with a relative `file:` URL, such as `file:../repo`, JeKa fails with `URI is not hierarchical`.

Using a single repo with credentials
```properties
jeka.repos.download=https://my.company/repo
jeka.repos.download.username=myUsername
jeka.repos.download.password=myPassword
```
Don't commit credentials: put them in `global.properties`, or in the
[`jeka.local.properties`](../concepts/properties.md#local-values-jekalocalproperties) of the build, either as is or
as a reference to an environment variable, as `${MY_REPO_PASSWORD}`. The two files differ when the variable is not
defined and the reference has no default value: in `jeka.local.properties` (or `jeka.properties`), every command fails; in
`global.properties`, the username and the password of the repository are both ignored, with a warning. See
[Interpolation](../concepts/properties.md#interpolation).

A reference in `global.properties` can be defined in `jeka.local.properties`, as `jeka setup: importMavenSettings`
suggests.

Specifying HTTP headers to include in each request towards the repo
```properties
jeka.repos.download.headers.my-header-name=myHeaderValue
jeka.repos.download.headers.another-header-name=anotherHeaderValue
```

Same for the publish repo. The coordinates of what you publish come from the KBean, as `@project.moduleId=org.acme:mylib`
and `@project.version=1.0.0`: see [Set What Is Published](../how-to/publish.md#set-what-is-published).
```properties
jeka.repos.publish=https://my.company/myrepo
jeka.repos.publish.username=myUsername
jeka.repos.publish.password=myPassword
jeka.repos.publish.headers.Authorization=Bearer XHrU8hHKJHJ454==67g
```
`jeka --inspect` masks the values of passwords and of repository headers.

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
@project.version=1.0.0
@project.test.skip=true
```

The same field can be set from the command line, either as a system property or scoped to the KBean:
```shell
jeka project: test -D@project.test.skip=true
jeka project: test test.skip=true
```

!!! note
    In a multi-module build, both forms apply to every child base the command runs on. To act on one module only,
    use `-cb=<module>`: see [Run a Command on One Module](../how-to/multi-module.md#run-a-command-on-one-module).

For map-like fields, set with `@<kbean>.<field>.<key>=`, see [Multi-Value Fields](kbeans.md#multi-value-fields).
