---
description: "Where JeKa reads properties, which one wins, how jeka.properties files inherit from parent directories, and how JeKa selects the JDK."
---

# Properties and Their Resolution

Properties are the `key=value` settings of JeKa: tool versions, repositories, credentials, KBean fields. This page
explains where JeKa reads them and which value wins. The standard properties are listed in the
[Properties reference](../reference/properties.md).

## Where Properties Come From

For each property, JeKa takes the first value found, in this order:

1. **The command line**, as `-Dmy.prop=value`.
2. **The environment**, as `my.prop` or `MY_PROP`: upper case, with `_` for `.` and `-`. As both become `_`,
   `MY_DASH_KEY` matches `my.dash.key`, `my-dash.key` and `my.dash-key`. Letter case doesn't add a `_`:
   `jeka.dep.updatePolicy` is `JEKA_DEP_UPDATEPOLICY`, not `JEKA_DEP_UPDATE_POLICY`.
3. **`jeka.local.properties`** at the root of the build, for your local, uncommitted values (see
   [Local Values](#local-values-jekalocalproperties)). JeKa 0.11.81 and older ignore this file.
4. **`jeka.properties`** in the base directory.
5. **`jeka.properties` in the parent directories**, nearest first (see [Inheritance](#inheritance-between-directories)).
6. **`global.properties`** in `~/.jeka` (or in `JEKA_USER_HOME`), for the settings of your machine.

So a value in `jeka.properties` is the project's default, and the command line or the environment overrides it for one
run:

```bash
jeka project: pack -Djeka.java.version=25
```

Keep in `jeka.properties` what the project needs to build (versions, KBean settings), in `global.properties`
what depends on the machine or the user for all projects (repositories, local JDK paths), and in
`jeka.local.properties` what is yours for this project only (credentials, local paths).

`jeka --inspect` lists the properties defined in the files, with the file they come from. When an environment
variable or a `-D` option overrides one of them, the table shows that value, with the source `Environment Variables`
or `System Properties`. Keys defined only with `-D`, in no file, are not listed. `-cb` doesn't apply to `--inspect`:
to see the properties of a module, run `jeka --inspect` from its directory. In a KBean, read a property with
`getRunbase().getProperties().get("my.prop")`.

!!! note
    The launcher script reads a few properties before JeKa starts (`jeka.version`, `jeka.java.version`,
    `jeka.java.distrib`, `jeka.jdk.X`...). In the environment, it only recognizes their exact name (`jeka.version`),
    not the upper case form.

## Local Values: jeka.local.properties

`jeka.local.properties` holds the values of one build that are yours only and must not be committed: a repository
password, a local path, a KBean setting you change for your own runs.

!!! note
    JeKa reads `jeka.local.properties` in the versions after 0.11.81. JeKa 0.11.81 and older ignore it without a
    warning. Check the `jeka.version` of your `jeka.properties`, which `project: scaffold` sets to the latest release:
    a `jeka` on your PATH runs that version too. If it is 0.11.81 or older, put these values in `-D` options or
    environment variables instead, or set `jeka.version` to a newer version when one is released. To run the `jeka`
    of your PATH whatever the project pins, add `-Djeka.version=.` (see
    [`jeka.version`](../reference/properties.md#standard-properties)), or remove the `jeka.version` line.

```properties title="jeka.local.properties"
jeka.repos.publish.password=my-secret
@project.test.skip=true
```

A value can also reference an environment variable, as `jeka.repos.publish.password=${MY_REPO_PASSWORD}`. In this
file, the variable must then be defined, or every JeKa run fails, `jeka --inspect` included, unless the reference has a
default value: see [Interpolation](#interpolation).

- **One file per build**, next to the root `jeka.properties`: the root is the topmost directory of the chain of
  `jeka.properties` files (see [Inheritance](#inheritance-between-directories)). Its values apply to every module of the
  build, whether JeKa runs from the root, from a module directory, or with
  [`-cb=`](../how-to/multi-module.md#run-a-command-on-one-module) from the root (for `-cb=`, the parent must list
  the module in `_jeka.child-bases`). A standalone project reads the one of its own directory. A `jeka.local.properties` placed elsewhere is ignored (`--verbose` logs a warning).
- **It wins over every `jeka.properties`** of the build, and loses to the command line and the environment.
- **`@kbean.field` values apply to every base** of the build. A base without that KBean logs
  `WARN: Property '@custom.greeting' does not match to any KBean.`, and fails with `--strict`. Put such a value here
  only when every base has the KBean; otherwise, set it in the `jeka.properties` of the module.
- **Same format as `jeka.properties`**: `${...}` references, `@kbean.field=value`, and the `_` prefix (the value then
  applies to the root base only). Its own references can use the command line, the environment, its other values and
  `global.properties`, but not the values of the `jeka.properties` files: `${jeka.java.version}` fails there even
  when `jeka.properties` sets it. A `jeka.properties` can reference its values.
- **Keep it out of Git**: the `.gitignore` written by `jekasrc: scaffold` and `project: scaffold` contains
  `*.local.properties`.
- The launcher script reads it too, for the properties it needs before JeKa starts (`jeka.version`,
  `jeka.java.version`...).

`jeka --inspect` shows the file as the source of its values, and masks those of secret keys (`password`, `token`,
`secret`...) and of repository headers (`jeka.repos.<name>.headers.*`), as for the other files.

## Inheritance Between Directories

A runbase inherits the properties of the `jeka.properties` of its parent directory, which inherits from its own
parent, up to the first directory without a `jeka.properties` file. This holds for a runbase with only `jeka-src`, and
no `jeka.properties` of its own.

```text
parent
├── jeka.properties        <- jeka.java.version=21
└── module-a
    └── jeka.properties    <- inherits jeka.java.version=21
```

A directory without `jeka.properties` stops the inheritance: in a deep hierarchy, put a `jeka.properties` file, even
empty, in each intermediate directory.

To stop the inheritance at a directory that has parents with `jeka.properties`, as a sample project inside a module,
declare it as the root of its build:

```properties title="jeka.properties"
jeka.root=true
```

The directory then inherits nothing from its parents, and its own `jeka.local.properties` is the one read. Its child
directories inherit from it, as usual.

Two prefixes change how a property is inherited:

| Prefix | Example | Effect |
|---|---|---|
| `_` | `_jeka.child-bases=core, plugins/*` | Applies to this directory only: child directories don't inherit it. |
| `+` | `+jeka.classpath=dev.jeka:jacoco-plugin` | Appended to the inherited value, separated by a space, instead of replacing it. |

The prefix is not part of the name: read `_my.prop` and `+my.prop` as `my.prop`.

With no inherited value, that is when the parent directory has no `jeka.properties`, `+my.prop` is read as `my.prop`.

See [Multi-Module Builds](../how-to/multi-module.md) for complete examples.

## Interpolation

A value can reference another property with `${...}`:

```properties title="jeka.properties"
my.repo=https://repo.example.com
jeka.repos.download=${my.repo}/maven
```

Add a default value after a `:`, for when the property is not defined. It is a plain text, which can be empty:

```properties title="jeka.properties"
my.url=${my.host:localhost}/api
# The builds that don't sign run without the RELEASE_PASSWORD environment variable
@android.release.storePassword=${release.password:}
```

JeKa 0.12.4 and older don't know this syntax: they fail on it as on an undefined property.

Where JeKa looks for the referenced property depends on the file that holds the reference:

| Reference in | Resolved from |
|---|---|
| `jeka.properties` | `-D` options, the environment, `jeka.local.properties`, this file, the `jeka.properties` of its parent directories, `global.properties`. |
| `jeka.local.properties` | `-D` options, the environment, this file, `global.properties`. |
| `global.properties` | Every source of the runbase, in the order of [Where Properties Come From](#where-properties-come-from): `-D` options, the environment, `jeka.local.properties`, the `jeka.properties` files (the nearest wins), `global.properties`. |

A `jeka.properties` doesn't see the values of its child directories: a child `jeka.properties` that redefines the
referenced key doesn't change it. With `my.ref=${my.prop}-ref` in a parent file, a child setting `my.prop=mid` still
sees the parent's value of `my.prop` in `my.ref`: redefine `my.ref` in the child too.

In `jeka.properties` and `jeka.local.properties`, a reference to an undefined property, without default value, makes every run fail, except
the admin commands (`jeka app: list`...), even when nothing reads the property that holds it. `jeka --inspect` reads
every property, so it fails too: its error message names the property.

In `global.properties`, an undefined reference fails only the commands that read that property. Repository
credentials are an exception: they are ignored, with a warning, and the repository is used without them.

- In `jeka.repos.<name>.username` or `.password`, it ignores both the username and the password of that repository,
  so that a password is never sent without its username:
  ```text
  WARN: Property 'jeka.repos.download.username' references '${MY_REPO_USER}' which is not defined. The username and password of this repository are ignored until it is defined.
  ```
- In `jeka.repos.<name>.headers.<name>`, it ignores that header only, and the warning ends with
  `This credential is ignored until it is defined.`

JeKa 0.11.81 and older fail the commands run in a project on an undefined reference in `global.properties`,
credentials included, even when nothing reads that property.

`jeka --inspect` lists such a property with `(undefined: ${MY_REPO_USER})` in place of its value, and goes on with
the others.

## Properties That Configure KBeans

A property starting with `@` targets a KBean:

| Property | Effect |
|---|---|
| `@project=on` | Initializes the `project` KBean on every run, even when the command line doesn't name it. |
| `@project=off` | In a multi-module build, keeps this runbase out of the `project:` methods of the command line: a parent sets `_@project=off` so that `jeka project: pack` builds its child bases only. In a standalone runbase, the command line wins: a KBean it names is initialized and runs, and JeKa logs a `WARN` saying it is `off` in the properties. A KBean needed by another KBean is still initialized; only the `@JkPreInit` and `@JkPostInit` methods it declares for other KBeans are left out. |
| `@project.version=1.0.0` | Sets the `version` field of the `project` KBean. |
| `@project.pack.jarType=FAT` | Sets a field of a nested object, `pack.jarType`. |

A field set on the command line wins over the property, as it is injected after:

```bash
jeka project: pack pack.jarType=REGULAR
```

When a property names a KBean or a field that doesn't exist, JeKa logs a warning, or fails with `--strict`.

## JDK Selection

The JDK running JeKa, and compiling `jeka-src`, is selected as follows. Projects target the version of the JDK that
runs JeKa, unless `@project.javaVersion` is set: when `JEKA_JDK_HOME` is set, that is the version of this JDK, even
if `jeka.java.version` differs.

1. If the `JEKA_JDK_HOME` environment variable is set, JeKa uses this JDK.
2. If `jeka.java.version` is set (for example `21` or `25`):
    - JeKa uses the JDK of the `jeka.jdk.<version>` property if set (for example `jeka.jdk.21=/opt/jdk-21`);
    - otherwise, it takes it from `~/.jeka/cache/jdks`, downloading it first if needed. `jeka.java.distrib` chooses the
      distribution, `temurin` by default.
3. If no version is set:
    - JeKa uses the JDK of `JAVA_HOME` if set (not on Windows, where `jeka.ps1` doesn't read it). It must be a JDK 21
      or higher: with an older one, JeKa stops with
      `Error: JAVA_HOME points to Java 17 (...), but JeKa needs Java 21 or higher.` This check is made by the `jeka`
      script, before the pinned JeKa version starts: the `jeka` scripts of JeKa 0.11.81 and older, installed or
      written in a project, crash with `UnsupportedClassVersionError` instead. Set `jeka.java.version=21` (or higher) in `jeka.properties`, or
      `JEKA_JDK_HOME`, to leave `JAVA_HOME` aside;
    - otherwise, it uses JDK 21: the one of `jeka.jdk.21` if set, else the one of the cache, downloading it first if
      needed.

To use the JDKs already installed on your machine instead of downloading them, declare them in `global.properties`
with `jeka setup: importJdks`: see [Import Installed JDKs](../reference/kbeans-setup.md#import-installed-jdks).

`jeka.java.version` must be 21 or higher, as JeKa needs Java 21. With a lower value, the `jeka` script stops before
downloading any JDK:

```text
Error: jeka.java.version is set to 17, but JeKa needs Java 21 or higher.
  Set jeka.java.version=21 (or higher). To compile a project for Java 17, set @project.javaVersion=17.
```

The `jeka` scripts of JeKa 0.11.81 and older only print a warning, then JeKa fails with
`UnsupportedClassVersionError`. To build for an older Java, as with `maven.compiler.release=17`, keep
`jeka.java.version` at 21 or higher and set the target of the project:

```properties title="jeka.properties"
jeka.java.version=21
@project.javaVersion=17
```

The project is then compiled with a JDK 17: the one of `jeka.jdk.17` if set, else one of the cache, downloaded first
if needed. Tests, which run in a separate JVM by default, run on a JDK of the target version when it is 21 or higher.
Below 21, they run on the JDK running JeKa, because their launcher needs Java 21, and the log says so:

```text
Tests run on Java 21, the JDK running JeKa: its test launcher needs Java 21 or higher, and the target is Java 17.
```

See [Java Version](../tutorials/build-projects.md#java-version).
