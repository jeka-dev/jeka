# Jib sample

A small HTTP server, packaged in a container image by the [jib plugin](../../plugins/plugins.jib/README.md), without
Dockerfile. The image is configured in `jeka.properties`: exposed port, JVM options, environment variable, label and
user. Gson, its only dependency, lands in its own layer.

Build the plugin first (`plugins/plugins.jib/jeka-output/dev.jeka.jib-plugin.jar`).

## Show the image to build

```shell
jeka jib: info
```

## Build it

Without Docker, as a tar file:

```shell
jeka jib: buildToTar          # writes jeka-output/jib-image.tar
docker load --input jeka-output/jib-image.tar
```

Or directly in the local Docker daemon:

```shell
jeka jib: buildToDocker
```

On an ARM machine, build for it to run the image natively: `jeka jib: platforms=linux/arm64 buildToDocker`.

## Run it

```shell
docker run --rm -p 8080:8080 dev.jeka.samples-jib:latest
curl http://localhost:8080
# {"message":"Hello from a Jib image","javaVersion":"25.0.5.1+2-LTS"}
```

`jeka jib: info` prints the exact image name, and `docker images` lists it.

## Push it

Set `imageName` to an image of your registry (here on the command line, or `@jib.imageName` in `jeka.properties`):

```shell
jeka jib: imageName=ghcr.io/my-org/samples-jib:1.0 buildToRegistry
```
