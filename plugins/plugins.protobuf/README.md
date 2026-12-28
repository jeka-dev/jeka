<img src="../../docs/images/plugins/protobuf.png" alt="Protobuf + JeKa" width="360">

# Protobuf Plugin for JeKa

Compiles Protocol Buffers (`.proto`) files to Java sources, with the official `protoc` compiler.

- Downloads the `protoc` executable of the running platform from Maven Central
  (`com.google.protobuf:protoc:<version>:<platform>@exe`), and caches it in `[JEKA CACHE]/protoc`.
- Adds `com.google.protobuf:protobuf-java` to the compile dependencies, with the same version as `protoc`
  by default, so that the generated code and its runtime match.
- Fails the build when `protoc` fails, showing its output, or when no `protoc` is published for the platform.

Supported platforms are those Maven Central publishes `protoc` for: Linux (`x86_64`, `aarch_64`, `x86_32`,
`ppcle_64`, `s390_64`), macOS (`x86_64`, `aarch_64`) and Windows (`x86_64`, `x86_32`).

**This KBean post-initializes the following KBeans:**

| Post-initialised KBean | Description                     |
|------------------------|---------------------------------|
| ProjectKBean           | Generates Java sources from the `.proto` files before each compilation of the project, and adds `protobuf-java` to its compile dependencies. |


**This KBean exposes the following fields:**

| Field                       | Description                                                                                                                                                                                                                 |
|-----------------------------|-----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| protoPath [String]          | The path (relative to project root) of directory containing the proto files. Default: `src/main/proto`.                                                                                                                     |
| protobufVersion [String]    | The version of `com.google.protobuf:protobuf-java` to include in compile-time dependencies. If empty, this dependency won't be included automatically. Default: `4.36.2`.                                                   |
| protocVersion [String]      | The version of `com.google.protobuf:protoc` (e.g. `4.36.2`; a protoc release version as `36.2` is accepted too). If empty (the default), it is the same as `protobufVersion`, or `4.36.2` if that one is empty too.          |
| extraProtocOptions [String] | Extra options to pass to protoc (see `protoc --help`), e.g. `--experimental_allow_proto3_optional`. `--include_std_types` adds the well-known types (`google/protobuf/*.proto`, taken from `protobuf-java`) to the proto path. |


Resources:
  - Source Code: [Visit here](src/dev/jeka/plugins/protobuf/ProtobufKBean.java).
  - How to use Protocol Buffers: [Visit here](https://protobuf.dev/)
  - Versions of protoc: [Maven Central](https://repo1.maven.org/maven2/com/google/protobuf/protoc/)

## Initialization

**Required.** The plugin has no effect on the build until it is initialized. Having it in `jeka.classpath`, or setting its
properties, is not enough. Either:

- add `@protobuf=on` to *jeka.properties*, to [initialize it](https://jeka-dev.github.io/jeka/concepts/kbean-lifecycle/#which-kbeans-are-initialized) on every run of `jeka`;
- or name it on the command line, to initialize it for that run only: `jeka project: compile protobuf:`.

| Command | Without initialization | With initialization |
|---|---|---|
| `jeka project: compile` | Ignores the `.proto` files: code using the generated classes doesn't compile. | Generates the Java sources from the `.proto` files, then compiles them. Adds `protobuf-java` to the compile dependencies. |

## Configure Example

```properties
jeka.classpath=dev.jeka:protobuf-plugin
@protobuf=on

# Optional properties
@protobuf.protoPath=src/main/proto
@protobuf.protobufVersion=4.36.2
# Needed if your .proto files import google/protobuf/*.proto
@protobuf.extraProtocOptions=--include_std_types
```

`@protobuf=on` is required: see [Initialization](#initialization).

Then `jeka project: compile` generates the Java sources in `jeka-output/generated-sources/java/protobuf`, and
compiles them with the project.

## Programmatic Usage

Configure a project as follows :

```java
JkProject project = myProject();
JkProtobuf.of()
        .setProtobufVersion("4.36.2")   // protoc uses the same version
        .configure(project); // Adds the default protobuf source generator to the project.
```

To run protoc directly, use `JkProtoc`:

```java
JkProtoc.ofJava(Paths.get("jeka-output/generated-sources/protobuf"))
        .setProtocVersion("4.36.2")
        .compile(Paths.get("src/main/proto"));
```

## Changes

Since the release following JeKa 0.11.75, the plugin runs the official `protoc` executables instead of `com.github.os72:protoc-jar`,
which is no longer maintained:

- `protocVersion` is now a version of `com.google.protobuf:protoc`. Its default is the `protobufVersion`
  (`4.36.2` by default), instead of `3.11.4`. Versions of protoc-jar were protoc versions, so a value set before
  still selects the same protoc, if Maven Central publishes it for your platform: for macOS on Apple silicon,
  from 3.17.3.
- The default `protobufVersion` is now `4.36.2` (was `3.25.9`). To keep 3.x, set `@protobuf.protobufVersion=3.25.9`:
  protoc follows it.
- The protoc-jar option `-v<version>`, in `extraProtocOptions`, still works but is deprecated: set `protocVersion`.
- `JkProtoc.setProtocJarVersion`, `JkProtocSourceGenerator.setProtocJarVersion` and `JkProtoc.PROTOC_JAR_VERSION`
  are deprecated: use `setProtocVersion` and `JkProtoc.DEFAULT_VERSION`.
- A failure of protoc now fails the build with protoc's output. Before, protoc-jar could exit with 0 without
  generating anything when it had no protoc for the platform.

## Example

[`samples/basic`](samples/basic) is a complete project using this plugin, run by the build of JeKa (`SamplesTest`).
