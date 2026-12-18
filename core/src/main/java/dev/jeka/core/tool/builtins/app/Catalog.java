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

import dev.jeka.core.api.system.JkAnsi;
import dev.jeka.core.api.system.JkProperties;
import dev.jeka.core.internal.utils.IOUtils;
import dev.jeka.core.internal.utils.StringUtils;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.MalformedURLException;
import java.util.*;

/**
 * A catalog of apps, loaded from a properties file where each app is described by
 * <code>app.[name].desc|repo|type|native|bundle</code> entries.
 */
class Catalog {

    private static final String INSTALL_REPO_CMD = "jeka app: install repo=";

    static final String GITHUB_URL = "https://github.com/";

    private final Map<String, AppInfo> apps;

    private Catalog(Map<String, AppInfo> apps) {
        this.apps = apps;
    }

    static Catalog of(String url) {
        try (InputStream inputStream = IOUtils.toUrl(url).openStream()) {
            Properties properties = new Properties();
            properties.load(inputStream);
            JkProperties props = JkProperties.ofProperties(properties);
            Map<String, AppInfo>  apps = appEntries(props);
            return new Catalog(apps);
        } catch (MalformedURLException e) {
            throw new IllegalArgumentException("Invalid URL: " + url, e);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }

    }

    AppInfo getAppInfo(String name) {
        return apps.get(name);
    }

    void print(String catalogName) {
        System.out.print(text(catalogName));  // NOSONAR: command output, also shown with --quiet
    }

    // Non-private for testing
    String text(String catalogName) {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, AppInfo> entry : apps.entrySet()) {
            String appName = entry.getKey();
            AppInfo appInfo = entry.getValue();
            sb.append(JkAnsi.colorize(JkAnsi.Color.MAGENTA, appName)).append('\n');
            sb.append("Type: ").append(appInfo.type).append('\n');
            sb.append("Desc: ").append(appInfo.description).append('\n');
            sb.append("Run : ").append(JkAnsi.colorize(JkAnsi.Color.YELLOW, "jeka -r " + appInfo.repo + " -p"))
                    .append('\n');
            int longestMsg = "Install as java cmd-line".length();
            if (appInfo.supportsNative) {
                longestMsg = "Install as native command-line".length();
            }
            String javaMsg = StringUtils.padEnd("Install as java command-line", longestMsg, ' ');
            sb.append(javaMsg).append(": ")
                    .append(JkAnsi.colorize(JkAnsi.Color.YELLOW, INSTALL_REPO_CMD + appName + "@" + catalogName))
                    .append('\n');
            if (appInfo.supportsNative) {
                sb.append("Install as native command-line: ").append(JkAnsi.colorize(JkAnsi.Color.YELLOW,
                        INSTALL_REPO_CMD + appName + "@" + catalogName + " runtime=NATIVE")).append('\n');
            }
            if (appInfo.supportsBundle) {
                String bundableMsg = StringUtils.padEnd("Install as desktop app:", longestMsg, ' ');
                sb.append(bundableMsg).append(": ").append(JkAnsi.colorize(JkAnsi.Color.YELLOW,
                        INSTALL_REPO_CMD + appName + "@" + catalogName + " runtime=BUNDLE")).append('\n');
            }
            sb.append('\n');
        }
        return sb.toString();
    }

    private static Map<String, AppInfo> appEntries(JkProperties properties) {
        Map<String, String> appPros = properties.getAllStartingWith("app.", false);
        List<String> appNames = appPros.keySet().stream()
                .map(key -> StringUtils.substringBeforeFirst(key, "."))
                .filter(candidate -> !StringUtils.isBlank(candidate))
                .distinct()
                .toList();
        Map<String, AppInfo> result = new TreeMap<>();
        for (String appName : appNames) {
            Map<String, String> map = JkProperties.ofMap(appPros).getAllStartingWith(appName + ".", false);
            AppInfo appInfo = new AppInfo(
                    map.get("desc"),
                    map.get("repo"),
                    map.get("type"),
                    map.get("native"),
                    map.get("bundle"));
            result.put(appName, appInfo);
        }
        return result;
    }

    /**
     * Description of an app, as declared in a catalog.
     */
    static class AppInfo {

        /**
         * Creates an app description.
         *
         * @param supportsNative "true" if the app can be installed as a native executable.
         * @param supportsBundle "true" if the app can be installed as a bundle (desktop app).
         */
        public AppInfo(String description, String repo, String type, String supportsNative, String supportsBundle) {
            this.description = description;
            this.repo = repo;
            this.type = type;
            this.supportsNative = "true".equals(supportsNative);
            this.supportsBundle = "true".equals(supportsBundle);
        }

        /** Human-readable description of the app. */
        public final String description;

        /** URL of the Git repository hosting the app sources. */
        public final String repo;

        /** Kind of app, as declared in the catalog. */
        public final String type;

        /** True if the app can be installed as a native executable. */
        public final boolean supportsNative;

        /** True if the app can be installed as a bundle (desktop app). */
        public final boolean supportsBundle;


    }




}
