---
description: "Build a Docker image of an application, compile it to a GraalVM native executable, and build a small native image."
---

# Docker and Native Images

These recipes work in project mode (`project` KBean) and jeka-src mode (`jekasrc` KBean). The settings are listed in the
[Docker KBean](../reference/kbeans-docker.md) and [Native KBean](../reference/kbeans-native.md) references.

## Build a Docker Image

With Docker running:

```bash
jeka docker: build
```

JeKa generates a Dockerfile in `jeka-output`, builds the image into the local Docker daemon, and prints the command to
run it:

```text
Run docker image with: docker run --rm -p 8080:8080 myweb:latest
```

The image holds the compiled classes and the dependency jars, in separate layers, not the JAR file. `docker: build`
compiles only when there are no compiled classes yet: after changing the code, run `jeka project: compile docker: build`.

## Name the Image

By default, the image is named after the module id (`org.example:my-app` gives `org.example-my-app`), or after the base
directory when there is none. The tag is the version, or `latest` for a snapshot. To choose the name:

```properties title="jeka.properties"
@docker.jvmImage.name=registry.example.com/my-app:1.0.0
```

## Compile a Native Executable

```bash
jeka native: compile
```

JeKa compiles the code if needed, downloads GraalVM if needed, and creates the executable in `jeka-output`, named as the
JAR without `.jar`. It applies the GraalVM reachability metadata of the libraries, as the GraalVM Maven and Gradle
plugins do.

`jeka -p` then runs the native executable instead of the JAR. If the application reads resources (icons, configuration
files) at runtime, include them:

```properties title="jeka.properties"
@native.includeAllResources=true
```

## Build a Native Docker Image

```bash
jeka docker: buildNative
```

The image runs the native executable: smaller, and faster to start. It is named as the JVM image, prefixed with
`native-`.

## Use a Distroless Base Image

To reduce the size of a native image further, use a distroless base image. These images have no libc: link the
executable statically.

```properties title="jeka.properties"
@native.staticLink=MUSL
@docker.nativeImage.base=gcr.io/distroless/static-debian12:nonroot
```

## Build an Image from a Remote Repository

`-r` builds the image of an application from its Git repository, without cloning it yourself:

```bash
jeka -r https://github.com/jeka-dev/demo-cowsay docker: build
jeka -r https://github.com/jeka-dev/demo-cowsay docker: buildNative
```
