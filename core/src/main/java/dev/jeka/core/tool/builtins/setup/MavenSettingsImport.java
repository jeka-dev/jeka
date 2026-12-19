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

package dev.jeka.core.tool.builtins.setup;

import dev.jeka.core.api.file.JkPathFile;
import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.internal.utils.PathUtils;
import dev.jeka.core.tool.builtins.setup.MavenSettings.Mirror;
import dev.jeka.core.tool.builtins.setup.MavenSettings.Repo;
import dev.jeka.core.tool.builtins.setup.MavenSettings.Server;

import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.Set;
import java.util.function.UnaryOperator;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Imports the repositories of a Maven <i>settings.xml</i> as named JeKa repositories (<code>jeka.repos.&lt;name&gt;</code>).
 * Credentials are never written: they become references to environment variables.
 */
final class MavenSettingsImport {

    static final String PREFIX = "jeka.repos.";

    static final String DOWNLOAD_PROP = PREFIX + "download";

    private static final Pattern ENV_REF = Pattern.compile("^\\$\\{env\\.([^}]+)}$");

    private static final Pattern ENCRYPTED = Pattern.compile("^\\{[^}]+}$");

    // Names that JeKa gives a meaning to under jeka.repos.
    private static final Set<String> RESERVED_NAMES = Set.of("download", "publish");

    /**
     * A repository or mirror found in the settings.
     *
     * @param name The JeKa repository name, derived from the Maven id.
     * @param kind 'mirror of ...' or "profile '...'".
     * @param server The server whose id matches, or <code>null</code>.
     * @param configuredUrl The value of <code>jeka.repos.&lt;name&gt;</code> in global.properties, or <code>null</code>.
     */
    record Entry(String name, String id, String kind, String url, boolean mirrorsAll, Server server,
                 String configuredUrl) {

        boolean isConfigured() {
            return configuredUrl != null;
        }
    }

    /**
     * An environment variable to define.
     *
     * @param secret Whether its value must not be printed.
     * @param encrypted Whether its value is encrypted in settings.xml, so it must be set by hand.
     */
    record Variable(String name, String value, boolean secret, boolean encrypted) {
    }

    /**
     * What was written: the properties, and the variables they reference.
     */
    record Result(Map<String, String> props, List<Variable> variables) {

        static final Result EMPTY = new Result(Map.of(), List.of());
    }

    private enum Credential {
        USERNAME("username", "_USERNAME", false),
        PASSWORD("password", "_PASSWORD", true);

        final String prop;
        final String suffix;
        final boolean secret;

        Credential(String prop, String suffix, boolean secret) {
            this.prop = prop;
            this.suffix = suffix;
            this.secret = secret;
        }
    }

    private MavenSettingsImport() {
    }

    // ------------------------------------------------------------------------ list

    /**
     * Returns the mirrors, those mirroring everything first, then the repositories of the active profiles.
     */
    static List<Entry> entries(MavenSettings settings, Properties globalProps) {
        List<Entry> result = new ArrayList<>();
        Set<String> names = new HashSet<>();
        List<Mirror> mirrors = new ArrayList<>(settings.mirrors.values());
        mirrors.sort((m1, m2) -> Boolean.compare(m2.mirrorsAll(), m1.mirrorsAll()));
        for (Mirror mirror : mirrors) {
            String name = uniqueName(mirror.id(), names);
            result.add(new Entry(name, mirror.id(), "mirror of " + mirror.mirrorOf(), mirror.url(),
                    mirror.mirrorsAll(), settings.servers.get(mirror.id()), globalProps.getProperty(PREFIX + name)));
        }
        for (Repo repo : settings.activeRepos()) {
            String name = uniqueName(repo.id(), names);
            result.add(new Entry(name, repo.id(), "profile '" + repo.profileId() + "'", repo.url(), false,
                    settings.servers.get(repo.id()), globalProps.getProperty(PREFIX + name)));
        }
        return result;
    }

    static String render(List<Entry> entries, List<Path> files) {
        int nameWidth = entries.stream().mapToInt(e -> e.name().length()).max().orElse(0);
        int kindWidth = entries.stream().mapToInt(e -> kind(e).length()).max().orElse(0);
        int urlWidth = entries.stream().mapToInt(e -> e.url().length()).max().orElse(0);
        StringBuilder sb = new StringBuilder("Repositories found in ")
                .append(files.stream().map(Path::toString).collect(Collectors.joining(", "))).append(":\n");
        for (int i = 0; i < entries.size(); i++) {
            Entry entry = entries.get(i);
            String lineFormat = "  %-2d [%s] %-" + nameWidth + "s  %-" + kindWidth + "s  %-" + urlWidth + "s  %s";
            String line = String.format(lineFormat, i + 1, entry.isConfigured() ? "x" : " ", entry.name(),
                    kind(entry), entry.url(), credentials(entries, i));
            sb.append(line.stripTrailing()).append("\n");
        }
        return sb.toString();
    }

    private static String kind(Entry entry) {
        return entry.isConfigured() ? "already configured" : entry.kind();
    }

    private static String credentials(List<Entry> entries, int index) {
        Server server = entries.get(index).server();
        if (server == null) {
            return "";
        }
        for (int i = 0; i < index; i++) {
            Server other = entries.get(i).server();
            if (other != null && sameCredentials(server, other)) {
                return "credentials: same as " + (i + 1);
            }
        }
        return "credentials: server '" + server.id() + "'";
    }

    private static boolean sameCredentials(Server s1, Server s2) {
        return Objects.equals(s1.username(), s2.username()) && Objects.equals(s1.password(), s2.password())
                && s1.headers().equals(s2.headers());
    }

    // ------------------------------------------------------------------------ properties and variables

    /**
     * Returns the properties to write for the specified entries, and the variables they reference. A value shared
     * by several servers gets one variable.
     */
    static Result toProperties(List<Entry> entries) {
        Map<String, String> props = new LinkedHashMap<>();
        Variables variables = new Variables(entries);
        for (Entry entry : entries) {
            props.put(PREFIX + entry.name(), entry.url());
        }
        for (Credential credential : Credential.values()) {
            entries.stream()
                    .filter(entry -> entry.server() != null)
                    .forEach(entry -> putCredential(props, variables, entry, credential));
        }
        entries.stream()
                .filter(entry -> entry.server() != null)
                .forEach(entry -> entry.server().headers().forEach((header, value) -> {
                    if (value != null) {
                        putHeader(props, variables, entry, header, value);
                    }
                }));
        return new Result(props, new ArrayList<>(variables.byName.values()));
    }

    private static void putCredential(Map<String, String> props, Variables variables, Entry entry,
                                      Credential credential) {
        String value = credential == Credential.USERNAME ? entry.server().username() : entry.server().password();
        if (value != null) {
            props.put(PREFIX + entry.name() + "." + credential.prop, variables.reference(entry, value,
                    credential.name(), credential.suffix, credential.secret));
        }
    }

    private static void putHeader(Map<String, String> props, Variables variables, Entry entry, String header,
                                  String value) {
        String headerPart = "_" + envName(header);
        String suffix = headerPart.matches(".*(TOKEN|SECRET|PASSWORD)$") ? "" : "_TOKEN";
        props.put(PREFIX + entry.name() + ".headers." + header, variables.reference(entry, value,
                "header " + header, headerPart + suffix, true));
    }

    // The variables referenced by the properties: a value shared by several servers gets one variable
    private static final class Variables {

        private final List<Entry> entries;

        private final Map<String, Variable> byName = new LinkedHashMap<>();

        private final Map<String, Variable> byValue = new LinkedHashMap<>();  // by kind + value

        private Variables(List<Entry> entries) {
            this.entries = entries;
        }

        private String reference(Entry entry, String value, String kind, String suffix, boolean secret) {
            Matcher envRef = ENV_REF.matcher(value.trim());
            if (envRef.matches()) {
                return "${" + envRef.group(1) + "}";
            }
            Variable existing = byValue.get(kind + "\u0000" + value);
            if (existing != null) {
                return "${" + existing.name() + "}";
            }
            String base = baseName(entry, value, kind);
            String name = base + suffix;
            for (int i = 2; byName.containsKey(name); i++) {
                name = base + "_" + i + suffix;
            }
            Variable variable = new Variable(name, value, secret, ENCRYPTED.matcher(value.trim()).matches());
            byName.put(name, variable);
            byValue.put(kind + "\u0000" + value, variable);
            return "${" + name + "}";
        }

        // Named after the host common to the repositories sharing this value, otherwise after the first server id
        private String baseName(Entry entry, String value, String kind) {
            List<Entry> sharing = entries.stream()
                    .filter(e -> e.server() != null && value.equals(credentialValue(e.server(), kind)))
                    .toList();
            Set<String> hosts = sharing.stream().map(e -> host(e.url())).collect(Collectors.toSet());
            if (hosts.size() == 1 && hosts.iterator().next() != null) {
                return hostBaseName(hosts.iterator().next());
            }
            Server server = sharing.isEmpty() ? entry.server() : sharing.get(0).server();
            return envName(server.id());
        }
    }

    private static String credentialValue(Server server, String kind) {
        if (kind.equals(Credential.USERNAME.name())) {
            return server.username();
        }
        if (kind.equals(Credential.PASSWORD.name())) {
            return server.password();
        }
        return server.headers().get(kind.substring("header ".length()));
    }

    static String host(String url) {
        try {
            String host = URI.create(url.trim()).getHost();
            return host == null || host.isBlank() ? null : host.toLowerCase();
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    // nexus.mycompany.com -> NEXUS_MYCOMPANY
    static String hostBaseName(String host) {
        String result = host.startsWith("www.") ? host.substring(4) : host;
        int lastDot = result.lastIndexOf('.');
        if (lastDot > 0 && result.substring(lastDot + 1).matches("[a-z]+")) {
            result = result.substring(0, lastDot);
        }
        return envName(result);
    }

    // Upper case, with '_' for the other characters, not starting with a digit
    static String envName(String text) {
        String result = strip(text.toUpperCase().replaceAll("[^A-Z0-9]+", "_"), '_');
        if (result.isEmpty() || Character.isDigit(result.charAt(0))) {
            result = "REPO_" + result;
        }
        return result;
    }

    // A Maven id turned into a valid JeKa repository name: no dot, as the name is followed by '.username'...
    static String propertyName(String mavenId) {
        String result = strip(mavenId.trim().replaceAll("[^A-Za-z0-9_-]+", "-"), '-');
        if (result.isEmpty()) {
            result = "repo";
        }
        return RESERVED_NAMES.contains(result) ? result + "-repo" : result;
    }

    // Removes the leading and trailing occurrences of the specified character
    private static String strip(String text, char c) {
        int start = 0;
        int end = text.length();
        while (start < end && text.charAt(start) == c) {
            start++;
        }
        while (end > start && text.charAt(end - 1) == c) {
            end--;
        }
        return text.substring(start, end);
    }

    private static String uniqueName(String mavenId, Set<String> names) {
        String base = propertyName(mavenId);
        String result = base;
        for (int i = 2; !names.add(result); i++) {
            result = base + "-" + i;
        }
        return result;
    }

    // ------------------------------------------------------------------------ run

    /**
     * Lists the repositories of the settings, asks which ones to import (or takes <code>select</code>), and writes
     * them in the properties file.
     *
     * @param prompt Asks a question and returns the answer, or <code>null</code> without interactive terminal.
     * @param clipboard Copies a text to the clipboard, returns <code>false</code> when it can't.
     */
    static Result run(MavenSettings settings, List<Path> files, Path propFile, String select,
                      UnaryOperator<String> prompt, Predicate<String> clipboard, boolean windows) {
        Properties globalProps = Files.exists(propFile) ? PathUtils.readPropertyFile(propFile) : new Properties();
        List<Entry> entries = entries(settings, globalProps);
        warnPassphrases(entries);
        if (entries.isEmpty()) {
            JkLog.info("No repository or mirror found in %s.", files);
            return Result.EMPTY;
        }
        JkLog.info(render(entries, files));
        Selection selection = select(entries, select, prompt);
        if (selection == null) {
            return Result.EMPTY;
        }

        List<Entry> chosen = chosen(entries, selection, prompt);
        Entry mirrorAll = chosen.stream().filter(Entry::mirrorsAll).findFirst().orElse(null);
        if (mirrorAll != null) {
            chosen.stream().filter(entry -> entry != mirrorAll).forEach(entry ->
                    JkLog.info("%s not imported: mirror %s replaces every repository.", entry.name(),
                            mirrorAll.name()));
            chosen = List.of(mirrorAll);
        }
        if (chosen.isEmpty()) {
            JkLog.info("Nothing changed in %s.", propFile);
            return Result.EMPTY;
        }

        Result result = toProperties(chosen);
        Map<String, String> props = new LinkedHashMap<>(result.props());
        String download = downloadValue(entries, chosen, mirrorAll);
        String currentDownload = globalProps.getProperty(DOWNLOAD_PROP);
        if (currentDownload == null || currentDownload.trim().equals(download)
                || confirmReplace(DOWNLOAD_PROP, currentDownload.trim(), download, prompt)) {
            props.put(DOWNLOAD_PROP, download);
        }

        JkPathFile.of(propFile).createIfNotExists();
        PropFile file = new PropFile(propFile);
        props.forEach(file::replaceProp);
        JkLog.info(summary(propFile, chosen, props, download));
        printVariables(result.variables(), prompt, clipboard, windows);
        return new Result(props, result.variables());
    }

    // The selected entries, in the order of the list, without the configured ones the user chose to keep
    private static List<Entry> chosen(List<Entry> entries, Selection selection, UnaryOperator<String> prompt) {
        List<Entry> chosen = new ArrayList<>();
        for (int i = 0; i < entries.size(); i++) {
            Entry entry = entries.get(i);
            boolean selected = selection.all ? !entry.isConfigured() : selection.items.containsKey(i + 1);
            if (selected && (!entry.isConfigured()
                    || confirmReplace(PREFIX + entry.name(), entry.configuredUrl(), entry.url(), prompt))) {
                chosen.add(entry);
            }
        }
        return chosen;
    }

    private static String summary(Path propFile, List<Entry> chosen, Map<String, String> props, String download) {
        StringBuilder summary = new StringBuilder("Written in " + propFile + ":\n");
        int nameWidth = chosen.stream().mapToInt(entry -> entry.name().length()).max().orElse(0);
        String nameFormat = "%-" + nameWidth + "s  ";
        chosen.forEach(entry -> summary.append("  ").append(entry.isConfigured() ? "replaced " : "added    ")
                .append(String.format(nameFormat, entry.name())).append(entry.url()).append("\n"));
        if (props.containsKey(DOWNLOAD_PROP)) {
            summary.append("  ").append(DOWNLOAD_PROP).append("=").append(download).append("\n");
        }
        return summary.toString().stripTrailing();
    }

    // The chosen entries and those already configured, in the order of the list; only the mirror of '*' if chosen
    private static String downloadValue(List<Entry> entries, List<Entry> chosen, Entry mirrorAll) {
        if (mirrorAll != null) {
            return mirrorAll.name();
        }
        return entries.stream()
                .filter(entry -> chosen.contains(entry) || entry.isConfigured())
                .map(Entry::name)
                .collect(Collectors.joining(", "));
    }

    private static Selection select(List<Entry> entries, String select, UnaryOperator<String> prompt) {
        if (select != null && !select.isBlank()) {
            Selection selection = Selection.parse(select, entries.size(), line -> 1);
            return selection.isNone() ? null : selection;
        }
        if (prompt == null) {
            JkLog.info("No interactive terminal: nothing written. Pass all=true or select=1,2 to import.");
            return null;
        }
        Answer answer = askAll(prompt);
        if (answer == Answer.ALL) {
            return Selection.parse("all", entries.size(), line -> 1);
        }
        return answer == Answer.CHOOSE ? askWhich(entries, prompt) : null;
    }

    private enum Answer { ALL, NONE, CHOOSE }

    private static Answer askAll(UnaryOperator<String> prompt) {
        while (true) {
            String answer = prompt.apply("Import all of them? [Y]es / [n]o / [c]hoose: ");
            String text = answer == null ? "n" : answer.trim().toLowerCase();
            if (text.isEmpty() || text.equals("y") || text.equals("yes")) {
                return Answer.ALL;
            }
            if (text.equals("n") || text.equals("no")) {
                return Answer.NONE;
            }
            if (text.equals("c") || text.equals("choose")) {
                return Answer.CHOOSE;
            }
        }
    }

    private static Selection askWhich(List<Entry> entries, UnaryOperator<String> prompt) {
        while (true) {
            String answer = prompt.apply("Which ones? (all, none, or numbers such as 1,2): ");
            if (answer == null) {
                return null;
            }
            try {
                Selection selection = Selection.parse(answer, entries.size(), line -> 1);
                return selection.isNone() ? null : selection;
            } catch (IllegalArgumentException e) {
                JkLog.warn(e.getMessage());
            }
        }
    }

    private static boolean confirmReplace(String key, String oldValue, String newValue,
                                          UnaryOperator<String> prompt) {
        JkLog.warn("%s is already configured.%n  old: %s%n  new: %s", key, oldValue, newValue);
        String answer = prompt == null ? null : prompt.apply("Replace? (y/N) ");
        boolean result = answer != null && answer.trim().equalsIgnoreCase("y");
        if (!result) {
            JkLog.info("%s kept%s.", key, prompt == null ? " (no interactive terminal to confirm)" : "");
        }
        return result;
    }

    private static void warnPassphrases(List<Entry> entries) {
        entries.stream().map(Entry::server).filter(Objects::nonNull).distinct()
                .filter(server -> server.passphrase() != null)
                .forEach(server -> JkLog.warn("Passphrase of server '%s' not imported: JeKa repositories have no " +
                        "private key setting.", server.id()));
    }

    // ------------------------------------------------------------------------ variables

    private static void printVariables(List<Variable> variables, UnaryOperator<String> prompt,
                                       Predicate<String> clipboard, boolean windows) {
        if (variables.isEmpty()) {
            return;
        }
        JkLog.info("Define these environment variables, in your shell profile, a password manager, or the " +
                "jeka.local.properties of a build:\n"
                + variableLines(variables, false, windows).stripTrailing().replaceAll("(?m)^", "  "));
        variables.stream().filter(Variable::encrypted).forEach(variable -> JkLog.warn(
                "%s: the value is encrypted in settings.xml (Maven master password). Set it by hand.",
                variable.name()));
        if (prompt == null) {
            return;
        }
        String answer = prompt.apply("Copy the variable definitions, with their values, to the clipboard? (y/N) ");
        if (answer == null || !answer.trim().equalsIgnoreCase("y")) {
            return;
        }
        if (clipboard.test(variableLines(variables, true, windows))) {
            JkLog.info("Copied to the clipboard. Clipboard managers may keep a history: clear it once pasted.");
        } else {
            JkLog.warn("No clipboard available: define the variables by hand.");
        }
    }

    /**
     * Returns the lines defining the variables, for bash/zsh or Windows, with or without their values.
     * Encrypted values are never written: they get a placeholder and a comment.
     */
    static String variableLines(List<Variable> variables, boolean withValues, boolean windows) {
        StringBuilder sb = new StringBuilder();
        String comment = windows ? "REM " : "# ";
        for (Variable variable : variables) {
            String value = "...";
            if (withValues && variable.encrypted()) {
                sb.append(comment).append(variable.name())
                        .append(": encrypted in settings.xml, replace the placeholder by the value\n");
                value = "<value>";
            } else if (withValues) {
                value = variable.value();
            }
            if (windows) {
                sb.append("setx ").append(variable.name()).append(" \"").append(value.replace("\"", "\\\""))
                        .append("\"\n");
            } else {
                sb.append("export ").append(variable.name()).append("='").append(value.replace("'", "'\\''"))
                        .append("'\n");
            }
        }
        return sb.toString();
    }

}
