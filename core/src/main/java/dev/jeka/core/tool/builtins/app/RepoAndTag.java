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

package dev.jeka.core.tool.builtins.app;

import dev.jeka.core.api.utils.JkUtilsAssert;
import dev.jeka.core.api.utils.JkUtilsString;

/**
 * A Git repository URL, optionally with a tag (rendered as <code>repoUrl#tag</code>).
 */
class RepoAndTag {

    RepoAndTag(String repoUrl, String tag) {
        JkUtilsAssert.argument(tag == null || isTagNameValid(tag), "Invalid '%s' tag name.", tag);
        this.repoUrl = repoUrl;
        this.tag = tag;
    }

    final String repoUrl;

    final String tag;

    boolean hasTag() {
        return !JkUtilsString.isBlank(this.tag);  // check on nullity fails
    }

    @Override
    public String toString() {
        return repoUrl + "#" + tag;
    }

    private static boolean isTagNameValid(String tagName) {
        return !JkUtilsString.endsWithAny(tagName, "\\", "?", "~", "^", ":", "*" , "[", "@", "//");
    }

}
