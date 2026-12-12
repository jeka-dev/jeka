# Source-Runnable Applications

With JeKa, distributing software doesn't require creating and publishing binaries. JeKa acts as a source-based application manager, letting you run programs directly from their remote Git repository or install them on a user's machine by building them at installation time.

## Running Applications from Remote Repositories

### Basic Usage

To run an application directly from its Git repository, use the following command:

```bash
jeka --remote GIT_URL --program PROGRAM_ARGUMENTS
```
or
```bash
jeka -r GIT_URL -p PROGRAM_ARGUMENTS
```

**Example:**
```bash
jeka -r https://github.com/jeka-dev/demo-cowsay -p "Hello JeKa!"
```
You can pass `-Dxxxxx=yyyy` as a program argument to set system properties.

The first run clones and builds the application, with the JeKa and Java versions set in the *jeka.properties* of the repository. 
They are downloaded if needed, and may differ from those installed on your machine.

### Browsing the Catalog

You can see a list of available application catalogs by executing:
```bash
jeka app: catalog
```

To see applications within a specific catalog:
```bash
jeka app: catalog name=demo
```
This will list the application names, descriptions, and commands to run or install them.

### Running Specific Versions

You can run a specific version of an application by appending a tag name to the URL:

```bash
jeka -r https://github.com/jeka-dev/demo-cowsay#0.0.6 -p "Hello JeKa!"
```

### Trust and Security

Only run applications from sources you trust, as they execute code on your machine. 
Repositories from `github.com/jeka-dev/` are trusted by default.

When using another repository with `jeka -r` (with or without `-p`) or `jeka app: install`, JeKa asks you to confirm that you trust the URL, 
before cloning it. If you accept, the URL is added to the trusted list.

Without a terminal (CI, scripts), JeKa cannot ask: `jeka -r` stops with exit code 1. Declare the trusted URLs beforehand.

There are several ways to trust a URL:

- Accept it when JeKa asks.
- Add it with `jeka app: trustUrl url=github.com/djeang/kill8`.
- Edit *[JEKA_USER_HOME]/global.properties* (*~/.jeka/global.properties* by default), using a space-separated list:
  ```properties
  jeka.app.url.trusted=github.com/djeang/kill8 github.com/my-org/
  ```
- Set the `JEKA_APP_URL_TRUSTED` environment variable, in the same format. It replaces the list of *global.properties* for `jeka -r`, but is not used by `app: install`.

!!! tip
    Prefer entries naming a single repository (`github.com/djeang/kill8`). 
    To trust all the repositories of an account, use `github.com/my-org/`.

## Performance and Shortcuts

### Native Executables

To improve startup performance, you can compile a remote application to a native executable. Once compiled, all subsequent runs will use the native version.

```bash
jeka -r https://github.com/jeka-dev/demo-cowsay#0.0.9 native: compile
```

### Command Shorthands

Typing and remembering full repository URLs can be tedious. You can simplify this by using shortcuts in your `~/.jeka/global.properties` file:

```properties
jeka.cmd.cowsay=-r https://github.com/jeka-dev/demo-cowsay#0.0.9 -p
```
Now you can invoke the application using the `::` prefix:
```bash
jeka ::cowsay "Hello World!"
```

## Desktop Installation

JeKa lets you install applications for direct execution from your terminal, making them available in your system `PATH`.

Add *~/.jeka/apps* to your `PATH` first. Otherwise, applications are installed in the JeKa distribution directory, and may be lost when 
switching versions (e.g. with SDKMAN!).

```bash
jeka app: install repo=https://github.com/djeang/kill8
```
JeKa may ask for:

- Confirmation, if the URL is not [trusted](#trust-and-security).
- The version, if the repository has tags: press *Enter* for the proposed tag, type another tag, or `@` for the last commit.
- The name of the application, unless set with `name=...` or if installed from a catalog.

These questions need a terminal: without it, the command fails. The `#tag` suffix is for `jeka -r` only, not for `repo=`.

Or use a shorthand for applications listed in a [catalog](#browsing-the-catalog):
```bash
jeka app: install repo=kill8@djeang
```

For faster startup, you can install the native version (requires GraalVM):
```bash
jeka app: install repo=kill8@djeang runtime=NATIVE
```

Once installed, you can simply call the application by name:
```bash
kill8 8081
```

### Managing Installed Applications

To list all applications installed on your system via JeKa:
```bash
jeka app: list
```

To update an application to its latest version (highest semantic tag or latest commit):
```bash
jeka app: update name=kill8
```

To remove an application from your system:
```bash
jeka app: uninstall name=kill8
```

### Desktop GUI Applications

If the application is a GUI, you can install it as a standalone desktop application.
```bash
jeka app: install repo=kill8@djeang runtime=BUNDLE
```
This will create a .dmg (macOS) or .exe (Windows) installer that you can use to install the application on your desktop.

For more details on application management, see the [App KBean Reference](../reference/kbeans-app.md).

## Creating Source-Runnable Applications

To make your own application runnable from its sources, JeKa, Maven or Gradle built, see
[Make an Application Source-Runnable](../how-to/source-runnable.md).

## Docker Integration

To build a Docker image from a remote repository, see
[Docker and Native Images](../how-to/docker-native.md#build-an-image-from-a-remote-repository).

## Examples

- [CLI app with Native mode (Jeka)](https://github.com/djeang/kill8)
- [Desktop app bundled as standalone (Jeka)](https://github.com/djeang/Calculator-jeka)
- [Multi-module app built with Maven](https://github.com/jeka-dev/demo-maven-multimodule)
- [JavaFX Desktop app bundled as standalone (Maven)](https://github.com/djeang/devtools-maven)
- [Same JavaFX app but using Jeka](https://github.com/djeang/devtools) - *Simpler configuration than Maven*

## See Also

- [App KBean Reference](../reference/kbeans-app.md) - Detailed documentation on application installation and management.
- [Native KBean Reference](../reference/kbeans-native.md) - Learn more about native compilation features.
- [Docker KBean Reference](../reference/kbeans-docker.md) - Learn more about Docker integration.
