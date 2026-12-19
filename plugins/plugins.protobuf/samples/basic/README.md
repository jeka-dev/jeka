# Protobuf sample

Compiles `proto/searchRequest.proto` with the protobuf plugin of this repo: the plugin downloads the official
`protoc` of the running platform, and adds `protobuf-java` of the same version to the dependencies.

Build the plugin first (`plugins/plugins.protobuf/jeka-output/dev.jeka.protobuf-plugin.jar`).

## Generate code

```shell
jeka project: generateSources
```

The Java sources are generated in `jeka-output/generated-sources/java/protobuf`.

## Build and run

```shell
jeka project: pack
```
