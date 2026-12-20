# Spotless plugin sample

A project whose Java sources are checked with google-java-format, an import order and a license header (see
`jeka.properties`).

Build the plugin first, from `plugins/plugins.spotless`: `jeka project: pack`. Then, from this directory:

```shell
jeka spotless: check    # fails if a source is not formatted
jeka spotless: apply    # formats the sources
jeka project: build     # the check also runs with the quality checks
```

Break the formatting of `Greeter.java` (add spaces, an unused import, remove the header) to see the check fail, and
`spotless: apply` fix it.
