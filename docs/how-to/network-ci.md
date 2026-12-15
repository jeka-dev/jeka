---
description: "Run JeKa behind a proxy, with a company repository instead of Maven Central, with local JDKs, and with a cache in CI."
---

# Corporate Network and CI

JeKa downloads JDKs, JeKa distributions and Maven artifacts on demand, and caches them in `~/.jeka/cache`. These
recipes adapt it to restricted networks and CI runners. Settings that apply to all projects of a machine go in
`~/.jeka/global.properties`: see [Properties and Their Resolution](../concepts/properties.md).

## Use a Company Repository instead of Maven Central

```properties title="~/.jeka/global.properties"
jeka.repos.download=https://my.company/repo
jeka.repos.download.username=myName
jeka.repos.download.password=${MY_REPO_PASSWORD}
```

`${MY_REPO_PASSWORD}` reads the environment variable, so the password is not written in the file. Or send an
`Authorization` header instead: `jeka.repos.download.headers.Authorization=Basic hKXhhtggjREfg4P=`. See
[Repositories](../reference/properties.md#repositories) for several repositories and aliases.

## Get JeKa from a Company Location

The launcher downloads the JeKa version of `jeka.version` from the first repository of `jeka.repos.download`. To take
it from another repository, or from a folder:

```properties title="jeka.properties"
jeka.distrib.repo=https://my.company/repo
# or a folder holding an unpacked distribution, which ignores jeka.version
jeka.distrib.location=/opt/jeka/0.11.79
```

To refuse a distribution that was tampered with, set its checksum: `jeka.distrib.sha256=<sha256 of the zip>`.

The first repository of `jeka.repos.download` can be a URL or a name, such as those written by
[`setup: importMavenSettings`](../reference/kbeans-setup.md#import-maven-settings): the launcher then uses the URL and
the credentials of `jeka.repos.<name>`. With `jeka.distrib.repo`, it uses the credentials of `jeka.repos.download`.
The launcher sends only credentials given as `username` and `password`, or as an `Authorization` header: a
repository needing another header, such as GitLab's `Private-Token`, needs `jeka.distrib.location` or a public
`jeka.distrib.repo`. `${X}` references in these values are replaced, as JeKa does.

## Use Local JDKs instead of Downloading Them

Tell JeKa where each JDK version is:

```properties title="~/.jeka/global.properties"
jeka.jdk.21=/opt/jdk-21
jeka.jdk.25=/opt/jdk-25
```

A project pinning `jeka.java.version=21` then runs on `/opt/jdk-21`. The `JEKA_JDK_HOME` environment variable forces
one JDK for everything. See [JDK Selection](../concepts/properties.md#jdk-selection).

## Use a Proxy

JeKa uses the standard proxy settings of Java. Pass them on the command line:

```bash
jeka project: build -Dhttps.proxyHost=proxy.my.company -Dhttps.proxyPort=8080
```

Or once for all, in the `JAVA_TOOL_OPTIONS` environment variable:
`-Dhttps.proxyHost=proxy.my.company -Dhttps.proxyPort=8080`. The `jeka` script also uses the `https_proxy` and
`http_proxy` environment variables when it downloads a JDK.

## Cache Downloads in GitHub Actions

A CI runner starts with an empty `~/.jeka/cache`. Save and restore it with the
[cache action](https://github.com/actions/cache), so that JDKs and dependencies are downloaded once:

```yaml
    - name: Restore JeKa cache
      uses: actions/cache/restore@v4
      with:
        path: ~/.jeka/cache
        key: ${{ runner.os }}

    - name: Build
      run: ./jeka project: build

    - name: Save JeKa cache
      uses: actions/cache/save@v4
      with:
        path: ~/.jeka/cache
        key: ${{ runner.os }}
```

The `JEKA_CACHE_DIR` environment variable moves the cache elsewhere, for example to a volume of the runner.

## Build without Network

Once the cache holds what the build needs:

```bash
jeka project: build -Djeka.dep.offline=true
```

See [Offline Mode](../concepts/dependency-resolution.md#offline-mode).
