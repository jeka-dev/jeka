---
name: release-prep
description: Prepares a JeKa release - runs every JeKa test, the docs build, the samples of the docs and the external plugins on the release candidate, fixes the regressions found, and drafts the release notes - then reports go / no-go. Upgrades the third-party versions first only when asked. Never creates the release. Use before releasing JeKa. Arguments (optional) - the version to release (otherwise proposed), `upgrade` to also upgrade the third-party versions, and `skip=<steps>` (e.g. `skip=samples,plugins`) to leave out steps.
---

# Release preparation

You orchestrate the checks to run before a JeKa release. The agents don't talk to each other: you pass each one what it
needs, in its prompt, as they start with no memory of this conversation. Follow `.claude/RULES.md` yourself for the
steps you run.

The result is a **go / no-go report** and a **release notes PR** left open. You never tag, publish, create the GitHub
release or merge the release notes: the user does, after reading the report.

Steps: `checks`, `upgrade`, `build`, `docs`, `samples`, `plugins`, `fix`, `notes`. `upgrade` is optional: run it only if
the arguments include `upgrade`, otherwise report it as "not requested". Leave out the steps named in `skip=`, and say in
the report which were skipped: a skipped check is not a passed one.

Chain the steps without asking for a go, except where a step below says to ask. Stop only on an error that makes the
next steps pointless (no disk space, master broken), and report it.

## 0. Prepare

1. Create a scratch directory for this run, `<run>`, and a **reports directory** in the repo,
   `.claude/reports/<yyyy-mm-dd>-release-prep/` (ignored by Git; add `-2`, `-3`... if it exists). Copy every agent report
   there, as written, as soon as you get it. Don't rewrite what an agent found: hand over its words or the path of its
   report.
2. `git fetch` the JeKa repo. Note the **last release**, the latest tag (`git tag --sort=-creatordate | head -1`), and
   the commits since then (`git log <tag>..origin/master --oneline`). No commit since the last tag: stop, there is
   nothing to release.
3. Run `df -h`: stop below 15 GB free (the full build, the samples and the plugins each need several GB).

## 1. Checks

Quick checks, reported as they are, none of them blocks the next steps:

- **CI of master**: `gh run list --branch master --limit 3`. The latest run must be green.
- **Open PRs**: `gh pr list`. List them: the user decides whether one must land before the release.
- **Known bugs**: read `KNOWN_BUGS.md` on `origin/master`. List the entries that a user would hit on a common path
  (default engine, `project:` build, scaffolding) as candidate blockers.

## 2. Upgrade (optional)

Only if the arguments include `upgrade`. Otherwise go to step 3: the release keeps the third-party versions of `master`.

Launch the `tech-version-upgrader` agent, in the foreground. Its prompt gives:
- "Check every technology of your scope. Merge what your rules allow, leave the rest open.";
- its scratch directory, `<run>/upgrade`;
- "End your report with the parts required by `.claude/RULES.md`."

Write its report to the reports directory as `upgrade.md`.

If it left PRs open (major bumps, default-version changes), **ask the user** which to merge before going on, with one
question listing them, its recommendation for each, and "none". Merge the chosen ones as the "Merging" part of
`.claude/RULES.md` says: the user's answer is the go. Note the others as not in this release.

## 3. Build

The **release candidate** is the up-to-date `origin/master`, after step 2 if it ran. Note its commit: every later step
runs on it.

In a clone `<run>/build/jeka` of that commit, with `JEKA_USER_HOME=<run>/home` as `.claude/RULES.md` says:

1. `bash bootstrap.sh project: pack --clean`, then put `<run>/build/jeka/core/jeka-output/distrib/bin` first on PATH.
2. From the repo root, with `JEKA_RUN_SLOW_TEST=true`, the full build:
   `jeka project: test pack e2eTest jekasrc: test build: enrichMkDocs maven: publishLocal --stacktrace`.
   No `--clean`: the bootstrap of step 1 already built from scratch, and `--clean` would delete `core/jeka-output`, which
   holds the distrib running this build (the compilation of `core/jeka-src` then fails on missing packages).
   It runs the unit, integration and end-to-end tests of core and of every bundled plugin, and publishes the candidate
   `dev.jeka:*` artifacts to the JeKa local repository of `<run>/home`. Run it in the background: it takes a long time.
3. Note the **candidate version** (`jeka --version`) and the **candidate distrib**,
   `<run>/build/jeka/core/jeka-output/distrib`.
4. Start the **Windows** tests on GitHub Actions, the only place they run: `gh workflow run windows.yml --ref master`,
   then note the run id (`gh run list --workflow windows.yml --limit 1`). Check that its head commit is the candidate.
   It takes up to two hours: don't wait for it here, check it before the final report
   (`gh run view <id>`; `gh run view <id> --log-failed` on a failure). A failure is a Windows regression, unless it is
   already in `KNOWN_BUGS.md`; a run still going at the end is reported as "not finished", not as passed.

A failure caused by the network (an HTTP 429 or 5xx from Maven Central, a timeout) is rerun once; if it fails again,
report it as such, not as a regression. Any other failure is a **regression**: note the test, the error and the log path.

Keep the clone and `<run>/home` until the end: steps 5 to 7 use them.

## 4. Docs

With the candidate on PATH, from the clone root: `zensical build --strict -f jeka-output/mkdocs/mkdocs.yml` on the docs
generated by `build: enrichMkDocs` (see `.claude/skills/doc-cycle/SKILL.md`, step 0). Every warning (broken link, missing
page) is a finding. If `zensical` is missing, install it in a venv of `<run>` (`pip install
--require-hashes --only-binary :all: -r .github/workflows/requirements.txt`), never in the user's environment.

Then check the guide for AI agents shipped in the candidate distrib (`doc/llms-full.txt`, issue #677), with the network
blocked: `HTTPS_PROXY`, `HTTP_PROXY`, `https_proxy` and `http_proxy` set to `http://127.0.0.1:9`, from an empty
directory:

- `jeka --help` mentions `jeka --llms`;
- `jeka --llms` prints the summary, with the candidate version and the topics of the `mkdocs.yml` nav;
- `jeka --llms kbeans-project` prints that page, which points to `jeka project: --doc`; `jeka --llms-full` prints all
  the pages;
- every `(jeka --llms <topic>)` link of `--llms-full` names a topic of the summary, and no link points to the Markdown
  sources on the web.

A failure is a blocker, as a broken docs build.

## 5. Samples and plugins, on the candidate

Launch the `sample-maintainer` and `plugin-developer` agents **in parallel** (one message, two Agent calls). Both
normally work on the latest JeKa *release*: for this run, they work on the candidate, in **validation mode**. Their
prompts give:

- "Validation mode for the JeKa release <candidate version>: run on the release candidate, not on the latest release.
  Don't change, commit or push anything: report only. This run asks for less than your usual rights.";
- how to run the candidate: in their own isolated `JEKA_USER_HOME`, set `jeka.distrib.location=<candidate distrib>` in
  its `global.properties`, so that every `jeka` command uses the candidate whatever the `jeka.version` of the project,
  and copy the JeKa local repository of `<run>/home` into it, so that `dev.jeka:*` plugins without version resolve to the
  candidate. Check it on the first project (`jeka --version`, and the plugin jar resolved with `--verbose`); if the
  candidate is not the one used, stop and report it;
- for each failure, its cause: **JeKa** (works on the last release, fails on the candidate: a regression), the sample or
  plugin itself, or the environment (network, credentials, Docker);
- their scratch directories, `<run>/samples` and `<run>/plugins`;
- for `sample-maintainer`: "all the samples of `docs/examples.md`";
- for `plugin-developer`: "all the external plugins: run their samples and tests on the candidate, with the latest
  released version of each plugin, as users will after upgrading JeKa";
- "End your report with the parts required by `.claude/RULES.md`."

Write their reports to the reports directory as `samples.md` and `plugins.md`.

## 6. Fix the regressions

Collect the regressions of steps 3 to 5, caused by JeKa. None: go to step 7.

1. Record them in `KNOWN_BUGS.md` as `.claude/skills/sample-cycle/SKILL.md` does in its step 2, on a branch
   `known-bugs/release-<candidate version>`, with a PR you merge.
2. Launch the `known-bug-fixer` agent, in the foreground, on those entries only, with the reports of the steps that
   found them. Write its report as `fixer.md`.
3. If it merged fixes, the candidate changed: run step 3 again on the new `origin/master`, then only the checks of
   steps 4 and 5 that failed. Once only: a regression still there after that is a blocker.

## 7. Release notes

**Version**: the argument, or propose one from the last release: the next patch version (`0.11.74` → `0.11.75`), or
the next minor one (`0.11.x` → `0.12.0`) if a change requires users to act (removed API, changed default). Say why in
the report: the user decides.

In a clone `<run>/notes/jeka` of the candidate commit, on a branch `release-notes/<version>`, edit `release-notes.md` as
the previous release did (`git log -p -1 --grep "release notes" -- release-notes.md`):

1. Rename `# Next release` to `# <version>`.
2. Compare its entries with what landed since the last tag: the commits (`git log <tag>..HEAD`) and their PRs
   (`gh pr view <n>`). Add what users see and is missing (features, behaviour changes, default version bumps, from step 2
   or merged since the last tag, fixes of user-visible bugs); leave out internal changes (agents, CI, refactoring). Don't
   reword the existing entries.
3. Start with a short summary of the release, in two or three lines.
4. **Upgrade notes**: every change that may need action from users, with what to do. Take the breaking changes from the
   PRs and the reports (e.g. `upgrade.md`, if step 2 ran).
5. Add, as written, the lines listed under "Pending release notes" in the git-ignored `SECURITY_AUDIT.md` of the
   user's checkout, if any. Don't add anything else from that file. Tell the user in the report, so that they remove
   them from there once released.
6. Keep the sections and style of the previous releases.

Commit `Prepare the <version> release notes`, push, and open a PR. **Don't merge it**: the user reviews it.

## Final report

1. **Verdict**: **GO** if every step run passed, otherwise **NO-GO** with the blockers. Then a table: step, result
   (passed / failed / skipped / not requested / not run), details or report path. The Windows run of step 3 has its
   own row, with its URL.
2. **Candidate**: commit, version, and the technologies upgraded in step 2 (from `upgrade.md`), or "upgrade not
   requested".
3. **Blockers**: the regressions still there, the candidate blockers of `KNOWN_BUGS.md`, the failed checks.
4. **Not blocking**: failures caused by a sample or plugin itself, or by the environment. Point out those to handle
   after the release.
5. **Decisions needed** and **PRs left open**, from all the steps, in one list, starting with the release notes PR and
   the version.
6. **To release**, only on GO: the steps the user runs, without running them yourself:
   1. merge the release notes PR;
   2. create the release from the GitHub Releases UI: tag `<version>` on `master`, title `<version>`, the release notes
      section as description. The CI then builds and publishes to Maven Central;
   3. once it is on Maven Central (`https://repo1.maven.org/maven2/dev/jeka/jeka-core/maven-metadata.xml`), move the
      samples and external plugins to it: `/sample-cycle`, and `plugin-developer` in its "update to a new JeKa release"
      mode.
7. Scratch directories kept, if any, and the Docker images left.
8. The path of the reports directory.

Before reporting, delete the clones and isolated homes of `<run>` except those still needed (an open branch, a failure
to investigate). Keep the reports directory: only the user deletes it.

End with `KNOWN_BUGS.md: <what changed>`.
