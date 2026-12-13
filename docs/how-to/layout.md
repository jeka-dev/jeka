---
description: "Change the source layout of a project: a flat src/test layout, or extra source and resource folders."
---

# Project Layout

By default, a project has the layout of Maven and Gradle: `src/main/java`, `src/main/resources`, `src/test/java` and
`src/test/resources`. These recipes change it. The layout fields are listed in the
[Project KBean reference](../reference/kbeans-project.md).

## Use a Flat Layout

If you prefer a flatter structure, scaffold the project with the `SIMPLE` style:

```bash
jeka project: scaffold layout.style=SIMPLE layout.mixSourcesAndResources=true
```

This results in a simpler layout:
```text
.
├── src       <- Java code and resources mixed
├── test      <- Test code and resources mixed
```

and adds these properties:
```properties title="jeka.properties"
@project.layout.style=SIMPLE
@project.layout.mixSourcesAndResources=true
```

To convert an existing project, add these properties and move the files: *src/main/java* and *src/main/resources* to *src*, 
*src/test/java* and *src/test/resources* to *test*. Otherwise, the whole *src* directory, tests included, is compiled as production code.

## Add Source Folders

To add folders to those of the layout, as Gradle's `srcDirs +=` or Maven's `build-helper-maven-plugin` do, list
them, comma-separated and relative to the base directory:

```properties title="jeka.properties"
@project.layout.extraSources=src/main/module, src/main/generated
@project.layout.extraResources=src/main/config
@project.layout.extraTestSources=src/it/java
@project.layout.extraTestResources=src/it/resources
```

With `layout.mixSourcesAndResources=true`, the non-Java files of the extra source folders are resources too.
