---
description: "Set the version of a project, or infer it from the Git tags and branch."
---

# Versioning with Git

The version is used to name and publish the artifacts. See also the [Git KBean](../reference/kbeans-git.md).

## Set the Version

You can hardcode the version in `jeka.properties`:

```properties title="jeka.properties"
@project.moduleId=com.example:my-app
@project.version=1.0.0-SNAPSHOT
```

### Automatic Git Versioning

The recommended approach is to let JeKa infer the version from Git:

```properties title="jeka.properties"
@project.gitVersioning.enable=true
```

The project must be in a Git repository having at least one commit. Otherwise, commands fail with a bare Git error (code 128 or 129).

- If you are on a **Tag**: The version is the tag name (e.g., `1.2.3`).
- If you are on a **Branch**: The version is `[branch]-SNAPSHOT` (e.g., `master-SNAPSHOT`), with `/` replaced by `-` (`feat/x` gives `feat-x-SNAPSHOT`).
- **Metadata**: The JAR manifest will automatically include Git commit ID, branch, and "dirty" state.
