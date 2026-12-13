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

- `DEFAULT`: the greatest version wins, unless a fixed version is declared in a direct dependency.
- `STRICT`: resolution fails when several versions of a module are met.
- `LATEST_COMPATIBLE`: the greatest version satisfying all version constraints wins. Resolution fails if there is none.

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
HTTP 429 is retried up to 8 times, about a minute in all, and waits at least what the `Retry-After` header asks. 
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
to force a check, as `mvn -U`. A checked snapshot is downloaded again only if a newer one is published. 
Check times are kept in a *.jeka-resolver-status.properties* file of each cache directory concerned.
Snapshots of file-system repositories are always read as they are.

## Offline Mode

With `jeka.dep.offline=true`, set in *jeka.properties* or on the command line 
(`-Djeka.dep.offline=true`), remote repositories are never contacted. Files come from the cache: snapshots are not 
refreshed, and dynamic versions (`1.+`, ranges, `latest.release`) choose among the versions known when last online. 
A file missing from the cache fails the resolution at once, saying so. File-system repositories are still read.

## Repositories

Only Maven repositories are supported. Declaring an Ivy repository (`ivy:` prefix) fails, saying that Ivy
repositories are no longer supported. Groups and modules of a repository cannot be listed: only the versions of a
module can.

## Publication

Publication to Maven repositories uses this engine too, on the file system or over HTTP. 
It publishes artifacts, POM, checksums, signatures and `maven-metadata.xml` files; as Maven does, it lists releases
in the module's `maven-metadata.xml`. 
Uploads use the repository's credentials and headers. They are retried up to 3 attempts on a timeout, a lost 
connection or an HTTP 5xx response, and about a minute when throttled with an HTTP 429, as downloads are.

!!! note
    The Ivy engine, Ivy repositories and Ivy publication have been removed. The `jeka.dep.engine` property is
    ignored. If it is set to another value than `native`, JeKa logs a warning when it resolves dependencies: not on
    a run that finds its classpath already resolved.
