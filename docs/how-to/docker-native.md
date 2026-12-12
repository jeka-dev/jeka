---
description: "Compile an application to a GraalVM native executable and package it as a Docker image."
---

# Docker and Native Images

These recipes work for projects (`project` KBean) and base mode (`base` KBean). The reference is in the
[Native KBean](../reference/kbeans-native.md) and [Docker KBean](../reference/kbeans-docker.md) pages.

## Native Compilation

JeKa makes it easy to compile your application into a standalone native executable using GraalVM.

To compile to native, execute:

```bash
jeka native: compile
```

Once compiled, running `jeka --program ...` will automatically use the native executable instead of the JVM.

!!! note
    If your application requires resources (like icons or config files) at runtime, you might need to set:
    ```properties title="jeka.properties"
    @native.includeAllResources=true
    ```

To always trigger a native build when running the application, add this to your `jeka.properties`:

```properties title="jeka.properties"
jeka.program.build=native: compile
```

## Dockerization

You can package your application into a Docker image with a single command:

```bash
jeka docker: build
```

This builds the image and registers it with your local Docker daemon. The console output will provide the exact command to run your new image.

To create an even smaller, faster-starting image using your native executable, run:

```bash
jeka docker: buildNative
```

## Use a Distroless Base Image

To reduce a Docker native image size, use a distroless base image. The native executable must be statically linked as libc is unavailable in such distributions. Configure it as follows:
```properties title="jeka.properties"
@native.staticLink=MUSL
@docker.nativeBaseImage=gcr.io/distroless/static-debian12:nonroot
```

## Build an Image from a Remote Repository

JeKa can create Docker images directly from remote application sources.

**Create a JVM image:**
```bash
jeka -r https://github.com/jeka-dev/demo-cowsay docker: build
```

**Create a native image:**
```bash
jeka -r https://github.com/jeka-dev/demo-cowsay docker: buildNative
```
