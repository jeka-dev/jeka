# Known Bugs

Bugs found but not fixed yet. Listed on 2026-11-24, after PR #261; updated on 2026-12-05, with the bugs found by the sample-maintainer and plugin-developer runs on 0.11.75.

- Read this before diagnosing a failure or documenting a feature: the problem may already be known.
- Don't fix an entry as a side effect of another task. Report it instead.
- Remove an entry in the same commit that fixes it. Add new ones with their evidence.
- **Evidence**: *reproduced* = observed by running it; *from source* = read in code, not run; *xxx agent* = observed by that agent only.

## Build and packaging

## Publication and Maven

## Versioning (Git)

## Engine and command line

- **`jeka.ps1` doesn't retry a throttled download of the JeKa distribution or a JDK.** When Maven Central throttles,
  it fails at once with HTTP 429. The `jeka` script retries (with `curl` or `wget`, 6 times, about a minute), but
  `jeka.ps1` downloads with `System.Net.WebClient.DownloadFile`, once. Where: `core/src/main/shell/jeka.ps1`
  (`ZipExtractor.Download`). Workaround: rerun the job. Fix suggested: retry the `WebException`s whose status is 408,
  429 or 5xx, waiting 1 s then doubling, 6 times. Evidence: *from source* (the `jeka` script case was reproduced on the
  jeka-dev/openapi-plugin CI, run 47496164321).
- **With only `wget` installed, the `jeka` script doesn't follow a redirection when the repository has credentials.**
  wget sends the `Authorization` header to the host of a redirection too (unlike curl), so `download_and_unpack` runs
  it with `--max-redirect=0` when `jeka.repos.download.headers.Authorization` (or `username` and `password`) is set: a
  private repository that redirects the download (e.g. to a storage service) fails with `0 redirections exceeded`.
  BusyBox `wget` doesn't know `--max-redirect` and fails with credentials. Where: `core/src/main/shell/jeka`,
  `download_and_unpack`, wget branch. Workaround: install curl. Fix suggested: follow the redirections in the script,
  sending the header to the same origin only. Evidence: *reproduced* (GNU Wget 1.25, Alpine, local server redirecting
  to another host).
- **The `jeka` script truncates long `jeka.repos.download.username` and `password` on Linux.** It builds the Basic
  header with `echo -n "$user:$password" | base64`; GNU (and BusyBox) `base64` wraps its output at 76 characters, so
  when `user:password` exceeds 57 bytes the header holds only the first line and the repository answers 401. macOS
  `base64` doesn't wrap. Where: `core/src/main/shell/jeka`, `compute_JEKA_DIST_DIR` (`encoded_credentials`). Workaround: set
  `jeka.repos.download.headers.Authorization=Basic <base64>` instead. Evidence: *reproduced* (Alpine with coreutils,
  curl sends the first 76 characters only).

## KBeans

- **`app: list` shows hidden files of the apps dir as apps, e.g. `.DS_Store`.** On macOS, Finder writes `.DS_Store`
  in `~/.jeka/apps` when the folder is opened; `app: list` then shows a `.DS_Store` app (repo `!!Missing`, runtime
  `native`). Cause: `installedAppNames` keeps every regular file but a few known names. Where:
  `core/src/main/java/dev/jeka/core/tool/builtins/app/AppManager.java` (`installedAppNames`). Workaround: delete the
  file. Fix suggested: skip the names starting with `.` (native apps are installed in `.<name>` directories, already
  skipped as directories). Evidence: *reproduced* (macOS, empty `.DS_Store` in the apps dir, `jeka app: list`).

## Tests and CI


## Not bugs, but to plan
- Material for MkDocs reaches end of life on 2027-05-05.
- Move the protobuf plugin from the unmaintained `com.github.os72:protoc-jar` (default 3.11.4, last released in 2019;
  `JkProtoc.PROTOC_JAR_VERSION`) to the official `protoc` binaries (`com.google.protobuf:protoc`, per-platform
  classifiers) and protobuf 4.x. protoc-jar exits with 0 when it has no `protoc` for the platform, and blocks the
  `protobuf-java` default at 3.x.
- Update the old JARs vendored in `core/libs/`, BouncyCastle first: `bcprov-jdk15on` and `bcpg-jdk15on` 1.70 are the
  last of the discontinued `jdk15on` line (now `jdk18on`); `JkInternalGpgDoer` also downloads them by these coordinates
  at runtime. Also JUnit Platform 1.9.3 / Jupiter 5.9.3 and the stale
  `-sources` jars (e.g. `classgraph-4.8.41-sources.jar` next to `classgraph-4.8.180.jar`, `bcpg-jdk15on-152-sources.jar`).
- Known limitation: core tests fail with `test.fork=false` (`IllegalAccessError` on package-private classes). In-process, `JkTestProcessor.launch` loads tests in a child of the JeKa classloader, so core main classes come from the running JeKa: two runtime packages. Only projects on the JeKa classpath, as core, are affected; `test.fork=true` (the default) avoids it. A fix would need child-first loading, which loads JeKa twice.
