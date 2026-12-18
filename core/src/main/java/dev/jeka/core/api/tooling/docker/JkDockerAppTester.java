/*
 * Copyright 2014-2025  the original author or authors.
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

import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.api.system.JkProcResult;
import dev.jeka.core.api.testing.JkApplicationTester;
import dev.jeka.core.internal.utils.NetUtils;
import dev.jeka.core.internal.utils.StringUtils;

import java.nio.file.Path;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Tests an application running in a Docker container: builds the image, runs it with the container port 8080
 * mapped to a local port, waits for the application to answer, runs the tests, then removes the container
 * (and the image, by default).
 */
public class JkDockerAppTester extends JkApplicationTester {

    private Integer port;

    private String baseUrl = "http://localhost";

    private final JkDockerBuild dockerBuild;

    private final Consumer<String> tester;

    private String baseUrlAndPort;

    private boolean showAppLogs = false;

    private String imageName;

    private Path contextPath;

    private String containerName;

    private String effectiveImageName;

    private boolean removeImage = true;

    // Set when the container is removed on purpose, so that the exit of 'docker run' is not reported as a failure
    private volatile boolean stopping;

    private JkDockerAppTester(JkDockerBuild dockerBuild, Consumer<String> tester) {
        this.dockerBuild = dockerBuild;
        this.tester = tester;
        startTimeout = 30*1000;
    }

    /**
     * Creates a tester for the image built by the specified Docker build.
     *
     * @param tester The tests to run, receiving the base URL of the application, including the port
     *               (e.g. "http://localhost:51234").
     */
    public static JkDockerAppTester of(JkDockerBuild dockerBuild, Consumer<String> tester) {
        return new JkDockerAppTester(dockerBuild, tester);
    }

    @Override
    protected void init() {
        port = port == null ? findFreePort() : port;
        baseUrlAndPort = baseUrl + ":" + port;
        effectiveImageName =  StringUtils.isBlank(imageName) ? "jeka-docker-tester-" + port
                : imageName;
        containerName = (effectiveImageName + "-" + UUID.randomUUID().toString().substring(0,8)).replace(":", "_");
        if (contextPath == null) {
            dockerBuild.buildImageInTemp(effectiveImageName);
        } else {
            dockerBuild.buildImage(contextPath, effectiveImageName);
        }
    }

    @Override
    protected void startApp() {
        JkProcResult result = JkDocker.of().addParams("run", "-p", String.format("%s:8080", port), "--name",
                        containerName, effectiveImageName)
                .setLogCommand(JkLog.isVerbose())
                .setLogWithJekaDecorator(false)
                .setInheritIO(JkLog.isVerbose() || showAppLogs)
                .setFailOnError(false)
                .exec();

        // 'docker rm -f' kills the container, so 'docker run' exits with 137 when the application is stopped
        if (!result.isSuccess() && !stopping) {
            String message = String.format("Container %s of image %s exited with error code %s",
                    containerName, effectiveImageName, result.getExitCode());
            JkLog.error(message);
            throw new IllegalStateException(message);
        }
    }

    @Override
    protected boolean isApplicationReady() {
        return NetUtils.isAvailableAndOk(baseUrlAndPort, JkLog.isDebug());
    }

    @Override
    protected void executeTests() {
        tester.accept(baseUrlAndPort);
    }

    @Override
    protected void stopGracefully() {
        stopping = true;
        JkDocker.of().addParams("rm", "-f", containerName)
                .setInheritIO(false).setLogWithJekaDecorator(true)
                .exec();
        if (removeImage) {
            JkDocker.of().removeImage(effectiveImageName);
        }
    }

    /**
     * Sets the local port mapped to the container port 8080. If not set, a free port is chosen.
     */
    public JkDockerAppTester setPort(int port) {
        this.port = port;
        return this;
    }

    /**
     * Sets the base URL for the application. Default is <i>http://localhost</i>.
     */
    public JkDockerAppTester setBaseUrl(String baseUrl) {
        this.baseUrl = baseUrl;
        return this;
    }

    /**
     * Configures whether application logs should be displayed during the testing process.
     */
    public JkDockerAppTester setShowAppLogs(boolean showAppLogs) {
        this.showAppLogs = showAppLogs;
        return this;
    }

    /**
     * Sets the dir used as Docker build context. If not set, the image is built in a temporary dir.
     */
    public JkDockerAppTester setContextPath(Path contextPath) {
        this.contextPath = contextPath;
        return this;
    }

    /**
     * Sets the name of the image to build. If not set, the name is "jeka-docker-tester-&lt;port&gt;".
     */
    public JkDockerAppTester setImageName(String imageName) {
        this.imageName = imageName;
        return this;
    }

    /**
     * Sets whether the image built for the test is removed once the application is stopped. Default is <code>true</code>,
     * as the image is built for the test only.
     */
    public JkDockerAppTester setRemoveImage(boolean removeImage) {
        this.removeImage = removeImage;
        return this;
    }

    /**
     * Returns the Docker build used to create the image.
     */
    public <T extends JkDockerBuild> T getDockerBuild() {
        return (T) dockerBuild;
    }
}
