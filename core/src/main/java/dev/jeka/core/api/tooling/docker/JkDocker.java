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

import dev.jeka.core.api.system.JkAbstractProcess;
import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.internal.utils.AssertUtils;
import dev.jeka.core.internal.utils.StringUtils;

import java.io.UncheckedIOException;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Process running the <code>docker</code> command, with utility methods for common Docker operations.
 */
public class JkDocker extends JkAbstractProcess<JkDocker> {

    private JkDocker() {
        this.addParams("docker");
    }

    private JkDocker(JkDocker other) {
        super(other);
    }

    /**
     * Creates a process running the <code>docker</code> command, without arguments yet.
     */
    public static JkDocker of() {
        return new JkDocker();
    }

    @Override
    protected JkDocker copy() {
        return new JkDocker(this);
    }

    /**
     * Logs in to a Docker registry with the specified credentials.
     *
     * @param registry The URL or name of the Docker registry to log in to, e.g. $ACR_NAME.azurecr.io
     * @param username The username for authentication with the registry.
     * @param password The password for authentication with the registry.
     */
    public JkDocker login(String registry, String username, String password) {
        execCmd("login", registry, "-u", username, "-p", password);
        return this;
    }

    /**
     * Logs in to Docker Hub with the specified credentials.
     */
    public JkDocker loginDockerHub(String username, String password) {
        return login("docker.io", username, password);
    }

    /**
     * Returns <code>true</code> if the <code>docker version</code> command succeeds, meaning the Docker client is
     * installed and the daemon answers.
     */
    public boolean isPresent() {
        try {
            return copy()
                    .addParams("version")
                    .setLogCommand(JkLog.isDebug())
                    .setLogWithJekaDecorator(JkLog.isDebug())
                    .setFailOnError(false)
                    .exec().isSuccess();
        } catch (UncheckedIOException e) {
            return false;
        }
    }

    /**
     * Asserts that Docker is present and responsive on the system.
     *
     * @throws IllegalStateException if the Docker daemon is not running or unresponsive.
     */
    public JkDocker assertPresent() {
        AssertUtils.state(isPresent(), "Operation halted. Docker client unresponsive. Is Docker daemon running?");
        return this;
    }

    /**
     * Returns the names of the local Docker images, formatted as "repository:tag", without duplicates.
     */
    public List<String> getLocalImages() {
        List<String> rawResult = copy().addParams("images", "--format", "{{.Repository}}:{{.Tag}}")
                .setCollectStdout(true)
                .setInheritIO(false)
                .exec().getStdoutAsMultiline();
        return rawResult.stream()
                .map(String::trim)
                .distinct()
                .collect(Collectors.toList());
    }

    /**
     * Returns <code>true</code> if an image with the specified name exists locally.
     *
     * @param imageName The image name, as "my-image" or "my-image:1.0". Without tag, "latest" is assumed.
     */
    public boolean hasLocalImage(String imageName) {
        AssertUtils.argument(!StringUtils.isBlank(imageName), "Image name cannot be blank.");
        return copy().addParams("image", "inspect", "--format", "{{.Id}}", imageName)
                .setLogCommand(JkLog.isDebug())
                .setLogWithJekaDecorator(JkLog.isDebug())
                .setInheritIO(false)
                .setCollectStdout(true)
                .setCollectStderr(true)
                .setFailOnError(false)
                .exec().isSuccess();
    }

    /**
     * Removes the specified image from the local Docker images. Does nothing if the image does not exist.
     * Fails if a container, even stopped, uses the image.
     *
     * @param imageName The image name, as "my-image" or "my-image:1.0". Without tag, "latest" is assumed.
     * @return <code>true</code> if the image has been removed, <code>false</code> if it did not exist.
     */
    public boolean removeImage(String imageName) {
        if (!hasLocalImage(imageName)) {
            return false;
        }
        copy().addParams("image", "rm", imageName)
                .setLogCommand(JkLog.isVerbose())
                .setLogWithJekaDecorator(JkLog.isVerbose())
                .setInheritIO(false)
                .setCollectStdout(true)
                .exec();
        JkLog.verbose("Docker image %s removed.", imageName);
        return true;
    }

    /**
     * Removes the local images whose name, formatted as "repository:tag", starts with the specified prefix.
     * This is convenient to clean images created by tests, when they share a dedicated prefix.
     *
     * @param prefix The prefix of the images to remove, as "my-test-". It cannot be blank.
     * @return The names of the removed images.
     */
    public List<String> removeImagesStartingWith(String prefix) {
        AssertUtils.argument(!StringUtils.isBlank(prefix), "Image name prefix cannot be blank.");
        List<String> imageNames = getLocalImages().stream()
                .filter(name -> name.startsWith(prefix))
                .collect(Collectors.toList());
        imageNames.forEach(this::removeImage);
        return imageNames;
    }

}
