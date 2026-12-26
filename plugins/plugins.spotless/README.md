<img src="../../docs/images/plugins/spotless.png" alt="Spotless + JeKa" width="360">

# Spotless Plugin for JeKa

Checks and fixes the formatting of the Java sources of a project with [Spotless](https://github.com/diffplug/spotless),
as the Spotless Maven and Gradle plugins do:

- a code formatter: [google-java-format](https://github.com/google/google-java-format) (default) or
  [palantir-java-format](https://github.com/palantir/palantir-java-format);
- unused imports removed, imports ordered;
- a license header at the top of each file;
- no trailing whitespace, one final newline.

It covers the Java files of the main and test sources. spotless-lib and the formatter are downloaded at first use, and
run isolated from the build classpath.

## Configure

In `jeka.properties`:

```properties
jeka.classpath=dev.jeka:spotless-plugin
@spotless=on
```

`@spotless=on` [initializes the
plugin](https://jeka-dev.github.io/jeka/concepts/kbean-lifecycle/#which-kbeans-are-initialized) automatically, on every
run of `jeka`: `spotless: check` also runs with the quality checks of the project, so that `jeka project: checkQuality`
and `jeka project: build` fail on an unformatted source.

Then:

```shell
jeka spotless: check    # fails if a source is not formatted, and lists the files to format
jeka spotless: apply    # formats the sources
```

To choose the steps:

```properties
@spotless.formatter=PALANTIR
@spotless.formatterStyle=AOSP
@spotless.importOrder=java,javax,org,com,
@spotless.licenseHeaderFile=license-header.txt
```

## Properties

| Property | Description | Default |
|---|---|---|
| `formatter` | `GOOGLE` (google-java-format), `PALANTIR` (palantir-java-format) or `NONE`. | `GOOGLE` |
| `formatterVersion` | Version of the formatter. | chosen by spotless-lib |
| `formatterStyle` | `GOOGLE` or `AOSP` for google-java-format; `PALANTIR`, `GOOGLE` or `AOSP` for palantir-java-format. | the formatter's default |
| `removeUnusedImports` | Removes the unused imports. | `true` |
| `importOrder` | Import groups, as comma-separated package prefixes. A trailing comma (empty prefix) places the other imports: `java,javax,` puts `java.*`, then `javax.*`, then the others. | the formatter's order |
| `licenseHeader` | License header each file must start with, as a comment. It replaces what comes before `package`. `$YEAR` is replaced with the current year. | |
| `licenseHeaderFile` | File holding the license header, relative to the base directory, when `licenseHeader` is empty. | |
| `trimTrailingWhitespace` | Removes trailing whitespace. | `true` |
| `endWithNewline` | Makes each file end with exactly one newline. | `true` |
| `lineEnding` | `PRESERVE` (each file keeps its own), `UNIX`, `WINDOWS` or `PLATFORM_NATIVE`. | `PRESERVE` |
| `spotlessVersion` | Version of `com.diffplug.spotless:spotless-lib`. | `4.12.0` |

The encoding is the source encoding of the project (`UTF-8` by default). Run `jeka spotless: --doc` to list the
properties.

## Programmatic use

```java
@JkPostInit
private void postInit(ProjectKBean projectKBean) {
    JkProject project = projectKBean.project;
    JkSpotless spotless = JkSpotless.of(project.dependencyResolver)
            .setFormatter(JkSpotless.Formatter.PALANTIR)
            .setImportOrder(List.of("java", "javax", ""));
    project.qualityCheck.add("spotless", () -> {
        List<Path> dirtyFiles = spotless.check(JkSpotless.javaSources(project));
        // ...
    });
}
```

`JkSpotless.check(files)` returns the files that are not formatted, `JkSpotless.apply(files)` formats them and
returns those that changed.

## Sample

[samples/basic](samples/basic): a project checked with google-java-format, an import order and a license header.
