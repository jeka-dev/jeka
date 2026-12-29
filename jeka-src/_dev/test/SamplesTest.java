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

package _dev.test;

import dev.jeka.core.api.file.JkPathFile;
import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.api.tooling.docker.JkDocker;

import dev.jeka.core.tool.JkDep;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * This class has to be run using dev.jeka.master as working dir.
 * It assumes that dev.jeka.core module has already been built.
 */

@JkDep("org.junit.jupiter:junit-jupiter:5.12.0")
@JkDep("org.junit.platform:junit-platform-launcher:1.12.0")
class SamplesTest {

    private final JekaCmdLineExecutor executor = new JekaCmdLineExecutor();

    @BeforeAll
    static void beforeAll() {
        JkLog.setDecorator(JkLog.Style.INDENT);
    }

    @Test
    void baseapp_testPackDockerbuild_ok() {
        // Run Self-App
        run("samples.baseapp", "-Djeka.java.version=25 jekasrc: test pack -c");
        if (JkDocker.of().isPresent()) {
            // A name of our own, so that the test can't replace an image of the user, and can remove it
            String imageName = "jk-test-samples-baseapp";
            try {
                run("samples.baseapp", "-Djeka.java.version=25 docker: build jvmImage.name=" + imageName + " -c");
            } finally {
                JkDocker.of().removeImage(imageName);
            }
        }
    }

    @Test
    void projectApp_testRunJar_ok() {
        run("samples.project-app", "-c -Djeka.java.version=25 project: test runJar run.programArgs=oo");
    }

    @Test
    void baselib_testPackPublich_ok() {
        run("samples.baselib", "jekasrc: pack info : ok maven: publishLocal -cw -i");
    }

    @Test
    void baselib_runTwice_useCache() {
        Path sampleBaseDir = Paths.get("samples/samples.baselib").normalize();
        executor.runWithDistribJekaShell(sampleBaseDir, "ok");
        executor.runWithDistribJekaShell(sampleBaseDir, "ok");
    }

    @Test
    void projectApi_cleanPack_ok() {
        run("samples.project-api", "cleanPack");
    }

    @Test
    void projectFlatFacadeApi_cleanPack_ok() {
        run("samples.project-flat-facade-api", "cleanPack");
    }

    @Test
    void springboot_ok() {
        runPluginSample("springboot",
                "-c -cw project: pack runJar run.programArgs=auto-close -Djeka.java.version=25");
    }

    @Test
    void sonarqube_ok() {
        Path sonarqubePluginJar = fromPlugins("plugins.sonarqube/jeka-output/dev.jeka.sonarqube-plugin.jar");
        runPluginSample("sonarqube", "-cw -i -v " +
                "-cp=" + sonarqubePluginJar +
                " project: info pack sonarqube: -Djeka.java.version=25");
    }

    @Test
    void protobuf_ok() {
        Path protobufPluginJar = fromPlugins("plugins.protobuf/jeka-output/dev.jeka.protobuf-plugin.jar");
        runPluginSample("protobuf", "-ivc project: test pack -cp=" + protobufPluginJar);
    }

    @Test
    void jib_ok() {
        fromPlugins("plugins.jib/jeka-output/dev.jeka.jib-plugin.jar");  // referenced by the sample's jeka.properties
        runPluginSample("jib", "-c project: test jib: info buildToTar");
        Path tar = Paths.get("plugins/plugins.jib/samples/basic/jeka-output/jib-image.tar");
        if (!Files.isRegularFile(tar)) {
            throw new IllegalStateException(tar + " not created");
        }
    }

    // Downloads the NVD data at first run: only with an NVD API key, which makes it take minutes instead of hours
    @Test
    @EnabledIfEnvironmentVariable(named = "NVD_API_KEY", matches = ".+")
    void owasp_ok() {
        fromPlugins("plugins.owasp/jeka-output/dev.jeka.owasp-plugin.jar");  // referenced by the sample's jeka.properties
        runPluginSample("owasp", "-c owasp: check");
        Path reportDir = Paths.get("plugins/plugins.owasp/samples/basic/jeka-output/owasp");
        if (!Files.isRegularFile(reportDir.resolve("dependency-check-report.html"))) {
            throw new IllegalStateException("No HTML report in " + reportDir);
        }

        // The sample depends on commons-text 1.9 on purpose
        String jsonReport = JkPathFile.of(reportDir.resolve("dependency-check-report.json")).readAsString();
        if (!jsonReport.contains("CVE-2022-42889")) {
            throw new IllegalStateException("CVE-2022-42889 of commons-text 1.9 not found in " + reportDir);
        }

        // Fails above the CVSS threshold: CVE-2022-42889 has a score of 9.8
        boolean failed;
        try {
            runPluginSample("owasp", "owasp: check failOnCvss=9 autoUpdate=false");
            failed = false;
        } catch (RuntimeException e) {
            failed = true;
        }
        if (!failed) {
            throw new IllegalStateException("'owasp: check failOnCvss=9' should fail on CVE-2022-42889");
        }
    }

    @Test
    void spotless_ok() {
        fromPlugins("plugins.spotless/jeka-output/dev.jeka.spotless-plugin.jar");  // referenced by the sample's jeka.properties
        runPluginSample("spotless", "-c spotless: check project: build");
    }

    @Test
    void jacoco_ok() {
        Path jacocoPluginJar = fromPlugins("plugins.jacoco/jeka-output/dev.jeka.jacoco-plugin.jar");
        runPluginSample("jacoco", "-c -la=false -cp=" + jacocoPluginJar +
                " project: test pack : checkGeneratedReport");
    }

    @Test
    void basic_ok() {
        run("samples.basic", "cleanPackPublish checkedValue=A checkValueIsA");
        run("samples.basic", "--kbean=signedArtifacts cleanPackPublish");
        run("samples.basic", "--kbean=thirdPartyDependencies cleanPack");
        run("samples.basic", "--kbean=antStyle cleanPackPublish");
    }

    @Test
    void dependee_ok() {
        run("samples.dependers", "--kbean=fatJar -c -i project: pack");
        run("samples.dependers", "--kbean=normalJar -c project: pack");
    }

    @Test
    void junit5_ok() {
        run("samples.junit5", "-la=false -c project: pack");
        run("samples.junit5", "-c project: test pack : checkReportGenerated project: test.fork=true");
    }

    @Test
    void multivalue_ok() {
        run("samples.multivalue", "script: test");
        run("samples.multivalue", "script: testCmdLine addresses.2.zip=9999");
    }

    // The samples of a plugin live in plugins/plugins.<name>/samples/basic
    private void runPluginSample(String pluginName, String cmdLine) {
        Path sampleBaseDir = Paths.get("plugins", "plugins." + pluginName, "samples", "basic").normalize();
        executor.runWithDistribJekaShell(sampleBaseDir, cmdLine);
    }

    private void run(String sampleDir, String cmdLine) {

        // assume running from 'master' dir
        Path sampleBaseDir = Paths.get("samples").resolve(sampleDir).normalize();
        executor.runWithDistribJekaShell(sampleBaseDir, cmdLine);
    }

    private static Path pluginsDir() {

        // The checkout dir may have any name
        if (Files.isDirectory(Paths.get("plugins"))) {
            return Paths.get("plugins");
        }
        return Paths.get("..");
    }

    private static Path fromPlugins(String relativePath) {
        Path result = pluginsDir().resolve(relativePath).toAbsolutePath().normalize();
        if (!Files.exists(result)) {
            throw new IllegalStateException(result + " not found");
        }
        return result;
    }

}
