---
description: "How the JeKa dependency engine resolves and downloads dependencies, and where it differs from Maven."
---

# Dependency Resolution

JeKa resolves dependencies with its own engine, which relies on the JDK only. It resolves them as Maven does: scopes,
optional dependencies, exclusions, dependency management, BOM imports, parent POMs. This page describes where it
differs, and how it downloads and caches files. To declare dependencies, see
[Dependencies and Repositories](../how-to/dependencies.md).

## Version Conflicts

When several versions of a module are met, the conflict resolver set with
`JkResolutionParameters#setConflictResolver` chooses, not the Maven rule (where the nearest version wins):

- `DEFAULT`: a fixed version declared in a direct dependency wins, even if older. Otherwise the greatest version met
  wins, without checking the ranges declared elsewhere. It never fails on a conflict.
- `STRICT`: resolution fails when several versions of a module are met.
- `LATEST_COMPATIBLE`: the greatest version satisfying all the version constraints wins. Resolution fails if there is
  none.

A *version constraint* is a declared version that is not a plain one:

- a Maven range, as `[1.0,2.0)`, `[1.5]`, `(,2.0]`, or several ranges, as `[1.0,2.0),[3.0,)`;
- a dynamic version: `+` or `latest.release` (any release), `latest.integration` (snapshots included), or a prefix, as
  `1.+` (any version starting with `1.`).

A plain version, as `33.0`, matches only itself. "Compatible" is not semantic versioning: with `LATEST_COMPATIBLE`,
two different plain versions of a module fail the resolution, as with `STRICT`, even when only the minor version
differs. To accept any `33.x` version, declare `33.+`. When a constraint is a range or a dynamic version,
`LATEST_COMPATIBLE` also considers the versions available in the repositories, and takes the greatest one that matches
every constraint.

For example, for a module available in versions 31.0, 32.0, 33.0, 33.5 and 34.0:

| Declared versions | `DEFAULT` | `LATEST_COMPATIBLE` |
|---|---|---|
| `31.0` direct, `33.0` transitive | `31.0` | Fails |
| `32.0` and `33.0`, both transitive | `33.0` | Fails |
| `[32,34)` and `[33,)`, both transitive | `34.0`: each range takes its greatest available version, then the greatest wins | `33.5` |
| `33.+` and `33.0`, both transitive | `33.5` | `33.0`, the only version both match |

`DEFAULT` applies unless you set another one, in Java. In a project build:

```java title="jeka-src/Custom.java"
@JkPostInit
private void postInit(ProjectKBean projectKBean) {
    projectKBean.project.dependencyResolver.getDefaultParams()
            .setConflictResolver(JkResolutionParameters.JkConflictResolver.STRICT);
}
```

As in Maven, the `dependencyManagement` section of a dependency POM applies only to the dependencies declared in this
POM.

## Kotlin Multiplatform Libraries

A library such as `com.squareup.okhttp3:okhttp` 5, `androidx.annotation:annotation` or `com.squareup.okio:okio` is published as a root
module, without code, and one module per platform: `okhttp-jvm`, `okhttp-android`. Declare the root module, as with Gradle:
JeKa reads its Gradle module metadata (the *.module* file) and uses the module of the platform instead.

| Project | Module used |
|---|---|
| Java or Kotlin on the JVM | The JVM one |
| Android, with the [Android plugin](https://github.com/jeka-dev/android-plugin) | The Android one, or the JVM one if the library has no Android module |

On Android, this also applies to a JVM module that another library brings: `okhttp-urlconnection` depends on `okhttp-jvm`,
which is replaced by `okhttp-android`. The classpath never gets both, so there is nothing to exclude.

`jeka project: depTree` tells the module used, in brackets:

```text
com.squareup.okhttp3:okhttp:5.4.0 [Android variant: okhttp-android]
    com.squareup.okhttp3:okhttp-android:5.4.0
com.squareup.okhttp3:okhttp-urlconnection:5.4.0
    com.squareup.okhttp3:okhttp-jvm:5.4.0 [Android variant: okhttp-android]
```

A module with brackets adds nothing to the classpath by itself. The module of a platform that the project declares itself is
kept as it is. To prefer another platform in the whole project, call
`project.dependencyResolver.getDefaultParams().setKotlinPlatforms("jvm")` in `jeka-src`.

## Cache

Downloaded files are stored in *~/.jeka/cache/maven-repo*, using the Maven repository layout. With the
`JEKA_USER_HOME` environment variable set, they go to `$JEKA_USER_HOME/cache/maven-repo`; with `JEKA_CACHE_DIR` set,
to `$JEKA_CACHE_DIR/maven-repo`.
This cache is not shared with *~/.m2/repository*.

## Checksums

Each downloaded jar or POM is checked against the SHA-1 checksum published next to it, or the MD5 one 
if there is no SHA-1. A file that does not match is downloaded again, then rejected: it never enters the cache. 
Files published without checksum are accepted. Unlike Maven, which only warns by default, a mismatch fails the resolution.

## Retries

A download failing on a timeout, a lost connection, an HTTP 5xx response, or a checksum mismatch 
is retried, up to 5 attempts in all, waiting 0.5 s then twice as long at each retry. A download throttled with an 
HTTP 429 is retried up to 8 times, about a minute in all, and waits at least what the `Retry-After` header asks. Above 2 minutes, it fails at
once instead, telling the time asked.
Once a host has throttled a download through all its attempts, the next downloads from that host are not retried 
on an HTTP 429, until one of them gets an answer: a build asking for many optional files, like the sources of 
each dependency, fails fast instead of waiting a minute per file. Missing files, other HTTP errors and unknown hosts fail at once.

## Concurrent Builds

Builds running at the same time, like a command-line build and an IDE sync, can share the cache. 
A file needed by several of them is downloaded once, the others waiting for it, through locks on the 
*.jeka-resolver.lock* file at the root of the cache. Files are written atomically, so a build never reads 
a partially downloaded file.

## Snapshots and Dynamic Versions

Snapshots, and the version lists used for dynamic versions, are checked against 
remote repositories once a day, at the first build of the day, as Maven does. Set `jeka.dep.updatePolicy` to 
`always`, `daily`, `never` or `interval:N` (N in minutes) to change it, or pass `-Djeka.dep.updatePolicy=always` 
to force a check, as `mvn -U`. With `always`, JeKa also resolves again the classpaths it keeps in *.jeka-work*, so
`jeka project: pack -Djeka.dep.updatePolicy=always` packs the latest snapshot. A checked snapshot is downloaded again
only if a newer one is published. 
Check times are kept in a *.jeka-resolver-status.properties* file of each cache directory concerned.
Snapshots of file-system repositories are always read as they are.

## Offline Mode

With `jeka.dep.offline=true`, set in *jeka.properties* or on the command line 
(`-Djeka.dep.offline=true`), remote repositories are never contacted. Files come from the cache: snapshots are not 
refreshed, and dynamic versions (`1.+`, ranges, `latest.release`) choose among the versions known when last online. 
A file missing from the cache fails the resolution at once, with the paths tried, the one of the cache ending in
`not in cache, and offline mode is on (jeka.dep.offline=true)`. File-system repositories are still read: when only
file-system repositories are configured, offline mode changes nothing, and a missing file fails with `not found`
for each of them.

## Repositories

Only Maven repositories are supported. Groups and modules of a repository cannot be listed: only the versions of a
module can.

## Publication

Publication to Maven repositories uses this engine too, on the file system or over HTTP. 
It publishes artifacts, POM, checksums, signatures and `maven-metadata.xml` files; as Maven does, it lists releases
in the module's `maven-metadata.xml`. 
Uploads use the repository's credentials and headers. They are retried up to 3 attempts on a timeout, a lost 
connection or an HTTP 5xx response, and about a minute when throttled with an HTTP 429, as downloads are.

