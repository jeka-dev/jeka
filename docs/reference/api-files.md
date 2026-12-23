---
description: "File API of the Build Library: path trees, matchers, zip files, and checksums to skip work when inputs are unchanged."
---

# Files API

File manipulation is a key aspect of software development.  
Jeka extends the *java.nio.file* API by introducing additional concepts to offer a powerful and fluent API for performing common tasks with minimal effort.  

The *file-api* classes are located in the `dev.jeka.core.api.file` package. Visit the [Javadoc](https://jeka-dev.github.io/jeka/javadoc/dev/jeka/core/api/file/package-summary.html).

## `JkPathFile` 
A simple wrapper for files (not folders). It provides copying, interpolation, checksum, deletion and creation methods.

```java title="Example"
JkPathFile.of("my-new-file.txt")
    .fetchContentFrom("https://www.bgreco.net/fortune.txt")
    .copyToDir(Paths.get("my-folder"));
```

## `JkPathTree`
An Immutable root folder along a `PathMatcher` providing operations to copy, navigate, zip, iterate, or watch.
This is a central class in Jeka API.

```java title="Examples"

// copies all non java source files to another directory preserving structure
JkPathTree.of("src").andMatching(false, "**/*.java").copyTo(Paths.get("build/classes"));

// One liner to zip an entire directory
JkPathTree.of("build/classes").zipTo(Paths.get("mylib.jar"));

// Traverse the tree breadth first (as opposed to depth first) 
JkPathTree.of("build/classes").streamBreadthFirst().forEach(file -> System.out.println(file));

// Checksum of file paths and contents, to tell whether the tree changed (see below)
String md5 = JkPathTree.of("src/main/java").checksum("MD5");
```


## Skip work when inputs are unchanged

`JkPathTree.checksum(algorithm)` digests the relative paths and contents of the files of a tree (in path order, so the
result is stable across runs), `JkPathTreeSet.checksum(algorithm)` does the same for several trees, and
`JkPathFile.checksum(algorithm)` for a single file. Timestamps and the root location are ignored.

Use them for up-to-date checks, e.g. in a plugin generating sources from a spec file, so that the generation is skipped
when nothing changed. Store the checksum in the `.jeka-work` folder of the base dir, not in `jeka-output`, as JeKa
does for its own checks. Include every input in the checksum, including the tool version and its options.

```java title="Example"
JkPathFile stamp = JkPathFile.of(baseDir.resolve(".jeka-work/my-generator.checksum"));
String checksum = JkPathTree.of(specDir).checksum("SHA-256") + generatorVersion + options;
boolean upToDate = stamp.exists() && checksum.equals(stamp.readAsString()) && Files.exists(outputDir);
if (!upToDate) {
    stamp.deleteIfExists();   // no stamp left if generation fails
    generate(specDir, outputDir);
    stamp.write(checksum);
}
```

`.jeka-work` survives `--clean`, which deletes only `jeka-output`: in the example above, an `outputDir` located in
`jeka-output` is generated again after a `--clean`. If the work is expensive, keep a copy of its result in `.jeka-work` too,
in a folder named after your tool (e.g. `.jeka-work/my-generator/`), and restore it from there. `--clean-work` (`-cw`)
deletes this cache. In Java code, the folder name is `JkLocator.JEKA_WORK_PATH`.

`JkProject` already skips Java compilation when its inputs are unchanged (see the
[Project KBean](kbeans-project.md#common-options)): generated sources that are rewritten identically don't trigger a
compilation.

## `JkPathSequence` 
An Immutable sequence of `java.nio.file.Path` providing methods for filtering or appending.
```java title="Example"
URL[] urls = JkPathSequence.of(paths)
                .and(embeddedLibs)
                .toUrls();
```

## `JkPathMatcher`
An immutable `java.nio.file.PathMatcher` based on `java.nio.file` glob pattern or regexp.
  Used by `JkPathTree` to filter in/out files according name patterns.



## `JkZipTree` 
Same as `JkPathTree` but using a zip file instead of a directory. It allows you to manipulate a zip file
  as a regular folder. Close it after use, in a try-with-resources statement: see
  [Extract Files from a Zip](../how-to/customize-build.md#extract-files-from-a-zip).

## `JkPathTreeSet` 
An Immutable set of `JkPathTree`. Helpful to define a set of sources/resources and create jar/zip files.

## `JkResourceProcessor` 
A mutable processor for copying a set of files, preserving the structure and
  replacing some texts with others. Typically used for replacing tokens `${server.ip}` with an actual values.

