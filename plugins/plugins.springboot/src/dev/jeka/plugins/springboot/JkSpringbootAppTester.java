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

package dev.jeka.plugins.springboot;

import dev.jeka.core.internal.http.HttpRequest;
import dev.jeka.core.api.project.JkBuildable;
import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.api.testing.JkApplicationTester;
import dev.jeka.core.internal.utils.NetUtils;
import dev.jeka.core.internal.utils.StringUtils;

import java.util.function.Consumer;

/**
 * Tests a Spring Boot application end to end: starts its jar on a free port (or the specified one), waits until
 * its actuator health endpoint responds, runs the tests, then stops it through the actuator shutdown endpoint.
 * The application is started with these actuator endpoints enabled.
 */
public class JkSpringbootAppTester extends JkApplicationTester {

    private Integer port;

    private String baseUrl = "http://localhost";

    private String extraJavaOptions = "";

    private final JkBuildable buildable;

    private final Consumer<String> tester;

    private String baseUrlAndPort;

    private boolean showAppLogs = false;

    private JkSpringbootAppTester(JkBuildable.Supplier buildable, Consumer<String> tester) {
        this.buildable = buildable.asBuildable();
        this.tester = tester;
        startTimeout = 30*1000;
    }

    /**
     * Creates a new {@code JkSpringbootAppTester} instance initialized with the specified buildable
     * and tester.
     *
     * @param buildable the project or base under testing
     * @param tester    the tests to run. It receives the base URL of the running application, as
     *                  <code>http://localhost:8080</code>.
     */
    public static JkSpringbootAppTester of(JkBuildable.Supplier buildable, Consumer<String> tester) {
        return new JkSpringbootAppTester(buildable, tester);
    }

    @Override
    protected void init() {
        port = port == null ? findFreePort() : port;
        baseUrlAndPort = baseUrl + ":" + port; super.init();
    }

    @Override
    public void startApp() {
        buildable.prepareRunJar()
                .addJavaOptions("-Dserver.port=" + port)
                .addJavaOptions("-Dmanagement.endpoint.shutdown.enabled=true")
                .addJavaOptions("-Dmanagement.endpoints.web.exposure.include=*")
                .addJavaOptions(StringUtils.parseCommandline(extraJavaOptions))
                .setLogCommand(JkLog.isVerbose())
                .setInheritIO(showAppLogs)
                .setLogWithJekaDecorator(false)
                .exec();
    }

    @Override
    public boolean isApplicationReady() {
        return NetUtils.isStatusOk(baseUrlAndPort + "/actuator/health", JkLog.isDebug());
    }

    @Override
    public void executeTests() {
        tester.accept(baseUrlAndPort);
    }

    @Override
    public void stopGracefully() {
        String shutdownUrl = baseUrlAndPort + "/actuator/shutdown";
        JkLog.verbose("Invoke %s", shutdownUrl);
        HttpRequest.of(shutdownUrl, "POST").execute().assertNoError();
    }

    /**
     * Sets the port of the application. If not set, a free port is chosen.
     */
    public JkSpringbootAppTester setPort(int port) {
        this.port = port;
        return this;
    }

    /**
     * Sets the base URL for the application. Default is <i>http://localhost</i>.
     */
    public JkSpringbootAppTester setBaseUrl(String baseUrl) {
        this.baseUrl = baseUrl;
        return this;
    }

    /**
     * Sets additional options of the <code>java</code> command running the application, as a command line
     * (e.g. <code>-Xmx512m -Dspring.profiles.active=test</code>).
     */
    public JkSpringbootAppTester setExtraJavaOptions(String extraJavaOptions) {
        this.extraJavaOptions = extraJavaOptions;
        return this;
    }

    /**
     * Sets whether the application logs are displayed during the test. Default is <code>false</code>.
     */
    public JkSpringbootAppTester setShowAppLogs(boolean showAppLogs) {
        this.showAppLogs = showAppLogs;
        return this;
    }

}
