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

package dev.jeka.core.api.tooling.docker;

import dev.jeka.core.internal.tooling.nativeimage.NativeImageArgFile;
import dev.jeka.core.api.file.JkPathFile;
import dev.jeka.core.api.tooling.nativeimage.JkNativeCompilation;
import dev.jeka.core.internal.utils.PathUtils;
import dev.jeka.core.internal.utils.SystemUtils;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedList;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Docker build creating images that run native applications compiled with GraalVM.<br/>
 *
 * It uses a multi-stage build:
 * <ul>
 *   <li>The first stage, based on a GraalVM image, compiles the application into a native executable.</li>
 *   <li>The native executable is then copied into the production image, where it is the entrypoint.</li>
 * </ul>
 */
public class JkDockerNativeBuild extends JkDockerBuild {

    private static final String GRAALVM_IMAGE_VERSION = "25.0.2";

    /**
     * Common base images for the production image.
     */
    public enum PopularBaseImage {

        /**
         * Ubuntu.
         */
        UBUNTU("ubuntu"),

        /**
         * Minimal Ubuntu Jammy image from Paketo buildpacks. This is the default.
         */
        PAKETO_JAMMY_TINY("docker.io/paketobuildpacks/run-jammy-tiny"),

        /**
         * Distroless static image. Needs the executable to be statically linked with musl.
         */
        DISTRO_LESS("gcr.io/distroless/static-debian12:nonroot"),

        /**
         * Alpine. Needs the executable to be statically linked with musl.
         */
        ALPINE("alpine");

        /**
         * The name of the image.
         */
        public final String imageName;

        PopularBaseImage(String imageName) {
            this.imageName = imageName;
        }
    }

    /**
     * The default base image of the production image.
     */
    public static final String DEFAULT_BASE_IMAGE = PopularBaseImage.PAKETO_JAMMY_TINY.imageName;

    private final JkNativeCompilation nativeCompilation;


    private JkDockerNativeBuild(JkNativeCompilation nativeCompilation) {
        this.nativeCompilation = nativeCompilation;
        this.setBaseImage(DEFAULT_BASE_IMAGE);

        // Create build image
        dockerfileTemplate.moveCursorBefore("FROM ");
        dockerfileTemplate.add("FROM ${buildImage} AS build");
        this.addBuildCopySteps();
        dockerfileTemplate.add("RUN native-image @/argfile").add("");

        // Configure production image
        dockerfileTemplate
            .moveCursorBeforeUserNonRoot()  // we are now in the production image
            .add("COPY ${chownFlag} --from=build /my-app /app/myapp")
            .moveCursorNext()                    // move after 'USER nonroot'
            .add("WORKDIR /app")
            .addEntrypoint("/app/myapp");

        this.addTokenResolver("buildImage", this::buildImage);
        this.addTokenResolver("chownFlag", this::chownFlag);
    }

    /**
     * Creates a Docker build for the native executable described by the specified native compilation.
     */
    public static JkDockerNativeBuild of(JkNativeCompilation nativeImage) {
        return new JkDockerNativeBuild(nativeImage);
    }

    private String chownFlag() {
        return hasNonRootUserCreation() ? "--chown=nonroot:nonrootgroup" : "";
    }

    private void addBuildCopySteps() {
        String targetBase = "/root/cp";
        List<String> targetPaths = new ArrayList<>();
        List<Path> reverseClasspath = new LinkedList<>(nativeCompilation.getClasspath());
        Collections.reverse(reverseClasspath);
        for (Path entry : reverseClasspath)  {
            String candidateName = entry.getFileName().toString();
            while (targetPaths.contains(targetBase + "/" +candidateName)) {
                candidateName = "_" + candidateName;
            }
            String targetPath = targetBase + "/" + candidateName;
            targetPaths.add(targetPath);
            if (Files.exists(entry)) {
                dockerfileTemplate.addCopy(entry, targetPath);
            }
        }

        Collections.reverse(targetPaths);
        String classpathString = String.join(":", targetPaths);
        String myAppPath = "/my-app";
        List<String> nativeImageArgs = nativeCompilation.getNativeImageParams(myAppPath, classpathString);
        if (SystemUtils.IS_WINDOWS) {
            nativeImageArgs = nativeImageArgs.stream()
                    .map(arg -> arg.replace("\\", "/"))
                    .collect(Collectors.toList());
        }
        Path argFile = PathUtils.createTempFile("jeka-native-image-arg-file-", ".txt");
        String argsAsString = NativeImageArgFile.content(nativeImageArgs);
        for (Path metadatarepoPath : nativeCompilation.getAotMetadataRepoPaths()) {
            String targetPath = targetBase + "/root/metadata-repo/" + metadatarepoPath.getParent().getFileName() + "/"
                    + metadatarepoPath.getFileName();
           dockerfileTemplate.addCopy(metadatarepoPath, targetPath);
            argsAsString = argsAsString.replace(metadatarepoPath.toString().replace("\\", "/"),
                    targetPath);
        }
        JkPathFile.of(argFile).write(argsAsString);
        dockerfileTemplate.addCopy(argFile, "/argfile");
    }

    private String buildImage() {
        if (JkNativeCompilation.StaticLink.MUSL == nativeCompilation.getStaticLinkage()) {
            return "ghcr.io/graalvm/native-image-community:" + GRAALVM_IMAGE_VERSION + "-muslib";
        } else {
            return "ghcr.io/graalvm/native-image-community:" + GRAALVM_IMAGE_VERSION;
        }
    }

}
