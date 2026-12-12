---
description: "The git KBean: shows the commits since the last tag and pushes release tags."
---

# Git KBean

<!-- header-autogen-doc -->

[`GitKBean`](https://github.com/jeka-dev/jeka/blob/master/core/src/main/java/dev/jeka/core/tool/builtins/tooling/git/GitKBean.java) provides command combos such as:

- Displaying a list of commit messages since the last tag.
- Pushing remote tags with guards to ensure the local workspace is clean.

## Usage

| Command | What it does |
|---|---|
| `jeka git: lastTag lastCommitMessages` | Shows the last tag and the commit messages since. |
| `jeka git: tagRemote` | Asks for a tag, creates it on the current commit and pushes it, if the workspace is clean and in sync. |
| `jeka git: moveLatest` | Moves the `latest` tag to the current commit, locally and on `origin`. |

To release by tagging, and to infer the project version from Git (`gitVersioning`, which doesn't need this KBean), see
[Versioning with Git](../how-to/versioning.md). To run other Git commands from Java, see the [Git API](api-git.md).

## Summary

<!-- body-autogen-doc -->


