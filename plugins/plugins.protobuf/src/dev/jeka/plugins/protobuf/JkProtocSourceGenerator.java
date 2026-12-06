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

package dev.jeka.plugins.protobuf;

import dev.jeka.core.api.depmanagement.JkRepoSet;
import dev.jeka.core.api.file.JkPathTree;
import dev.jeka.core.api.project.JkProject;
import dev.jeka.core.api.project.JkProjectSourceGenerator;
import dev.jeka.core.api.utils.JkUtilsString;

import java.nio.file.Path;

/**
 * A project source generator compiling the proto files of a directory to Java sources, with protoc.
 */
public class JkProtocSourceGenerator implements JkProjectSourceGenerator {

    private final String protoFilePath;

    private String extraProtocOptions = "";

    private JkRepoSet repos;

    private String protocVersion;

    private JkProtocSourceGenerator(JkRepoSet repos, String protoFilePath) {
        super();
        this.protoFilePath = protoFilePath;
        this.repos = repos;
    }

    /**
     * Creates a generator compiling the proto files of the specified directory.
     *
     * @param repos the repositories to fetch the protoc executable from
     * @param protoFilePath the directory of the proto files, relative to the project base directory
     */
    public static JkProtocSourceGenerator of(JkRepoSet repos, String protoFilePath) {
        return new JkProtocSourceGenerator(repos, protoFilePath);
    }

    /**
     * Creates a generator compiling the proto files of <code>src/main/proto</code>.
     *
     * @param repos the repositories to fetch the protoc executable from
     */
    public static JkProtocSourceGenerator of(JkRepoSet repos) {
        return new JkProtocSourceGenerator(repos, "src/main/proto");
    }

    /**
     * Sets extra options to pass to protoc, as a command line.
     */
    public JkProtocSourceGenerator setExtraProtocOptions(String extraOptions) {
        this.extraProtocOptions = extraOptions;
        return this;
    }

    /**
     * Sets the repositories to fetch the protoc executable from.
     */
    public JkProtocSourceGenerator setRepos(JkRepoSet repos) {
        this.repos = repos;
        return this;
    }

    /**
     * Sets the version of protoc, to choose from https://repo1.maven.org/maven2/com/google/protobuf/protoc/
     * (e.g. <code>4.36.2</code>). If blank, {@link JkProtoc#DEFAULT_VERSION} is used.
     */
    public JkProtocSourceGenerator setProtocVersion(String protocVersion) {
        this.protocVersion = protocVersion;
        return this;
    }

    /**
     * @deprecated protoc-jar is no longer used. Use {@link #setProtocVersion(String)}.
     */
    @Deprecated
    public JkProtocSourceGenerator setProtocJarVersion(String protocJarVersion) {
        return setProtocVersion(protocJarVersion);
    }

    @Override
    public String getDirName() {
        return "protobuf";
    }

    @Override
    public void generate(JkProject project, Path generatedSourceDir) {
        JkPathTree protoFiles = JkPathTree.of(project.getBaseDir()).goTo(protoFilePath);
        String[] extraOptions = JkUtilsString.parseCommandline(extraProtocOptions);
        JkProtoc protoc = JkProtoc.ofJava(generatedSourceDir)
                .setRepos(repos)
                .addOptions(extraOptions);
        if (!JkUtilsString.isBlank(protocVersion)) {
            protoc.setProtocVersion(protocVersion);
        }
        protoc.compile(protoFiles.toSet());
    }

    @Override
    public String toString() {
        return "Protobuf Generator " + (JkUtilsString.isBlank(protocVersion) ? JkProtoc.DEFAULT_VERSION : protocVersion);
    }
}
