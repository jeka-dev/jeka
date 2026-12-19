---
description: "Set the version of a project, infer it from Git tags and branches, and release by pushing a tag."
---

# Versioning with Git

The version names the artifacts and goes into the published POM. Set it by hand, or let JeKa infer it from Git.

## Set the Version by Hand

```properties title="jeka.properties"
@project.moduleId=org.example:my-app
@project.version=1.0.0-SNAPSHOT
```

The `jekasrc` KBean has no `version` field: use Git versioning, or `@maven.pub.version` to publish.

## Infer the Version from Git

```properties title="jeka.properties"
@project.gitVersioning.enable=true
```

Use `@jekasrc.gitVersioning.enable=true` in jeka-src mode. The version then depends on the commit you build:

| Git state | Version | Example |
|---|---|---|
| Commit tagged, workspace clean | The tag | `1.2.3` |
| Commit tagged, uncommitted changes | As not tagged: `<branch>-SNAPSHOT` on a branch | `master-SNAPSHOT` |
| On a branch | `<branch>-SNAPSHOT`, `/` replaced by `-` | `master-SNAPSHOT`, `feat-x-SNAPSHOT` for `feat/x` |
| Detached HEAD, not tagged | `<short commit hash>-SNAPSHOT` | `3f2a91c-SNAPSHOT` |

For tags such as `v1.2.3`, set the prefix to remove: `@project.gitVersioning.tagPrefix=v`. The JAR manifest also gets
`Git-commit` (prefixed with `dirty-` when the workspace has changes) and `Git-branch`.

To check the inferred version, run `jeka maven: info`, which shows it as `Published Version`. `jeka project: info`
shows it as `UNSPECIFIED (defaulted to <inferred version>)`: no version is set by hand, and Git gives it.

The directory must be in a Git repository with at least one commit; otherwise commands fail with:

```text
ERROR: Git versioning needs a Git repository with at least one commit in <dir>. Commit, or disable Git versioning.
```

In a multi-module build, set `@maven.pub.gitVersioning.enable=true` in the parent `jeka.properties`: see
[Multi-Module Builds](multi-module.md).

## Release by Pushing a Tag

With Git versioning, releasing is tagging. The `git` KBean shows what changed since the last tag:

```bash
jeka git: lastTag lastCommitMessages
```

Then tag the current commit and push the tag to `origin`:

```bash
jeka git: tagRemote
```

It shows the existing tags and asks for the new one. It stops if there are uncommitted changes, or if the branch is
not in sync with its remote. A CI job triggered by the tag then builds and publishes the version. `lastTag` and
`lastCommitMessages` need at least one tag reachable from the current branch.

To move a `latest` tag to the current commit, locally and on `origin`: `jeka git: moveLatest`.
