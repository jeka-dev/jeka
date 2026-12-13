---
description: "Run an application straight from its Git repository, pick a version, trust a source, and install it as a command on your machine."
---

# Run Applications from Git

JeKa runs Java applications from their source: it clones the Git repository, builds the application with the JeKa and
JDK versions the repository pins, and runs it. No binary to publish or download. In this tutorial, you run an
application this way, then install one as a command of your terminal. It takes about 10 minutes.

You need the `jeka` command and Git: see [Installation](../installation.md).

## Run an Application

Run the `demo-cowsay` application, passing it a message:

```bash
jeka -r https://github.com/jeka-dev/demo-cowsay -p "Hello JeKa!"
```

- `-r` (`--remote`) gives the Git repository.
- `-p` (`--program`) runs the application, and passes it the arguments that follow. A `-Dkey=value` argument there
  sets a system property of the application.

The first run clones the repository into `~/.jeka/cache/git`, and builds the application with the JeKa and JDK versions
set in its `jeka.properties`, downloading them if needed. The next runs reuse the clone and the build, and start at
once: add `-u` (`jeka -ru ...`) to delete the clone and clone the repository again, with its latest commits. The
application is then built again.

## Run a Specific Version

You can run a specific version of an application by appending a tag name to the URL:

```bash
jeka -r https://github.com/jeka-dev/demo-cowsay#0.0.6 -p "Hello JeKa!"
```

## Trust a Repository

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

## Shorten the Command

Typing and remembering full repository URLs can be tedious. You can simplify this by using shortcuts in your `~/.jeka/global.properties` file:

```properties
jeka.cmd.cowsay=-r https://github.com/jeka-dev/demo-cowsay#0.0.9 -p
```
Now you can invoke the application using the `::` prefix:
```bash
jeka ::cowsay "Hello World!"
```

## Find Applications in Catalogs

You can see a list of available application catalogs by executing:
```bash
jeka app: catalog
```

To see applications within a specific catalog:
```bash
jeka app: catalog name=demo
```
This will list the application names, descriptions, and commands to run or install them.

## Install an Application

JeKa lets you install applications for direct execution from your terminal, making them available in your system `PATH`.

Add *~/.jeka/apps* to your `PATH` first. Otherwise, applications are installed in the JeKa distribution directory, and may be lost when 
switching versions (e.g. with SDKMAN!).

```bash
jeka app: install repo=https://github.com/djeang/kill8
```
JeKa may ask for:

- Confirmation, if the URL is not [trusted](#trust-a-repository).
- The version, if the repository has tags: press *Enter* for the proposed tag, type another tag, or `@` for the last commit.
- The name of the application, unless set with `name=...` or if installed from a catalog.

These questions need a terminal: without it, the command fails. The `#tag` suffix is for `jeka -r` only, not for `repo=`.

Or use a shorthand for applications listed in a [catalog](#find-applications-in-catalogs):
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

### Manage Installed Applications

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

### Run Faster with a Native Executable

To improve startup performance, you can compile a remote application to a native executable. Once compiled, all subsequent runs will use the native version.

```bash
jeka -r https://github.com/jeka-dev/demo-cowsay#0.0.9 native: compile
```

### Install a Desktop Application

If the application is a GUI, you can install it as a standalone desktop application.
```bash
jeka app: install repo=kill8@djeang runtime=BUNDLE
```
This will create a .dmg (macOS) or .exe (Windows) installer that you can use to install the application on your desktop.

## Examples

- [CLI app with Native mode (Jeka)](https://github.com/djeang/kill8)
- [Desktop app bundled as standalone (Jeka)](https://github.com/djeang/Calculator-jeka)
- [Multi-module app built with Maven](https://github.com/jeka-dev/demo-maven-multimodule)
- [JavaFX Desktop app bundled as standalone (Maven)](https://github.com/djeang/devtools-maven)
- [Same JavaFX app but using Jeka](https://github.com/djeang/devtools) - *Simpler configuration than Maven*

## Next Steps

- [Make an Application Source-Runnable](../how-to/source-runnable.md): what your repository needs, built with JeKa,
  Maven or Gradle.
- [Docker and Native Images](../how-to/docker-native.md#build-an-image-from-a-remote-repository): build an image from a
  remote repository.
- [App KBean reference](../reference/kbeans-app.md): every command and field of `app`.
