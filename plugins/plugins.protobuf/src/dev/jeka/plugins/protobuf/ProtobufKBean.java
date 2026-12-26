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
import dev.jeka.core.tool.JkDoc;
import dev.jeka.core.tool.JkDocUrl;
import dev.jeka.core.tool.JkPostInit;
import dev.jeka.core.tool.KBean;
import dev.jeka.core.tool.builtins.project.ProjectKBean;

@JkDoc("Compiles Protocol Buffers (.proto) files to Java sources, with the official protoc.\n" +
        "Downloads the protoc executable of the running platform from Maven Central, and adds protobuf-java " +
        "to the compile dependencies.")
@JkDocUrl("https://github.com/jeka-dev/jeka/tree/master/plugins/plugins.protobuf")
public class ProtobufKBean extends KBean {

    @JkDoc("The path (relative to project root) of directory containing the proto files.")
    public String protoPath = "src/main/proto";

    @JkDoc("Version of the protoc compiler, a version of 'com.google.protobuf:protoc' (e.g. 4.36.2). " +
            "If empty, it is the same as protobufVersion, so that generated code and runtime match; " +
            "if both are empty, " + JkProtoc.DEFAULT_VERSION + ".")
    @JkDepSuggest(versionOnly = true, hint = "com.google.protobuf:protoc:")
    public String protocVersion = "";

    @JkDoc("Extra options to pass to protoc compiler, as '--experimental_allow_proto3_optional'. " +
            "'--include_std_types' adds the well-known types (google/protobuf/*.proto) to the proto path.")
    public String extraProtocOptions = "";

    @JkDoc("The version of com.google.protobuf:protobuf-java to include in compile-time dependencies. If empty or null," +
            " this dependency won't be included automatically. " +
            "The version will be resolved against coordinate 'com.google.protobuf:protobuf-java'")
    @JkDepSuggest(versionOnly = true, hint = "com.google.protobuf:protobuf-java:")
    public String protobufVersion = JkProtoc.DEFAULT_VERSION;

    @JkDoc("Generates Java sources from the .proto files before each compilation of the project, " +
            "and adds protobuf-java to its compile dependencies.")
    @JkPostInit
    private void postInit(ProjectKBean projectKBean) {
        JkProtobuf.of()
                .setProtoPath(this.protoPath)
                .setExtraProtocOptions(this.extraProtocOptions)
                .setProtocVersion(this.protocVersion)
                .setProtobufVersion(this.protobufVersion)
                .configure(projectKBean.project);
    }

}
