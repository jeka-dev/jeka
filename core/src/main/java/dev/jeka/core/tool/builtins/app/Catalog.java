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
import dev.jeka.core.internal.utils.SystemUtils;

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
        listLines(catalogName, SystemUtils.getTerminalWidth()).forEach(System.out::println);  // NOSONAR: command output, also shown with --quiet
    }

    /**
     * Returns the compact listing of this catalog: the install and detail commands once, then one line per app with
     * its name, type, description (cut to fit the specified width) and the extra runtimes it supports.
     */
    List<String> listLines(String catalogName, int width) {
        List<String> lines = new ArrayList<>();
        lines.add("Install: " + JkAnsi.colorize(JkAnsi.Color.YELLOW, INSTALL_REPO_CMD + "<app>@" + catalogName
                + " [runtime=NATIVE|BUNDLE]"));
        lines.add("Details: " + JkAnsi.colorize(JkAnsi.Color.YELLOW, "jeka app: info repo=<app>@" + catalogName));
        lines.add("");
        int nameWidth = apps.keySet().stream().mapToInt(String::length).max().orElse(0);
        int typeWidth = apps.values().stream().mapToInt(info -> text(info.type).length()).max().orElse(0);
        int runtimeWidth = apps.values().stream().mapToInt(info -> runtimes(info).length()).max().orElse(0);
        for (Map.Entry<String, AppInfo> entry : apps.entrySet()) {
            AppInfo appInfo = entry.getValue();
            String name = StringUtils.padEnd(entry.getKey(), nameWidth, ' ');
            String type = StringUtils.padEnd(text(appInfo.type), typeWidth, ' ');
            String runtimes = runtimes(appInfo);
            int fixed = INDENT.length() + nameWidth + GAP.length() + typeWidth + GAP.length()
                    + (runtimeWidth == 0 ? 0 : GAP.length() + runtimeWidth);
            int descWidth = Math.max(MIN_DESC_WIDTH, width - fixed);
            String desc = cut(text(appInfo.description), descWidth);
            StringBuilder line = new StringBuilder(INDENT).append(JkAnsi.colorize(JkAnsi.Color.MAGENTA, name)).append(GAP).append(type)
                    .append(GAP);
            if (runtimeWidth == 0) {
                line.append(desc);
            } else {
                line.append(StringUtils.padEnd(desc, descWidth, ' ')).append(GAP).append(runtimes);
            }
            lines.add(line.toString().stripTrailing());
        }
        return lines;
    }

    /**
     * Prints all the details of an app of this catalog: description, repository, and the commands to run and install
     * it. Returns false if the catalog has no app with this name.
     */
    boolean printApp(String catalogName, String appName) {
        AppInfo appInfo = apps.get(appName);
        if (appInfo == null) {
            return false;
        }
        detailLines(catalogName, appName, appInfo).forEach(System.out::println);  // NOSONAR: idem
        return true;
    }

    static List<String> detailLines(String catalogName, String appName, AppInfo appInfo) {
        String installCmd = INSTALL_REPO_CMD + appName + "@" + catalogName;
        List<String[]> rows = new ArrayList<>();
        rows.add(new String[] {"Type", text(appInfo.type)});
        rows.add(new String[] {"Description", text(appInfo.description)});
        rows.add(new String[] {"Repository", text(appInfo.repo)});
        rows.add(new String[] {"Run", JkAnsi.colorize(JkAnsi.Color.YELLOW, "jeka -r " + appInfo.repo + " -p")});
        rows.add(new String[] {"Install", JkAnsi.colorize(JkAnsi.Color.YELLOW, installCmd)});
        if (appInfo.supportsNative) {
            rows.add(new String[] {"Install native", JkAnsi.colorize(JkAnsi.Color.YELLOW, installCmd + " runtime=NATIVE")});
        }
        if (appInfo.supportsBundle) {
            rows.add(new String[] {"Install desktop app", JkAnsi.colorize(JkAnsi.Color.YELLOW, installCmd + " runtime=BUNDLE")});
        }
        int labelWidth = rows.stream().mapToInt(row -> row[0].length()).max().orElse(0);
        List<String> lines = new ArrayList<>();
        lines.add(JkAnsi.colorize(JkAnsi.Color.MAGENTA, appName));
        rows.forEach(row -> lines.add(StringUtils.padEnd(row[0] + ":", labelWidth + 1, ' ') + " " + row[1]));
        return lines;
    }

    private static final String INDENT = "  ";

    private static final String GAP = "  ";

    private static final int MIN_DESC_WIDTH = 20;

    private static String runtimes(AppInfo appInfo) {
        List<String> runtimes = new ArrayList<>();
        if (appInfo.supportsNative) {
            runtimes.add("native");
        }
        if (appInfo.supportsBundle) {
            runtimes.add("bundle");
        }
        return String.join(", ", runtimes);
    }

    private static String text(String value) {
        return value == null ? "" : value.strip();
    }

    private static String cut(String text, int width) {
        if (text.length() <= width) {
            return text;
        }
        String ellipsis = SystemUtils.IS_WINDOWS ? "..." : "…";  // the Windows console is not in UTF-8 by default
        return text.substring(0, width - ellipsis.length()) + ellipsis;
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
