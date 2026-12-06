/*
 * Copyright 2014-2024  the original author or authors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *       https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 *  limitations under the License.
 */

package dev.jeka.core;

import dev.jeka.core.api.depmanagement.JkVersion;
import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.api.tooling.docker.JkDocker;
import dev.jeka.core.api.tooling.docker.JkDockerBuild;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

//  Creates and published the Docker image containing the Jeka executable.
class DockerImageMaker {

    public static final String GROUP = "jekadev";

    public static final String IMAGE_NAME = GROUP + "/jeka";

    // Pinned by digest, so the published image is not built on whatever 'ubuntu' points to on the build day.
    // The digest is the one of the multi-platform index. Update the tag and the digest together.
    private static final String BASE_IMAGE =
            "ubuntu:26.04@sha256:a8417def3fc37c2d8cf513fe69ef871d415a45a27847779fae461c5047710edd";

    // Run : docker run -v $HOME/.jeka/cache4c:/cache -v .:/workdir jeka --version
    static void createImage() {
        JkDockerBuild dockerBuild = JkDockerBuild.of();
        Path jekaDist = Paths.get("jeka-output/distrib/bin");
        if (!Files.exists(jekaDist)) {
            jekaDist = Paths.get("core").resolve(jekaDist);
        }
        if(!Files.exists(jekaDist)) {
            jekaDist = Paths.get("..").resolve(jekaDist).normalize();
        }
        dockerBuild.setBaseImage(BASE_IMAGE);
        dockerBuild.setNonRootUserCreationMode(JkDockerBuild.NonRootMode.NEVER);
        dockerBuild.dockerfileTemplate
                // apt authenticates the packages (signed index, SHA-256): versions are not pinned, as Ubuntu keeps
                // only the latest one of each package in the -updates and -security pockets.
                // gcc, libc6-dev and libz-dev are for graalvm, openssh-client for cloning over SSH.
                .add("RUN apt-get update \\\n"
                        + "    && apt-get install -y --no-install-recommends ca-certificates curl unzip git \\\n"
                        + "        openssh-client gcc libc6-dev libz-dev \\\n"
                        + "    && rm -rf /var/lib/apt/lists/*")

                .add("RUN mkdir /workdir && mkdir root/.jeka && mkdir /cache && ln -s /cache root/.jeka/cache")
                .addCopy(jekaDist.resolve("jeka"), "/root/.jeka/bin/")
                .addCopy(jekaDist.resolve("dev.jeka.jeka-core.jar"), "/root/.jeka/bin/")
                .add("RUN chmod +x /root/.jeka/bin/jeka")

                .add("WORKDIR /workdir")
                .addEntrypoint("/root/.jeka/bin/jeka");

        Path ctxDir = dockerBuild.buildImageInTemp(IMAGE_NAME);
        System.out.println("Jeka image built from " + ctxDir);
    }

    static void pushImage(String version, String password) {
        String imageNameWithVersion = IMAGE_NAME + ":" + version;
        JkDocker docker = JkDocker.of();
        docker
            .execCmd("image", "tag", IMAGE_NAME, imageNameWithVersion)
            .loginDockerHub(GROUP, password)
            .execCmd("push", imageNameWithVersion);
        if (!JkVersion.of(version).isSnapshot()) {
            String imageNameWithLatest= IMAGE_NAME + ":latest";
            docker
                .execCmd("image", "tag", IMAGE_NAME, imageNameWithLatest)
                .execCmd("push", imageNameWithLatest);
        }
        docker.execCmd("logout");
    }

    public static void main(String[] args) {
        JkLog.setDecorator(JkLog.Style.FLAT);
        JkLog.setVerbosity(JkLog.Verbosity.VERBOSE);
        createImage();
    }
}
