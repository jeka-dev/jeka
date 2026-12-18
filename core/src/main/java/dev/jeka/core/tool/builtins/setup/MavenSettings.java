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

import org.xml.sax.SAXException;
import javax.xml.parsers.ParserConfigurationException;
import java.io.IOException;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The parts of a Maven <i>settings.xml</i> that declare repositories: servers (credentials), mirrors, and the
 * repositories of the active profiles.
 */
final class MavenSettings {

    record Server(String id, String username, String password, String passphrase, Map<String, String> headers) {
    }

    record Mirror(String id, String url, String mirrorOf) {

        boolean mirrorsAll() {
            return "*".equals(mirrorOf.trim());
        }
    }

    /**
     * A <code>repository</code> or <code>pluginRepository</code> of a profile.
     */
    record Repo(String id, String url, String profileId) {
    }

    record Profile(String id, boolean activeByDefault, List<Repo> repos) {
    }

    final Map<String, Server> servers = new LinkedHashMap<>();

    final Map<String, Mirror> mirrors = new LinkedHashMap<>();

    final Map<String, Profile> profiles = new LinkedHashMap<>();

    final Set<String> activeProfiles = new LinkedHashSet<>();

    /**
     * Reads the specified files, in order of precedence: the elements of a file, by id, win over those of the
     * following files, as Maven does with the user settings and the global ones. Missing files are skipped.
     */
    static MavenSettings read(List<Path> files) throws IOException, ParserConfigurationException, SAXException {
        MavenSettings result = new MavenSettings();
        for (Path file : files) {
            if (Files.isRegularFile(file)) {
                result.addFallback(parse(file));
            }
        }
        return result;
    }

    /**
     * Returns the repositories of the active profiles: those of <code>activeProfiles</code>, and those
     * active by default. A repository id is listed once, from the first profile declaring it.
     */
    List<Repo> activeRepos() {
        Map<String, Repo> result = new LinkedHashMap<>();
        for (Profile profile : profiles.values()) {
            if (activeProfiles.contains(profile.id) || profile.activeByDefault) {
                profile.repos.forEach(repo -> result.putIfAbsent(repo.id, repo));
            }
        }
        return new ArrayList<>(result.values());
    }

    private void addFallback(MavenSettings other) {
        other.servers.forEach(servers::putIfAbsent);
        other.mirrors.forEach(mirrors::putIfAbsent);
        other.profiles.forEach(profiles::putIfAbsent);
        activeProfiles.addAll(other.activeProfiles);
    }

    private static MavenSettings parse(Path file) throws IOException, ParserConfigurationException, SAXException {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
        Document document;
        try (InputStream is = Files.newInputStream(file)) {
            document = factory.newDocumentBuilder().parse(is);
        }
        Element root = document.getDocumentElement();
        MavenSettings result = new MavenSettings();
        for (Element server : children(child(root, "servers"), "server")) {
            String id = text(server, "id");
            if (id != null) {
                result.servers.put(id, new Server(id, text(server, "username"), text(server, "password"),
                        text(server, "passphrase"), headers(server)));
            }
        }
        for (Element mirror : children(child(root, "mirrors"), "mirror")) {
            String id = text(mirror, "id");
            String url = text(mirror, "url");
            if (id != null && url != null) {
                result.mirrors.put(id, new Mirror(id, url, orEmpty(text(mirror, "mirrorOf"))));
            }
        }
        for (Element profile : children(child(root, "profiles"), "profile")) {
            Profile parsed = profile(profile);
            result.profiles.put(parsed.id, parsed);
        }
        for (Element activeProfile : children(child(root, "activeProfiles"), "activeProfile")) {
            result.activeProfiles.add(activeProfile.getTextContent().trim());
        }
        return result;
    }

    private static Map<String, String> headers(Element server) {
        Map<String, String> headers = new LinkedHashMap<>();
        Element httpHeaders = child(child(server, "configuration"), "httpHeaders");
        for (Element property : children(httpHeaders, "property")) {
            String name = text(property, "name");
            if (name != null) {
                headers.put(name, text(property, "value"));
            }
        }
        return headers;
    }

    private static Profile profile(Element profile) {
        String id = orEmpty(text(profile, "id"));
        boolean activeByDefault = "true".equalsIgnoreCase(text(child(profile, "activation"), "activeByDefault"));
        List<Repo> repos = new ArrayList<>();
        for (String[] tags : List.of(new String[] {"repositories", "repository"},
                new String[] {"pluginRepositories", "pluginRepository"})) {
            for (Element repo : children(child(profile, tags[0]), tags[1])) {
                String repoId = text(repo, "id");
                String url = text(repo, "url");
                if (repoId != null && url != null) {
                    repos.add(new Repo(repoId, url, id));
                }
            }
        }
        return new Profile(id, activeByDefault, repos);
    }

    private static String orEmpty(String value) {
        return value == null ? "" : value;
    }

    private static Element child(Element parent, String tag) {
        if (parent == null) {
            return null;
        }
        NodeList nodes = parent.getChildNodes();
        for (int i = 0; i < nodes.getLength(); i++) {
            Node node = nodes.item(i);
            if (node instanceof Element element && tag.equals(element.getTagName())) {
                return element;
            }
        }
        return null;
    }

    private static List<Element> children(Element parent, String tag) {
        List<Element> result = new ArrayList<>();
        if (parent == null) {
            return result;
        }
        NodeList nodes = parent.getChildNodes();
        for (int i = 0; i < nodes.getLength(); i++) {
            if (nodes.item(i) instanceof Element element && tag.equals(element.getTagName())) {
                result.add(element);
            }
        }
        return result;
    }

    // The trimmed text of the child element, or null when absent or empty
    private static String text(Element parent, String tag) {
        Element child = child(parent, tag);
        if (child == null) {
            return null;
        }
        String result = child.getTextContent().trim();
        return result.isEmpty() ? null : result;
    }

}
