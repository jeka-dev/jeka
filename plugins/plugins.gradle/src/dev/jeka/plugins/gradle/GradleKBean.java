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

package dev.jeka.plugins.gradle;

import dev.jeka.core.api.file.JkPathFile;
import dev.jeka.core.api.file.JkPathTree;
import dev.jeka.core.api.java.JkJavaProcess;
import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.internal.utils.StringUtils;
import dev.jeka.core.tool.JkDoc;
import dev.jeka.core.tool.JkDocUrl;
import dev.jeka.core.tool.KBean;
import dev.jeka.core.tool.builtins.tooling.nativeimage.NativeKBean;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.function.Function;

@JkDoc("Wraps Gradle build commands from JeKa.")
@JkDocUrl("https://github.com/jeka-dev/jeka/tree/master/plugins/plugins.gradle")
public class GradleKBean extends KBean {

    @JkDoc("Arguments to pass to the gradle command. Example: 'clean build', '--info -Pprofile=prod'")
    public String args = "";

    @JkDoc("In multi-module projects, the module containing the application to build. " +
            "Defaults to root module if not specified.")
    public String appModule;

    @JkDoc("Runs Gradle from JeKa, without daemon, using the arguments from 'args' field.")
    public void wrap() {
        doWrap(JkGradleProject.of(getBaseDir()));
    }

    @JkDoc("Calls Gradle 'clean build' (skipping tests, without daemon) from JeKa, empties jeka-output, then copies produced " +
            "artifacts from build/libs/ (or <appModule>/build/libs/) there, where 'jeka -p' finds the jar to run. " +
            "Followed by 'native: compile', makes this jar a native executable.")
    public void wrapPackage() {
        // As 'clean' does for build/: a jar of a previous version must not be run by 'jeka -p'
        wrapAndCopy(JkGradleProject::getBuildLibsDir, true, "Check Gradle configuration.",
                "clean", "build", "-x", "test");
        find(NativeKBean.class).ifPresent(nativeKBean -> nativeKBean.setWrappedOutputDir(getOutputDir()));
    }

    @JkDoc("Calls Gradle 'nativeCompile' (skipping tests, without daemon) from JeKa and copies the native executable from " +
            "build/native/nativeCompile/ to jeka-output. Requires GraalVM as the current JDK and the " +
            "org.graalvm.buildtools.native plugin.")
    public void wrapNative() {
        wrapAndCopy(JkGradleProject::getNativeCompileDir, false,
                "Check GraalVM and org.graalvm.buildtools.native configuration.",
                "nativeCompile", "-x", "test");
    }

    // Runs Gradle on the root module, then copies the files of the app module output dir to jeka-output
    private void wrapAndCopy(Function<JkGradleProject, Path> outputDirOf, boolean emptyOutputFirst, String hint,
                             String... arguments) {
        JkGradleProject gradleRootModule = JkGradleProject.of(getBaseDir());
        JkGradleProject gradleAppModule = gradleRootModule;
        if (!StringUtils.isBlank(appModule)) {
            gradleAppModule = JkGradleProject.of(getBaseDir().resolve(appModule));
        }
        doWrap(gradleRootModule, arguments);
        Path gradleOutputDir = outputDirOf.apply(gradleAppModule);
        var outputFilesTree = JkPathTree.of(gradleOutputDir).andMatching("*");
        if (!outputFilesTree.containFiles()) {
            throw new IllegalStateException("No output files found in " + gradleOutputDir +
                    " after Gradle execution. " + hint);
        }
        if (emptyOutputFirst) {
            cleanOutput();
        }
        outputFilesTree.getFiles().stream()
                .filter(Files::isRegularFile)
                .forEach(file -> {
                    JkLog.verbose("Copying file %s to %s", file, getOutputDir());
                    JkPathFile.of(file).copyToDir(this.getOutputDir(), StandardCopyOption.REPLACE_EXISTING);
                });
    }

    private void doWrap(JkGradleProject gradleProject, String... arguments) {
        String newPath = JkJavaProcess.CURRENT_JAVA_EXEC_DIR + File.pathSeparator + System.getenv("PATH");
        gradleProject.gradle()
                .addEnv("PATH", newPath)
                .addEnv("JAVA_HOME", JkJavaProcess.CURRENT_JAVA_HOME.toString())
                .addEnv("GRAALVM_HOME", JkJavaProcess.CURRENT_JAVA_HOME.toString())
                // One-off builds, on the JDK selected by JeKa: the daemon of another JDK can't be reused, and a new one would
                // stay in memory for hours. 'args' comes after, so '--daemon' there wins.
                .addParams("--no-daemon")
                .addParams(arguments)
                .addParamsAsCmdLine(args)
                .exec();
    }

}
