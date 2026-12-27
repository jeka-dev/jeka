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

import dev.jeka.core.internal.utils.AssertUtils;
import dev.jeka.core.internal.utils.StringUtils;

/**
 * A Git repository URL, optionally with a tag (rendered as <code>repoUrl#tag</code>).
 */
class RepoAndTag {

    RepoAndTag(String repoUrl, String tag) {
        AssertUtils.argument(tag == null || isTagNameValid(tag), "Invalid '%s' tag name.", tag);
        this.repoUrl = repoUrl;
        this.tag = tag;
    }

    final String repoUrl;

    /** A tag, or the full hash of a commit. */
    final String tag;

    boolean hasTag() {
        return !StringUtils.isBlank(this.tag);  // check on nullity fails
    }

    /**
     * Returns whether the tag is actually the full hash of a commit.
     */
    boolean isCommit() {
        return isCommit(tag);
    }

    static boolean isCommit(String value) {
        return value != null && value.matches("[0-9a-fA-F]{40}");
    }

    @Override
    public String toString() {
        return repoUrl + "#" + tag;
    }

    private static boolean isTagNameValid(String tagName) {
        return !StringUtils.endsWithAny(tagName, "\\", "?", "~", "^", ":", "*" , "[", "@", "//");
    }

}
