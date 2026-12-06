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

package dev.jeka.core.tool.builtins.tooling.git;

import dev.jeka.core.tool.JkDoc;

/**
 * Options, shared by several KBeans, to infer the version from Git tags.
 */
public class JkGitVersioning {

    private JkGitVersioning() {
    }

    /**
     * Creates an instance with Git versioning disabled and no tag prefix.
     */
    public static JkGitVersioning of() {
        return new JkGitVersioning();
    }

    @JkDoc("If true, the version is computed from the current Git branch/tag.")
    public boolean enable = false;

    @JkDoc("Some prefer to prefix version tags like 'v1.3.1' instead of simply using '1.3.1'. " +
            "In such cases, this value can be set to 'v' or any other chosen prefix.")
    public String tagPrefix = "";


}
