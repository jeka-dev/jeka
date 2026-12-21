---
name: port-project
description: Find a popular Maven or Gradle project on GitHub, fork it into the jeka-dev organization as port-<name>, add a Jeka build, record what Jeka is missing, and benchmark Jeka against the original build tool. Use when the user asks to port a project to Jeka, find a new project to port, or run /port-project.
---

# Port a popular project to Jeka

Goal: each port is a real-world test of Jeka. It shows what Jeka is missing to build popular projects and gives a ready-made benchmark against Maven or Gradle.

Arguments (optional): a GitHub repo `owner/name` to port directly, or a number of projects to port (default 1).

## Prerequisites

Check before starting, and stop with a clear message if one is missing:
- `gh auth status` succeeds and the account can create repos in the `jeka-dev` org.
- `jeka --version` works.
- `mvn` or `gradle` is available (or the project's own `mvnw` / `gradlew` wrapper will be used).
- `hyperfine` is optional; if absent, time builds with a simple loop.

## 1. Pick a candidate

Skip this step if a repo was passed as an argument.

1. List what is already ported:
   `gh repo list jeka-dev --limit 500 --json name -q '.[].name' | grep '^port-'`
2. Search popular Java repos:
   `gh search repos --language=java --sort=stars --order=desc --limit 50 --json fullName,stargazersCount,pushedAt,isArchived`
3. Keep a candidate only if:
   - not archived, pushed in the last 12 months;
   - not already ported (`port-<name>` absent);
   - it has a `pom.xml` or `build.gradle` / `build.gradle.kts` at the root (check with `gh api repos/<owner>/<repo>/contents`);
   - preferably a single module or a few modules; note it if it is a large multi-module build.
4. Prefer variety over raw stars: alternate Maven and Gradle, libraries and Spring Boot apps, small and large builds.
5. Tell the user which project was chosen and why, in one or two lines.

## 2. Fork into jeka-dev

```
gh repo fork <owner>/<repo> --org jeka-dev --fork-name port-<repo> --clone --default-branch-only
cd port-<repo>
git checkout -b jeka-build
```

## 3. Build it with the original tool first

Run the original build once (skip tests first if they are slow or need external services) and note:
- the exact command used (e.g. `./mvnw -q package -DskipTests`, `./gradlew assemble`);
- whether it succeeds, and the JDK version it needs.

If the original build fails, try a fix only if it is trivial (JDK version); otherwise pick another candidate.

## 4. Add the Jeka build

Read the Maven or Gradle build carefully and reproduce it with Jeka, keeping the original build files in place so both builds can coexist.

- Start from Jeka's own scaffolding (`jeka project: scaffold`) and the Jeka docs at https://jeka-docs.readthedocs.io/ — check `jeka project: --doc` for available options rather than guessing.
- Map: Java version, dependencies and scopes, repositories, source/resource layout, annotation processors, compiler options, test setup, packaging (jar, fat jar, Spring Boot), modules.
- Prefer declarative configuration (`jeka.properties`, dependencies file) and use `jeka-src` code only for what can't be declared.
- Iterate until `jeka project: pack` (and tests, if the original build runs them) succeeds, or until a real blocker is found.

Never patch around a Jeka gap silently: every workaround and every blocker goes in the report.

## 5. Compare the JARs

Build every module with both tools, then compare the JARs by pairs (original first):

`python3 <jeka repo>/.claude/skills/port-project/compare_jars.py --json jars.json <original.jar> <jeka.jar> ...`

Fix or explain every difference in the report. Write "same JARs" only when the script reports none.

To publish a port as the proof that an agent can migrate a build, don't use this skill: follow [PROTOCOL.md](PROTOCOL.md).

## 6. Benchmark

Compare equivalent tasks (same scope: compile + package, tests skipped or included in both):

```
hyperfine --warmup 1 --runs 5 \
  --prepare '<clean command for tool>' \
  '<original build command>' \
  'jeka project: pack'
```

Measure at least: clean build, and incremental build with no change. Record JDK, OS, and machine.

## 7. Write the report

Create `JEKA_PORT.md` at the repo root:

```
# Jeka port of <owner>/<repo>

Upstream: <url> (commit <sha>) — original tool: Maven|Gradle
Status: builds | builds with workarounds | blocked

## How to build
jeka project: pack

## Gaps found in Jeka
- <missing feature or bug> — impact, workaround used (if any)

## JARs compared with the original build
<differences, each one explained, or none>

## Benchmark
| Scenario | Maven/Gradle | Jeka |
|---|---|---|

## Notes
```

## 8. Publish

```
git add -A
git commit -m "Add Jeka build"
git push -u origin jeka-build
```

Then make `jeka-build` the default branch of the fork:
`gh repo edit jeka-dev/port-<repo> --default-branch jeka-build`

## 9. Wrap up

Give the user a short summary: project, status, top gaps, benchmark headline, repo URL.

For each real Jeka gap, propose an issue for `jeka-dev/jeka` (title + short body) and ask before creating it — never open issues without the user's go-ahead.

## Porting several projects

If asked for more than one project, pick the candidates first, then port each one in its own subagent (one subagent per project, each following steps 2–8), and finish with a combined summary of gaps, grouped by how many projects hit each one.
