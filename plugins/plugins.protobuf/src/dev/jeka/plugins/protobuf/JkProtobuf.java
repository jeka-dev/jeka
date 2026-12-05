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
 * Configurator for projects involving protobuf code generation.
 */
public final class JkProtobuf {

    private String protoPath = "src/main/proto";

    // Blank: same as protobufVersion
    private String protocVersion = "";

    private String extraProtocOptions = "";

    private String protobufVersion = JkProtoc.DEFAULT_VERSION;

    private JkProtobuf() {
    }

    public static JkProtobuf of() {
        return new JkProtobuf();
    }

    /**
     * The path (relative to project root) of directory containing the proto files.
     */
    public JkProtobuf setProtoPath(String protoPath) {
        this.protoPath = protoPath;
        return this;
    }

    /**
     * Version of protoc compiler, as a version of module 'com.google.protobuf:protoc' (e.g. 4.36.2). <p>
     *
     * If blank (the default), it is the protobuf-java version set with {@link #setProtobufVersion(String)},
     * or {@link JkProtoc#DEFAULT_VERSION} if that one is blank: generated code and runtime then match.
     */
    public JkProtobuf setProtocVersion(@JkDepSuggest(versionOnly = true, hint = "com.google.protobuf:protoc:") String protocVersion) {
        this.protocVersion = protocVersion;
        return this;
    }

    /**
     * Extra options to pass to protoc compiler (see <code>protoc --help</code>).
     */
    public JkProtobuf setExtraProtocOptions(String extraProtocOptions) {
        this.extraProtocOptions = extraProtocOptions;
        return this;
    }

    /**
     * The version of com.google.protobuf:protobuf-java to include in compile-time dependencies. <p>
     *
     * If empty or null, this dependencies won't be included.
     * The version will be resolved against coordinate 'com.google.protobuf:protobuf-java'.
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
     * Configures the specified project by appending a protobuf source generator.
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
