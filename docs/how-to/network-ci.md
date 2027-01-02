---
description: "Run JeKa behind a proxy, with a company repository instead of Maven Central, with local JDKs, and with a cache in CI."
---

# Corporate Network and CI

JeKa downloads JDKs, JeKa distributions and Maven artifacts on demand, and caches them in `~/.jeka/cache`. These
recipes adapt it to restricted networks and CI runners. Settings that apply to all projects of a machine go in
`~/.jeka/global.properties` (in `$JEKA_USER_HOME` when this variable is set): see
[Properties and Their Resolution](../concepts/properties.md).

## Use a Company Repository instead of Maven Central

```properties title="~/.jeka/global.properties"
jeka.repos.download=https://my.company/repo
jeka.repos.download.username=myName
jeka.repos.download.password=${MY_REPO_PASSWORD}
```

`${MY_REPO_PASSWORD}` reads the environment variable, so the password is not written in the file. Or send an
`Authorization` header instead: `jeka.repos.download.headers.Authorization=Basic hKXhhtggjREfg4P=`. See
[Repositories](../reference/properties.md#repositories) for several repositories and aliases.

!!! note "While the variable is not defined"
    JeKa ignores the username and the password, with a warning, and downloads from the repository without them:
    ```text
    WARN: Property 'jeka.repos.download.password' references '${MY_REPO_PASSWORD}' which is not defined. The username and password of this repository are ignored until it is defined.
    ```
    A repository that needs it then refuses the downloads. JeKa 0.11.81 and older fail every command run in a
    project instead, even when it downloads nothing: define the variable, or remove the line.

Artifacts already in the cache (`~/.jeka/cache/maven-repo`) are not downloaded again, whichever repository they came
from: only missing ones are taken from the new repository. To check that it serves everything the build needs, build
once with an empty cache and `--clean-work` (`-cw`):

```bash
JEKA_CACHE_DIR=/tmp/empty-jeka-cache jeka -cw project: build
```

`-cw` makes a project built before resolve its dependencies again, as JeKa 0.11.81 and older reuse the classpath
resolved with the previous repositories. The empty cache holds no JDK either: put `jeka.jdk.*` lines in
`global.properties` (see [Use Local JDKs](#use-local-jdks-instead-of-downloading-them)) to avoid downloading one.

## Get JeKa from a Company Location

The launcher downloads the JeKa version of `jeka.version` from the first repository of `jeka.repos.download`. To take
it from another repository, or from a folder:

```properties title="jeka.properties"
jeka.distrib.repo=https://my.company/repo
# or a folder holding an unpacked distribution (its bin/ folder and LICENSE), which ignores jeka.version
jeka.distrib.location=/opt/jeka/0.12.5
```

The first repository of `jeka.repos.download` can be a URL or a name, such as those written by
[`setup: importMavenSettings`](../reference/kbeans-setup.md#import-maven-settings): the launcher then uses the URL and
the credentials of `jeka.repos.<name>`. The launcher sends only credentials given as `username` and `password`, or as
an `Authorization` header: a repository needing another header, such as GitLab's `Private-Token`, needs
`jeka.distrib.location` or a public `jeka.distrib.repo`. `${X}` references in these values are replaced, as JeKa does.

### Credentials for `jeka.distrib.repo`

With `jeka.distrib.repo`, the launcher sends the credentials of `jeka.repos.download`. When only the JeKa
distribution comes from the company repository, and dependencies still come from Maven Central:

```properties title="~/.jeka/global.properties"
jeka.repos.download.username=myName
jeka.repos.download.password=${MY_REPO_PASSWORD}
```
```properties title="jeka.properties"
jeka.distrib.repo=https://my.company/repo
```

With `jeka.repos.download` left unset, JeKa downloads dependencies from Maven Central without these credentials. The
launcher, though, sends them to the repository it downloads the distribution from: keep `jeka.distrib.repo` set, or
remove these lines, or they go to Maven Central with the next JeKa version to download.

### Use a Snapshot of JeKa

Each push to the `master` branch of JeKa publishes `master-SNAPSHOT`, JeKa and its plugins, in the snapshot repository of
Maven Central, which keeps snapshots 90 days. To try a fix before its release:

```properties title="jeka.properties"
jeka.version=master-SNAPSHOT
jeka.repos.download=https://central.sonatype.com/repository/maven-snapshots, mavenCentral
```

This needs a `jeka` command newer than 0.12.2. The launcher downloads the distribution once: to get a newer snapshot,
delete `~/.jeka/cache/distributions/master-SNAPSHOT`.

### Check the Distribution Checksum

To refuse a distribution that was tampered with, set the SHA-256 checksum of its zip:

```properties title="jeka.properties"
jeka.distrib.sha256=<sha256 of jeka-core-0.12.5-distrib.zip>
```

Maven Central publishes only the SHA-1 of the zip. Compute the SHA-256 from a copy you trust:

```bash
shasum -a 256 jeka-core-0.12.5-distrib.zip       # Windows: certutil -hashfile jeka-core-0.12.5-distrib.zip SHA256
```

A wrong value stops the launcher with `Checksum mismatch for <url>`, followed by the expected and actual checksums.

The checksum is checked when the launcher downloads the zip. A distribution already in
`~/.jeka/cache/distributions/<version>` is not checked again: delete that folder to check it.

## Use Local JDKs instead of Downloading Them

Tell JeKa where each JDK version is:

```properties title="~/.jeka/global.properties"
jeka.jdk.21=/opt/jdk-21
jeka.jdk.25=/opt/jdk-25
```

A project pinning `jeka.java.version=21` then runs on `/opt/jdk-21`. `jeka setup: importJdks` writes these lines for
the JDKs installed on your machine: see [Import Installed JDKs](../reference/kbeans-setup.md#import-installed-jdks).

The `JEKA_JDK_HOME` environment variable forces one JDK for everything, even over `jeka.java.version`, and without a
warning: a project pinning Java 25, run with `JEKA_JDK_HOME` pointing to a JDK 21, is compiled with and for Java 21.
See [JDK Selection](../concepts/properties.md#jdk-selection).

## Use a Proxy

Two programs download, and each reads its own proxy settings. Behind a proxy, set both.

- The `jeka` launcher (curl or wget) downloads the JeKa distribution and the JDKs. It reads the `https_proxy`,
  `http_proxy` and `no_proxy` environment variables. For a proxy that needs a password, put it in the URL:
  `https_proxy=http://user:password@proxy.my.company:8080`.
- The JVM running JeKa downloads the dependencies. It reads only the standard proxy properties of Java:

```bash
export https_proxy=http://proxy.my.company:8080
jeka project: build -Dhttps.proxyHost=proxy.my.company -Dhttps.proxyPort=8080
```

To set the Java properties once for all, add them to every run in `global.properties`:

```properties title="~/.jeka/global.properties"
jeka.cmd._append=-Dhttps.proxyHost=proxy.my.company -Dhttps.proxyPort=8080 -Dhttp.nonProxyHosts=*.my.company
```

`http.nonProxyHosts` lists the hosts reached without the proxy, such as an internal repository (`|` separates them).
Plain `https.proxyHost=...` lines in `global.properties` are not used. The `JAVA_TOOL_OPTIONS` environment variable
works too. JeKa passes these properties on to the JVMs it starts, such as the test JVM. JeKa sends no credentials to the proxy when
it downloads dependencies: a proxy that requires authentication must let them through.

## Speed Up Very Large Builds

JeKa runs with the fast JIT compiler of the JVM only (C1), which suits most builds. A build that spends minutes compiling
or testing inside the JeKa JVM may run faster with the standard JIT compilation. Try it, and compare the durations:

```bash
export JEKA_OPTS="-XX:TieredStopAtLevel=4"
jeka project: build
```

Forked compilations and tests don't need it: their JVMs already use the standard JIT compilation.

## Cache Downloads in GitHub Actions

A CI runner starts with an empty `~/.jeka/cache`. Save and restore it with the
[cache action](https://github.com/actions/cache), so that JDKs, JeKa and dependencies are downloaded once:

```yaml title=".github/workflows/build.yml"
name: Build
on: [push, pull_request]

jobs:
  build:
    runs-on: ubuntu-latest
    steps:
    - uses: actions/checkout@v4

    - name: Cache JeKa downloads
      uses: actions/cache@v4
      with:
        path: ~/.jeka/cache
        key: jeka-${{ runner.os }}-${{ hashFiles('**/jeka.properties', '**/jeka.project.deps', '**/jeka-src/**/*.java') }}
        restore-keys: jeka-${{ runner.os }}-

    - name: Build
      run: ./jeka project: build
```

A cache entry is never overwritten, so the key changes with the files that declare the JeKa version, the JDK and the
dependencies: the cache is saved again when they change. Without an entry for the current key, `restore-keys`
restores the latest one.

No `actions/setup-java` step is needed: `./jeka` downloads the JDK of `jeka.java.version`, which `project: scaffold`
writes in `jeka.properties`. Without this property, the launcher uses the JDK of `JAVA_HOME`: on GitHub runners, the
preinstalled one, which may be older than the Java 21 that JeKa needs.

The `JEKA_CACHE_DIR` environment variable moves the cache elsewhere, for example to a volume of the runner. The `path`
of the cache step must then be that folder:

```yaml
  build:
    runs-on: ubuntu-latest
    env:
      JEKA_CACHE_DIR: /mnt/jeka-cache
    steps:
    - uses: actions/checkout@v4

    - name: Cache JeKa downloads
      uses: actions/cache@v4
      with:
        path: /mnt/jeka-cache
        key: jeka-${{ runner.os }}-${{ hashFiles('**/jeka.properties', '**/jeka.project.deps', '**/jeka-src/**/*.java') }}
        restore-keys: jeka-${{ runner.os }}-
```

## Build without Network

Once the cache holds what the build needs:

```bash
jeka project: build -Djeka.dep.offline=true
```

See [Offline Mode](../concepts/dependency-resolution.md#offline-mode).

## Keep the CDS Archive on CI

From 0.12.5, JeKa starts faster from its [CDS archive](../under-the-hood.md#cds-archive), a file in the folder of the JeKa
distribution: in `~/.jeka/cache` when `jeka.version` is set. What to do depends on this cache:

| `~/.jeka/cache` | What to do |
|---|---|
| Not kept: each build downloads JeKa | Nothing: JeKa doesn't create the archive |
| Kept on the runner, or saved after each build | Nothing: the second build creates the archive |
| Restored by the GitHub cache action, as above | Set `JEKA_CDS=on` |
| Part of a Docker image, with JeKa | Set `JEKA_CDS=on` in the build of the image |

The GitHub cache action never overwrites an entry: an archive created by the second build would be lost, and created again by
each build, which takes about half a second. With `JEKA_CDS=on`, the first build creates it, before the entry is saved:

```yaml
    - name: Build
      run: ./jeka project: build
      env:
        JEKA_CDS: "on"  # quoted: YAML may read on as true
```

In a Docker image, run a command that compiles Java, or Kotlin if the project has some, for example
`RUN JEKA_CDS=on ./jeka project: compile`.
