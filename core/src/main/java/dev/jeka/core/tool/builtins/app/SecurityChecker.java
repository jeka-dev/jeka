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

import dev.jeka.core.api.system.JkLocator;
import dev.jeka.core.api.system.JkProperties;
import dev.jeka.core.internal.utils.StringUtils;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.Locale;
import java.util.Objects;

/**
 * Checks that the Git URL of an app to install or run is trusted. URLs of <code>github.com/jeka-dev/</code> are
 * trusted by default; others must match an entry of the <code>jeka.app.url.trusted</code> property of the global
 * properties file.
 */
class SecurityChecker {

    private SecurityChecker() {
        // Not meant to be instantiated
    }

    static final String GIT_TRUSTED_URL_PREFIX_PROP = "jeka.app.url.trusted";

    private static final String APPROVED_URL_PROP = "github.com/jeka-dev/";

    private static final String URL_SEPARATOR = " ";

    private static final String DOT_GIT = ".git";

    static final Path GLOBAL_PROP_FILE = JkLocator.getGlobalPropertiesFile();

    static boolean isAllowed(String gitUrl) {
        if (isTrustedBy(gitUrl, APPROVED_URL_PROP)) {
            return true;
        }
        JkProperties props = JkProperties.ofFile(GLOBAL_PROP_FILE);
        String approvedUrlString = props.get(GIT_TRUSTED_URL_PREFIX_PROP);
        if (StringUtils.isBlank(approvedUrlString)) {
            return false;
        }
        return Arrays.stream(approvedUrlString.split(URL_SEPARATOR))
                .anyMatch(trusted -> isTrustedBy(gitUrl, trusted));
    }

    /*
     * A trusted entry matches whole path segments: 'github.com/foo' matches 'github.com/foo/bar' but
     * not 'github.com/foo-bar/baz'. An entry ending with '.git' designates a single repository.
     */
    // non-private for testing
    static boolean isTrustedBy(String gitUrl, String trustedEntry) {
        String url = parseGitUrl(gitUrl);
        String entry = parseGitUrl(trustedEntry);
        while (entry.endsWith("/")) {
            entry = entry.substring(0, entry.length() - 1);
        }
        while (url.endsWith("/")) {
            url = url.substring(0, url.length() - 1);
        }
        if (entry.isEmpty() || isSuspicious(url)) {
            return false;
        }
        if (withoutDotGit(url).equals(withoutDotGit(entry))) {
            return true;
        }
        return !entry.endsWith(DOT_GIT) && url.startsWith(entry + "/");
    }

    // Such urls can be resolved by Git to another location than the one they start with.
    private static boolean isSuspicious(String url) {
        if (url.contains("%") || url.contains("\\") || url.contains("//") || url.contains("@")
                || url.matches("(?s).*[\\s\\p{Cntrl}].*")) {
            return true;
        }
        return Arrays.stream(url.split("/")).anyMatch(segment -> segment.equals(".") || segment.equals(".."));
    }

    private static String withoutDotGit(String url) {
        return url.endsWith(DOT_GIT) ? url.substring(0, url.length() - DOT_GIT.length()) : url;
    }

    static void addTrustedUrl(String allowedUrl) {
        String sanitized = parseGitUrl(allowedUrl);
        PropFile propFile = new PropFile(GLOBAL_PROP_FILE);
        propFile.appendValueToMultiValuedProp(GIT_TRUSTED_URL_PREFIX_PROP, sanitized, URL_SEPARATOR);
    }

    /*
     * Returns the url as [host]/[path], without protocol, user info and tag.
     */
    // non-private for testing
    static String parseGitUrl(String gitUrl) {
        String url = Objects.requireNonNullElse(gitUrl, "").trim();
        int fragmentIndex = url.indexOf('#');
        if (fragmentIndex >= 0) {
            url = url.substring(0, fragmentIndex);
        }
        int protocolIndex = url.indexOf("://");
        boolean scpLike = protocolIndex < 0;
        if (!scpLike) {
            url = url.substring(protocolIndex + 3);
        }
        int slashIndex = url.indexOf('/');
        String authority = slashIndex < 0 ? url : url.substring(0, slashIndex);
        String path = slashIndex < 0 ? "" : url.substring(slashIndex);

        // In the 'user@host:path' notation, Git takes the host before the first ':'. What follows is the path,
        // even if it contains a '@': 'git@evil.com:x@github.com/owner/repo' is located on evil.com.
        String hostPart = authority;
        String afterHost = "";
        int scpColonIndex = scpLike ? authority.indexOf(':') : -1;
        if (scpColonIndex >= 0) {
            hostPart = authority.substring(0, scpColonIndex);
            afterHost = authority.substring(scpColonIndex);
        }

        // The user info is removed only when unambiguous. Otherwise, the '@' is kept and the url is not trusted.
        int atIndex = hostPart.indexOf('@');
        if (atIndex >= 0 && atIndex == hostPart.lastIndexOf('@')) {
            hostPart = hostPart.substring(atIndex + 1);
        }
        authority = hostPart + afterHost;

        // 'host:owner/repo' notation. The owner must be kept. A port number is part of the host.
        int colonIndex = authority.indexOf(':');
        if (colonIndex >= 0 && !authority.substring(colonIndex + 1).matches("\\d+")) {
            path = "/" + authority.substring(colonIndex + 1) + path;
            path = path.startsWith("//") ? path.substring(1) : path;
            authority = authority.substring(0, colonIndex);
        }
        return authority.toLowerCase(Locale.ROOT) + path;
    }
}
