# Known Bugs

Bugs found but not fixed yet. Listed on 2026-11-24, after PR #261; updated on 2026-12-05, with the bugs found by the sample-maintainer and plugin-developer runs on 0.11.75.

- Read this before diagnosing a failure or documenting a feature: the problem may already be known.
- Don't fix an entry as a side effect of another task. Report it instead.
- Remove an entry in the same commit that fixes it. Add new ones with their evidence.
- **Evidence**: *reproduced* = observed by running it; *from source* = read in code, not run; *xxx agent* = observed by that agent only.

## Build and packaging

- **Native compile fails when the base directory path contains `#`.** `jeka -r <url>#<ref> native: compile` fails
  with native-image "Please specify class" (seen on demo-cowsay). It is new with 0.11.75: the includeAllResources regex
  makes the parameters longer than 2048 characters, so an argfile is used. Cause: `JkNativeCompilation.make` joins the
  params with spaces, unquoted, into an `@argfile`. native-image treats `#` as the start of a comment, even inside a
  token. Paths with spaces would break too. Also, the temp argfiles (`jeka-native-image-cp*.txt` in the system temp
  dir) are never deleted. Where: `core/src/main/java/dev/jeka/core/api/tooling/nativ/JkNativeCompilation.java:195-204`.
  Workaround: build from a path without `#` (e.g. a plain clone). Evidence: *sample-maintainer agent* (reproduced on
  demo-cowsay with `jeka -r ...#update-versions native: compile`; minimal reproduction: in an argfile,
  `-o out#x/bar` fails and `-o "out#x/bar"` works).
- **`jeka -p` after `native: compile` runs a `.dylib` instead of the executable (macOS).** After
  `jeka native: compile`, `jeka -p` fails with "Undefined error: 0". Cause: native-image writes AWT `.dylib` files next
  to the executable in `jeka-output` (`libawt.dylib`, `libjava.dylib`...). The script takes the first executable
  non-jar file, `libjava.dylib`. `app: install runtime=NATIVE` on Unix has the same selection: the first regular
  non-jar file. Where: `core/src/main/shell/jeka:1253-1258` (`execute_and_exit_native_if_present`);
  `core/src/main/java/dev/jeka/core/tool/builtins/app/AppBuilder.java:68-72`. Workaround: run `jeka-output/<name>`
  directly. Evidence: *sample-maintainer agent* (reproduced on 0.11.71 and 0.11.75, macOS, Oracle GraalVM 25, with
  demo-project-springboot-angular and demo-project-springboot-headless).

## Publication and Maven

## Versioning (Git)

## Engine and command line

- **The `jeka` / `jeka.ps1` scripts don't retry a throttled download of the JeKa distribution.** When Maven Central
  throttles, `./jeka` fails at once with `curl: (22) The requested URL returned error: 429` while downloading
  `jeka-core-<v>-distrib.zip`. Since 0.11.75, the Java side retries 429 for about a minute, but the scripts give up on
  the first attempt. Cause: the download call `curl ... -"$silent_flag"Lf --fail --show-error -o "$temp_file" "$url"`
  has no `--retry`. The 0.11.71 script is the same, so this is not a regression. Where: `core/src/main/shell/jeka:187`;
  `core/src/main/shell/jeka.ps1` should also be checked. Workaround: rerun the job. Fix suggested: add
  `--retry 8 --retry-delay 8` to the curl call (curl counts HTTP 429 as a transient error), and a retry loop for wget
  and PowerShell. Evidence: *plugin-developer agent* (reproduced on the jeka-dev/openapi-plugin CI, run 47496164321:
  first attempt failed with the 429, the rerun passed).
- **`jeka -D<x>=<y> --version` prints nothing and exits 0.** It works only when `--version` (or `-V`) comes first.
  Cause: `CmdLineArgs` only checks `args[0]`. Where: `core/src/main/java/dev/jeka/core/tool/CmdLineArgs.java:73`.
  Workaround: put `--version` first. Evidence: *plugin-developer agent* (reproduced on 0.11.71 and 0.11.75:
  `jeka -Dfoo=bar --version` gives empty output, `jeka --version -Dfoo=bar` prints `0.11.75`; reproduced again on
  0.11.74 and 0.11.75 through the pitest-plugin `jeka` script).
- **Classes of deleted or renamed `jeka-src` sources stay in `.jeka-work/jeka-src-classes`.** After renaming a test
  class in `jeka-src/_dev/test`, `jeka base: test` ran both the old and the new class, and the old one failed. Cause:
  `Engine.compileJekaSrc` compiles into `jekaSrcClassDir` without removing the classes whose sources are gone. From
  source, the same likely holds for the non-`_dev` classes packed by `base: pack` and for KBean discovery. Where:
  `core/src/main/java/dev/jeka/core/tool/Engine.java`, `compileJekaSrc`. Workaround: `--clean-work` (`-cw`).
  Evidence: *plugin-developer agent* (reproduced on 0.11.75 with jeka-dev/openapi-plugin).

## KBeans

## Tests and CI


## Not bugs, but to plan
- Material for MkDocs reaches end of life on 2027-05-05.
- Known limitation: core tests fail with `test.fork=false` (`IllegalAccessError` on package-private classes). In-process, `JkTestProcessor.launch` loads tests in a child of the JeKa classloader, so core main classes come from the running JeKa: two runtime packages. Only projects on the JeKa classpath, as core, are affected; `test.fork=true` (the default) avoids it. A fix would need child-first loading, which loads JeKa twice.
