# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## What This Project Is

JeKa is a Java build tool that **builds itself**. The repo is a monorepo containing the core engine, bundled plugins, and sample/integration test projects. JeKa uses JeKa for its own build — there is no Gradle or Maven wrapper.

## Build Commands

JeKa must be bootstrapped from scratch with `bootstrap.sh` (since it needs itself to build):

```shell
# Bootstrap and build core, from the repo root (pass any jeka arguments directly):
bash bootstrap.sh project: pack --clean --inspect --stacktrace

# After that, the local JeKa distrib is at core/jeka-output/distrib/bin
# Add it to PATH to use the local build:
export PATH="$PWD/core/jeka-output/distrib/bin:$PATH"
```

**IntelliJ run configurations** (pre-configured, recommended for development):
- **CORE BUILD** — builds core only: `project: test pack e2eTest --clean --stacktrace -v` (working dir: `core/`)
- **FULL BUILD** — builds core + all plugins + tests + docs: runs from repo root

**JeKa CLI commands once bootstrapped:**
```shell
# From the core/ directory
jeka project: test pack       # compile, test, and package
jeka project: pack            # compile and package only
jeka jekasrc: test               # run unit tests via JekasrcKBean
jeka project: test e2eTest    # run all tests including e2e

# From repo root (multi-module)
jeka project: test pack e2eTest jekasrc: test build: enrichMkDocs maven: publishLocal --clean
```

**Run a single test class:**
```shell
# Regex on the fully qualified class name: the '.*' prefix is needed
jeka project: test test.includePatterns='.*MyTestClassName'
```

**Documentation (Zensical, reads `mkdocs.yml`):**
```shell
pip install --require-hashes --only-binary :all: -r .github/workflows/requirements.txt
zensical serve           # serves at http://localhost:8000
zensical build --strict  # builds into site/ (git-ignored), fails on broken links
python .github/llms/generate.py   # regenerates llms.txt; CI fails when it is stale
```

`llms.txt` is generated from the `mkdocs.yml` nav, the `description` front matter of each page, and
`official-plugins.properties`: never edit it by hand, edit `.github/llms/template.txt` for the rest. The release
deploys `llms-full.txt`, every page of the enriched docs in one file, with the site.

The site is published by each release. To put a docs correction online before, once it is on `master`, run
`gh workflow run publish-docs.yml --ref master`. It publishes all the docs of `master`: first check with
`git diff <last release tag> origin/master -- docs mkdocs.yml` that they document nothing unreleased.

## Known Bugs

Read [KNOWN_BUGS.md](KNOWN_BUGS.md) before diagnosing a failure or documenting a feature. It lists pending bugs with their
symptom, location and workaround. Add bugs you discover and don't fix, and remove an entry when fixing it.

**When a task is done**, before reporting it, check whether `KNOWN_BUGS.md` needs an update. It does when you:

- found a bug and did not fix it → add an entry, with its evidence, following the conventions at the top of the file;
- fixed a listed bug → remove its entry, in the same commit;
- learned something new on a listed bug (workaround, cause, other location, reproduced) → update its entry.

Bugs found and fixed within the same task don't go in. If you may not modify this repo (e.g. sample-maintainer, naive),
put the update in your report instead. End your report with one line: `KNOWN_BUGS.md: <what changed>` or
`KNOWN_BUGS.md: no change`.

## Agents and Skills

- `.claude/agents/`: `doc-writer`, `naive` (tests the docs as a newcomer), `known-bug-fixer`, `sample-maintainer`,
  `plugin-developer` (internal and external plugins, and updating external ones to a new JeKa release),
  `tech-version-upgrader` (bumps Java LTS, Kotlin, Spring Boot, JaCoCo, SonarQube, Node.js, Protobuf, Gradle, Jib, Docker base images),
  `security-auditor` (read-only audit; findings go to the git-ignored `SECURITY_AUDIT.md`, never to a public place:
  don't copy them into `KNOWN_BUGS.md`, commits, PRs or issues).
  `perf-auditor` (read-only audit of startup time, memory leaks and heavy code, with measurements; findings go to the
  git-ignored `PERF_AUDIT.md`).
  `community-manager` (drafts release announcements for GitHub Discussions, Foojay, Show HN and short posts, and a
  landing page PR on `jeka-dev/site`; never publishes).
  `breaking-012` (implements the `[Breaking – 0.12 only]` API cleanup issues, one at a time, with PRs to the `0.12`
  branch only, never to `master`).
- `.claude/RULES.md`: rules common to all agents (workspace, isolated JeKa home, autonomy, merging, end of report).
- `.claude/DOC_STYLE.md`: conventions of the documentation pages (kinds of pages, page opening, examples, vocabulary).
- `.claude/skills/`: `/doc-cycle` (naive → doc-writer → naive), `/doc-overhaul` (doc-architect → user approval →
  doc-writer → naive → doc-writer, on one docs section) and `/sample-cycle`
  (sample-maintainer → `KNOWN_BUGS.md` → known-bug-fixer) chain the agents. `/sonar-cycle` triages the SonarCloud
  issues (project `dev.jeka.jeka-core`), records the real bugs in `KNOWN_BUGS.md`, has security-auditor check the
  vulnerabilities and known-bug-fixer fix the bugs. `/release-prep` runs the checks before a
  release (full build, docs, samples and external plugins on the candidate, fixes, release notes; version upgrades
  only with the `upgrade` argument) and
  reports go / no-go; it never creates the release. `/council` has five reviewers with opposing viewpoints judge a
  marketing question or an announcement draft; it never publishes. Agents can't launch each other: the session
  running the skill passes each one what the previous one found.

## Repository Structure

```
core/           # JeKa engine and all bundled KBeans — the main artifact (dev.jeka:jeka-core)
  src/main/java/dev/jeka/core/
    api/        # Reusable public API (Jk-prefixed classes)
    tool/       # Engine: KBean framework, CLI parsing, classpath loading
  jeka-src/     # KBeans used to build core itself (dev subdirectory)
  jeka-boot/    # Pre-compiled bootstrap JARs
  libs/         # Vendored JARs: Bouncycastle, ASM, Jansi, JUnit 5, etc.
plugins/        # Plugins released with JeKa but not bundled in core
  plugins.springboot/
  plugins.jacoco/
  plugins.sonarqube/
  plugins.kotlin/
  plugins.nodejs/
  plugins.protobuf/
  plugins.nexus/
  plugins.centralportal/
  plugins.gradle/
  plugins.jib/
samples/        # Example projects used for illustration and integration testing (those of a plugin: plugins/plugins.<name>/samples/)
jeka-src/       # Root-level build KBeans: Build.java, Triage.java, MkDocsEnricher.java
jeka.properties # Root multi-module config; child-bases: core, plugins/*
docs/           # Sources of the documentation site (Zensical, MkDocs format)
```

## Architecture: Core Concepts

### KBean Framework (`core/src/main/java/dev/jeka/core/tool/`)

**KBean** is the fundamental unit. Any Java class extending `KBean` becomes a named command group. The class name minus the `KBean` suffix is the KBean's name (e.g., `ProjectKBean` → `project`).

- KBeans expose public `void` methods as CLI commands and public fields as configurable properties.
- Use `@JkDoc` to annotate methods/fields with descriptions shown in `--doc` output.
- KBeans must not be instantiated with `new`; use `load(SomeKBean.class)` from within another KBean.
- Initialization logic goes in `init()`, not the constructor (fields are not yet set in the constructor).

**JkRunbase** (`JkRunbase.java`) is the execution context per base directory. It holds the KBean registry, reads `jeka.properties`, and manages the classloader. Each directory with a `jeka.properties` or `jeka-src/` is a runbase.

**Built-in KBeans** (in `core/src/main/java/dev/jeka/core/tool/builtins/`):
- `ProjectKBean` — full Java project build (compile, test, pack, publish)
- `JekasrcKBean` — lightweight alternative to ProjectKBean for simpler projects/scripts
- `AppKBean` — run Java applications from source/Git
- `DockerKBean` — build Docker images
- `GitKBean` — Git versioning support
- `MavenKBean` — publish to Maven repositories
- `NativeKBean` — GraalVM native compilation
- `IntellijKBean` / `EclipseKBean` — IDE support generation
- `SetupKBean` — JeKa installation/upgrade

### Configuration (`jeka.properties`)

Properties follow the pattern `@beanname.property=value`. The `@` prefix marks a KBean name:
```properties
@project=on                          # activate ProjectKBean
@project.moduleId=com.example:my-lib # set a property
@project.gitVersioning.enable=true
jeka.classpath=dev.jeka:jacoco-plugin # add plugin JARs to classpath
```

Multi-module support via `_jeka.child-bases=core, plugins/*` in root `jeka.properties`.

**The `_` prefix convention:**
- In `jeka.properties`: a property prefixed with `_` applies only to the current base directory and is **not inherited by child projects** (e.g. `_jeka.child-bases=...`).

### Output and Cache Folders

- `jeka-output/` — what the build produces. Deleted by `--clean`.
- `.jeka-work/` — local cache of a base dir, git-ignored. **Survives `--clean`**, deleted only by `--clean-work` (`-cw`).
  Use it (`JkLocator.JEKA_WORK_PATH`) to cache what is specific to a project: up-to-date checksums, and results that
  are expensive to produce again, such as generated sources.
- `~/.jeka/cache/` (`JkLocator.getCacheDir()`) — shared by all projects: downloaded JDKs, distributions, Maven artifacts.

### Public API (`core/src/main/java/dev/jeka/core/api/`)

All public API classes are prefixed with `Jk`. Key packages:
- `api/project/` — `JkProject`: central model for Java project build (compilation, testing, packaging, publishing)
- `api/depmanagement/` — dependency resolution and publication with JeKa's own engine (`JkDependencySet`, `JkCoordinate`, `JkRepo`)
- `api/java/` — JVM toolchain (`JkJavaCompilerToolChain`, `JkJavaProcess`, `JkClassLoader`)
- `api/file/` — file utilities (`JkPathTree`, `JkPathFile`, `JkZipTree`); `JkPathTree.checksum()` for up-to-date
  checks (skip work when inputs are unchanged)
- `api/system/` — logging (`JkLog`), process execution (`JkAbstractProcess`)
- `api/tooling/` — Docker, Git, Maven, IntelliJ integrations

### Naming and Style Conventions

- Public classes in `api/` are prefixed with `Jk` to stay discoverable in IDEs.
- Internal/engine classes in `tool/` are not prefixed.
- Fluent API style, with one rule for mutability (don't turn a mutable class into an immutable one, or the reverse):
  - **Build-structure objects are mutable**: `JkProject` and its parts, `JkDependencyResolver`, `JkRepo`, processors
    (`JkResourceProcessor`, `JkJavaCompileSpec`, `JkJavaProcess`…). They use `set…` / `add…` and return `this`, so KBeans
    and plugins can adjust them in place, without creating new instances (e.g. add credentials to a repo the project
    already holds).
  - **Value objects are immutable**: `JkCoordinate`, `JkVersion`, `JkModuleId`, `JkDependencySet`, `JkPathTree`,
    `JkPathSequence`, `JkPathMatcher`… They use `with…` / `and…` / `minus…` and return a new instance.
  - A class follows one style only: no `set…` next to `with…` on the same class. `ApiMutabilityStyleTest` checks it; the rule is
    in the Javadoc of `dev.jeka.core.api` and in `docs/reference/api-intro.md`.
- Avoid third-party dependencies unless critical — the core JAR is intentionally tiny (<2MB).
- Target JDK 21; keep classes `public` only when needed.
- Plugin KBeans extending a framework should follow the naming pattern `XxxPlugin` or `XxxKBean`.

## Testing

- **Unit tests**: `core/src/test/java/dev/jeka/core/tool/` and `core/src/test/java/dev/jeka/core/api/`
- **Integration tests**: `core/src/test/java/dev/jeka/core/integrationtest/` — files named `*IT.java` (hit real Maven repos, requires network)
- **E2E tests**: `core/src/test/java/e2e/` — invoke the actual `jeka` CLI binary
- Slow/integration tests are gated by `JEKA_RUN_SLOW_TEST=true` env var in CI

**Package cycles**: don't add cyclic dependencies between packages, except those involving
`dev.jeka.core.internal.depmanagement.engine`, which are accepted: don't report or break them. `PackageCyclicDependencyTest`
(ArchUnit) enforces this rule: run it when adding a dependency between packages. It ignores the cycles that already existed,
listed in its `KNOWN_CYCLIC_DEPENDENCIES`: remove the entries you fix, never add one to make the test pass.

## Issues

When you start working on an issue, assign it to the account of the GitHub token (`gh api user --jq .login`): the
kanban view then shows it "In progress". See `.claude/RULES.md`.

## Pull Requests

GitHub auto-merge is disabled on `jeka-dev/jeka`: PRs stay open until they are merged by hand (see
`.claude/RULES.md` for when agents may merge their own PRs).

## Releasing

Releases are created via GitHub Releases UI, which triggers the CI workflow to tag, build, and publish to Maven Central (via Central Portal). The local `bootstrap.sh` + CI pipeline handles everything; there is no manual publish step.
