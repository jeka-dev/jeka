<img src="../../docs/images/plugins/jib.png" alt="Jib + JeKa" width="360">

# Jib Plugin for JeKa

Builds container images of a JeKa project with [Jib](https://github.com/GoogleContainerTools/jib), without a Docker
daemon nor a Dockerfile. The image can be pushed to a registry, loaded in the local Docker daemon, or written to a tar file.

The image holds the runtime dependencies, resources and classes of the project (`project` or `jekasrc` KBean) in separate
layers, so that a code change only rebuilds and pushes the last layer. It runs
`java [jvmOptions] -cp /app/resources:/app/classes:/app/libs/* [mainClass]` (the project's own files first, as with the Jib Maven and Gradle plugins).

Compared to the [`docker` KBean](https://jeka-dev.github.io/jeka/reference/kbeans-docker/), which builds with a
Dockerfile and needs a Docker daemon, Jib pushes directly to a registry, which suits CI: no Docker-in-Docker. Images
are reproducible: the same inputs give the same digest.

The plugin is released with JeKa: `jeka.classpath=dev.jeka:jib-plugin` takes the version of the JeKa running it.
It embeds Jib and its dependencies (Guava, Jackson, HTTP clients...), relocated, so they don't clash with your build's
classpath. Its only dependency is `zstd-jni`, a native library that can't be relocated.

## Quick Start

```properties title="jeka.properties"
jeka.classpath=dev.jeka:jib-plugin

@project.pack.mainClass=com.acme.Main
@jib.imageName=ghcr.io/acme/$artifactId:$version
@jib.tags=latest
@jib.ports=8080
@jib.jvmOptions=-Xmx512m
@jib.env.SPRING_PROFILES_ACTIVE=prod
```

```shell
jeka jib: buildToRegistry   # pushes ghcr.io/acme/my-app:1.0 and ghcr.io/acme/my-app:latest
jeka jib: buildToDocker     # loads the image in the local Docker daemon
jeka jib: buildToTar        # writes jeka-output/jib-image.tar, for 'docker load --input'
jeka jib: info              # shows the image to build, without building it
```

No need to run `pack` before: classes are compiled if needed. Without `@jib.imageName`, `buildToDocker` and
`buildToTar` name the image as the `docker` KBean does: `acme-my-app:1.0` for the module `acme:my-app` in version `1.0`,
tagged `latest` for a snapshot version. `buildToRegistry` needs `@jib.imageName`.

The main class is detected, or set with `@project.pack.mainClass`.

## Initialization

**Not needed.** `@jib=on` changes nothing in the build. With the plugin in `jeka.classpath`, call its methods: naming it on
the command line [initializes it](https://jeka-dev.github.io/jeka/concepts/kbean-lifecycle/#which-kbeans-are-initialized).

| Command | Without initialization | With initialization |
|---|---|---|
| `jeka jib: buildToRegistry` | Builds and pushes the image, compiling the project if needed. | Same. |
| `jeka project: pack`, `project: build` | Don't build the image. | Same: build it with a `jib:` method. |

## Registry Credentials

Without credentials set, Jib uses those of the Docker configuration (`~/.docker/config.json`, written by `docker login`)
and the Docker credential helpers (`docker-credential-desktop`, `docker-credential-gcr`, ...).

To set them explicitly, as in CI, use environment variables rather than the `jeka.properties` of the project:

```shell
export JEKA_JIB_REGISTRY_USERNAME=my-user
export JEKA_JIB_REGISTRY_PASSWORD=my-token
jeka jib: buildToRegistry
```

The password is not logged. Note that `jeka jib: --doc` shows the current value of each field, the password included:
don't run it with the password set in a shared log.

For a registry using HTTP or a self-signed certificate, as a local test registry, set `@jib.allowInsecureRegistries=true`.
Jib then still refuses to send credentials over HTTP, unless you add `-DsendCredentialsOverHttp=true`.

## Base Image

The default base image is that of the `docker` KBean (`eclipse-temurin:25-jre-alpine`). Change it with
`@jib.baseImage`:

```properties
@jib.baseImage=gcr.io/distroless/java21-debian12
@jib.baseImage=docker://my-local-image:1.0     # image of the local Docker daemon
@jib.baseImage=tar://path/to/image.tar         # image saved in a tar file
```

Pin the base image with its digest (`eclipse-temurin:25-jre-alpine@sha256:...`) for reproducible builds: otherwise
Jib warns that the build may not be reproducible.

Base image layers are cached in `[jeka cache]/jib/base-image-layers` (`~/.jeka/cache` by default).

## Platforms

Jib builds for `linux/amd64` by default. To build a multi-platform image, list the platforms; the base image must
provide them:

```properties
@jib.platforms=linux/amd64 linux/arm64
```

`buildToDocker` and `buildToTar` accept one platform only: on an ARM machine, use `@jib.platforms=linux/arm64` to run
the image natively.

## KBean Fields

All fields are optional, except `imageName` for `buildToRegistry`. Each `labels` entry needs both its `name` and `value`.

| Field                     | Default                         | Description                                                                                       |
|---------------------------|---------------------------------|---------------------------------------------------------------------------------------------------|
| `imageName`               | inferred from the project       | Required by `buildToRegistry`. Full name of the image, as `ghcr.io/acme/my-app:1.0`. Placeholders: `$groupId`, `$artifactId`, `$version`. |
| `tags`                    |                                 | Space-separated additional tags, as `latest 1.0`.                                                  |
| `baseImage`               | `eclipse-temurin:25-jre-alpine` | Base image. Prefix with `docker://` or `tar://` for a local image.                               |
| `jvmOptions`              |                                 | Space-separated options of the `java` command, as `-Xmx512m -Dfoo=bar`.                           |
| `programArgs`             |                                 | Space-separated arguments passed to the main class when the container runs without arguments.     |
| `ports`                   |                                 | Space-separated ports to expose, as `8080 8443/tcp 53/udp 9000-9002`.                             |
| `env.<NAME>`              |                                 | Environment variable, as `@jib.env.SPRING_PROFILES_ACTIVE=prod`.                                  |
| `labels.<id>.name/value`  |                                 | Label: see below.                                                                                 |
| `platforms`               | `linux/amd64`                   | Space-separated platforms, as `linux/amd64 linux/arm64`.                                          |
| `user`                    | user of the base image          | User running the application, as `1000`, `1000:1000` or `nobody`.                                 |
| `registryUsername`        | `JEKA_JIB_REGISTRY_USERNAME`    | Username to push to the registry.                                                                 |
| `registryPassword`        | `JEKA_JIB_REGISTRY_PASSWORD`    | Password or token to push to the registry. Not logged.                                            |
| `allowInsecureRegistries` | `false`                         | Allows registries using HTTP or a self-signed certificate.                                       |

Label names often contain dots, which can't be a key of a property: each label is given by an id of your choice.

```properties
@jib.labels.src.name=org.opencontainers.image.source
@jib.labels.src.value=https://github.com/acme/my-app
```

## Commands

| Command           | Description                                                                                 |
|-------------------|---------------------------------------------------------------------------------------------|
| `buildToRegistry` | Builds the image and pushes it to its registry, with the additional tags.                   |
| `buildToDocker`   | Builds the image and loads it in the local Docker daemon. Needs the `docker` command.        |
| `buildToTar`      | Builds the image and writes it to `jeka-output/jib-image.tar`. Needs no Docker.             |
| `info`            | Displays the image to build: name, base image, main class, options and dependencies.       |

## Programmatic Usage

From a KBean, customize the image after the properties are applied:

```java
@JkDep("dev.jeka:jib-plugin")
class Build extends KBean {

    @JkPostInit
    private void postInit(JibKBean jibKBean) {
        jibKBean.customize(jib -> jib
                .putLabel("org.opencontainers.image.revision", "abc123")
                .addJvmOptions(List.of("-XX:+UseZGC")));
    }
}
```

Or use [`JkJib`](src/dev/jeka/plugins/jib/JkJib.java) directly:

```java
String digest = JkJib.of()
        .setBaseImage("eclipse-temurin:21-jre")
        .adaptTo(project.asBuildable())
        .addPorts(List.of("8080"))
        .buildToRegistry("ghcr.io/acme/my-app:1.0", List.of("latest"));
```

`JkJib` exposes no Jib type, since Jib is relocated in the plugin jar.

Source code: [JibKBean](src/dev/jeka/plugins/jib/JibKBean.java)

## Example

[`samples/basic`](samples/basic) is a complete project using this plugin, run by the build of JeKa (`SamplesTest`).
