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

import dev.jeka.core.api.depmanagement.JkDepSuggest;
import dev.jeka.core.api.project.JkProject;
import dev.jeka.core.api.utils.JkUtilsString;

/**
 * Configures a {@link JkProject} to generate Java sources from Protocol Buffers (.proto) files, and to depend on
 * protobuf-java.
 */
public final class JkProtobuf {

    private String protoPath = "src/main/proto";

    // Blank: same as protobufVersion
    private String protocVersion = "";

    private String extraProtocOptions = "";

    private String protobufVersion = JkProtoc.DEFAULT_VERSION;

    private JkProtobuf() {
    }

    /**
     * Creates a {@link JkProtobuf} with default settings.
     */
    public static JkProtobuf of() {
        return new JkProtobuf();
    }

    /**
     * Sets the directory containing the proto files, relative to the project base directory.
     * Default is <code>src/main/proto</code>.
     */
    public JkProtobuf setProtoPath(String protoPath) {
        this.protoPath = protoPath;
        return this;
    }

    /**
     * Sets the version of the protoc compiler, as a version of module 'com.google.protobuf:protoc' (e.g. 4.36.2).
     * <p>
     * If blank (the default), it is the protobuf-java version set with {@link #setProtobufVersion(String)},
     * or {@link JkProtoc#DEFAULT_VERSION} if that one is blank: generated code and runtime then match.
     */
    public JkProtobuf setProtocVersion(@JkDepSuggest(versionOnly = true, hint = "com.google.protobuf:protoc:") String protocVersion) {
        this.protocVersion = protocVersion;
        return this;
    }

    /**
     * Sets extra options to pass to the protoc compiler, as a command line (see <code>protoc --help</code>).
     */
    public JkProtobuf setExtraProtocOptions(String extraProtocOptions) {
        this.extraProtocOptions = extraProtocOptions;
        return this;
    }

    /**
     * Sets the version of com.google.protobuf:protobuf-java to add to the compile dependencies.
     * <p>
     * If empty or null, this dependency is not added.
     * Default is {@link JkProtoc#DEFAULT_VERSION}.
     */
    public JkProtobuf setProtobufVersion(
            @JkDepSuggest(versionOnly = true, hint = "com.google.protobuf:protobuf-java:") String protobufVersion) {
        this.protobufVersion = protobufVersion;
        return this;
    }

    /**
     * Returns the protoc version used: the one set, or else the protobuf-java one, or else the default one.
     */
    String effectiveProtocVersion() {
        if (!JkUtilsString.isBlank(protocVersion)) {
            return protocVersion.trim();
        }
        if (!JkUtilsString.isBlank(protobufVersion)) {
            return protobufVersion.trim();
        }
        return JkProtoc.DEFAULT_VERSION;
    }

    /**
     * Configures the specified project: adds a source generator compiling the proto files, and the
     * protobuf-java dependency if its version is set.
     */
    public void configure(JkProject project) {
        JkProtocSourceGenerator sourceGenerator = JkProtocSourceGenerator.of(project.dependencyResolver.getRepos(),
                protoPath)
                .setExtraProtocOptions(extraProtocOptions)
                .setProtocVersion(effectiveProtocVersion());
        project.compilation.addSourceGenerator(sourceGenerator);
        if (!JkUtilsString.isBlank(protobufVersion)) {
            project.compilation.dependencies
                    .add("com.google.protobuf:protobuf-java:" + protobufVersion);
        }
    }

}
