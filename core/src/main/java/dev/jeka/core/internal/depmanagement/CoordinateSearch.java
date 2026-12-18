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

package dev.jeka.core.internal.depmanagement;

import dev.jeka.core.api.depmanagement.JkVersion;
import dev.jeka.core.api.depmanagement.JkRepo;
import dev.jeka.core.internal.marshalling.xml.DomDocument;
import dev.jeka.core.internal.marshalling.xml.DomElement;
import dev.jeka.core.internal.marshalling.xml.DomXPath;
import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.internal.utils.NetUtils;
import dev.jeka.core.internal.utils.StringUtils;
import dev.jeka.core.internal.utils.XmlUtils;
import org.w3c.dom.Document;

import javax.xml.xpath.XPathExpression;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Searches module coordinates and versions in a repository, using its search API: the Maven Central search API,
 * or the Lucene search API of Nexus repositories.<p>
 * The criteria tells what is searched: <i>group</i> searches modules by text, <i>group:</i> lists the
 * modules of a group, and <i>group:name:</i> lists the versions of a module, latest first.
 */
public class CoordinateSearch {

    private static final Map<String, String> REPO_API_URL = new HashMap<>();

    private static XPathExpression orgMavenSearchSpellSuggestionXpath;

    private static XPathExpression orgMmavenSearchIdsXpath;

    static {
        REPO_API_URL.put(JkRepo.MAVEN_CENTRAL_URL, "https://search.maven.org/solrsearch/select");
    }

    /**
     * Nexus repositories generally provide a REST API for Lucene-style queries.
     * This is the path where this API is exposed by default.
     */
    public static final String LUCENE_API_STANDARD_PATH = "/service/local/lucene/search";

    private String apiUrl;

    private String repoBaseUrl;

    private int timeout = 5000;

    private String groupOrNameCriteria;

    private CoordinateSearch() {
    }

    /**
     * Creates a search with no repository. An API URL must then be set with {@link #setApiUrl(String)}.
     */
    public static CoordinateSearch of() {
        return new CoordinateSearch();
    }

    /**
     * Creates a search on the specified repository. For Maven Central, the Maven Central search API is used.
     * Otherwise, the Lucene API is looked up at the repository URL, then at its parent URLs.
     */
    public static CoordinateSearch of(JkRepo repo) {
        CoordinateSearch result = of();
        String repoUrl = repo.getUrl().toString();
        String resolvedUrl = REPO_API_URL.get(repoUrl);
        if (resolvedUrl != null) {
            result.setApiUrl(resolvedUrl);
        } else {
            result.repoBaseUrl = repoUrl;
        }
        return result;
    }

    /**
     * Sets the URL of the search API to query.
     */
    public CoordinateSearch setApiUrl(String url) {
        this.apiUrl = url;
        return this;
    }

    /**
     * Sets the timeout for the search operation.
     *
     * @param timeout the timeout duration in milliseconds
     */
    public CoordinateSearch setTimeout(int timeout) {
        this.timeout = timeout;
        return this;
    }

    /**
     * Sets the group or name criteria for the search.
     *
     * @param groupOrNameCriteria the group or name pattern to be used as a search criterion.
     *                            Example: 'org.springframework.boot:spring-boot-dependencies::'
     */
    public CoordinateSearch setGroupOrNameCriteria(String groupOrNameCriteria) {
        this.groupOrNameCriteria = groupOrNameCriteria;
        return this;
    }

    /**
     * Runs the search and returns the matching coordinates or versions. Returns an empty list if no criteria is set.
     *
     * @throws IllegalStateException if no search API is found.
     * @throws java.io.UncheckedIOException if the request fails.
     */
    public List<String> search()  {
        if (StringUtils.isBlank(this.groupOrNameCriteria)) {
            return Collections.emptyList();
        }
        String baseCandidtate = this.repoBaseUrl;
        List<String> result;
        String url;
        do  {
            url = getApiUrl(baseCandidtate);
            try {
                result = search(url);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            if (result == null) {
                JkLog.verbose("No API found at %s (404).", url);
                baseCandidtate = getParentUrl(baseCandidtate);
                if (baseCandidtate == null) {
                    break;
                }
            }
        } while (result == null);
        if (result == null) {
            throw new IllegalStateException("No search API found on repo " + url);
        } else {
            if (repoBaseUrl != null) {
                REPO_API_URL.putIfAbsent(repoBaseUrl, url);
            }
        }
        if (showVersion()) {
            result = result.stream()
                    .sorted(new VersionedComparator().reversed())
                    .collect(Collectors.toList());
        }
        return result;
    }

    private List<String> search(String apiUrl) throws IOException {
        String query = createQuery();
        String encodedQuery = URLEncoder.encode(query, "UTF-8");
        String versionParam = showVersion() ? "&core=gav" : "";
        URL aUrl = new URL(apiUrl + "?q=" + encodedQuery + versionParam + "&wt=xml&rows=200");
        HttpURLConnection con = (HttpURLConnection) aUrl.openConnection();
        con.setRequestMethod("GET");
        con.setReadTimeout(timeout);
        con.setRequestProperty("accept", "application/xml");
        con.setAllowUserInteraction(true);
        int code = con.getResponseCode();
        if (code == 404) {
            return null;
        }
        NetUtils.assertResponseOk(con, null);
        try (BufferedReader in = new BufferedReader(new InputStreamReader(con.getInputStream()))) {
            Document domDoc = XmlUtils.documentFrom(in);
            DomDocument doc = DomDocument.of(domDoc);
            return toResult(doc);
        }
    }

    private String getApiUrl(String baseCandidate) {
        if (apiUrl != null) {
            return  apiUrl;
        }
        if (StringUtils.isBlank(baseCandidate)) {
            throw new IllegalStateException("No url search or repository has been defined.");
        }
        return getApiUrlForLuceneFromRepoUrl(baseCandidate);
    }

    private static String getParentUrl(String url) {
        String trimmedUrl = removeTrailingSlash(url);
        String result = StringUtils.substringBeforeLast(trimmedUrl, "/");
        if (result.endsWith("/")) {
            return null; // url is http://
        }
        return result;
    }

    private static String getApiUrlForLuceneFromRepoUrl(String repoBaseUrl) {
        repoBaseUrl = removeTrailingSlash(repoBaseUrl);
        return repoBaseUrl + LUCENE_API_STANDARD_PATH;
    }

    private static String removeTrailingSlash(String url) {
        if (url.endsWith("/")) {
            return url.substring(0, url.length()-1);
        }
        return url;
    }

    private String createQuery() {
        int separatorCount = StringUtils.countOccurrence(this.groupOrNameCriteria, ':');
        String[] tokens = this.groupOrNameCriteria.split(":");
        if (separatorCount == 0) {
            return tokens[0];
        }
        if (separatorCount == 1) {
            return "g:" + tokens[0];
        }
        if (separatorCount >= 2) {
            return "g:" + tokens[0] + " AND a:" + tokens[1];
        }
        return String.join("", tokens);
    }

    private boolean showVersion() {
        int separatorCount = StringUtils.countOccurrence(this.groupOrNameCriteria, ':');
        return separatorCount >=2;
    }

    private List<String> toResult(DomDocument domDocument) {
        String rootName = domDocument.root().getW3cElement().getTagName();
        if ("searchNGResponse".equals(rootName)) {
            return toResultFromLuceneSearch(domDocument);
        } else if ("response".equals(rootName)) {
            return toResultFromOrgMavenSearch(domDocument, showVersion());
        } else {
            domDocument.print(JkLog.getOutPrintStream());
            throw new IllegalStateException("Can not parse search response.");
        }

    }

    // see https://central.sonatype.org/search/rest-api-guide/
    private static List<String> toResultFromOrgMavenSearch(DomDocument domDocument, boolean showVersion) {
        List<String> result = domDocument.root().xPath(orgMavenSearchCentralIds()).stream()
                .map(el -> {
                    String base = el.text();
                    if (!showVersion) {
                        return base;
                    }
                    return base;
                })
                .collect(Collectors.toList());
        if (result.isEmpty()) {
            result = domDocument.root().xPath(orgMavenSearchSpellSuggest()).stream()
                    .map(el -> el.text())
                    .collect(Collectors.toList());
        }
        return result;
    }

    static List<String> toResultFromLuceneSearch(DomDocument domDocument) {
        DomElement dataEl = domDocument.root().child("data");
        if (dataEl == null) {
            return new LinkedList<>();
        }
        return dataEl.children("artifact").stream()
                .map(el -> {
                    return el.get("groupId").text() + ":" + el.get("artifactId").text() + ":" + el.get("version").text();
                })
                .collect(Collectors.toList());
    }

    private static XPathExpression orgMavenSearchSpellSuggest() {
        if (orgMavenSearchSpellSuggestionXpath == null) {
            orgMavenSearchSpellSuggestionXpath = DomXPath.compile(
                    "/response/lst[@name='spellcheck']/lst[@name='suggestions']/lst/arr[@name='suggestion']/str");
        }
        return orgMavenSearchSpellSuggestionXpath;
    }

    private static XPathExpression orgMavenSearchCentralIds() {
        if (orgMmavenSearchIdsXpath == null) {
            orgMmavenSearchIdsXpath = DomXPath.compile("/response/result[@name='response']/doc/str[@name='id']");
        }
        return orgMmavenSearchIdsXpath;
    }

    private static class VersionedComparator implements Comparator<String> {

        @Override
        public int compare(String o1, String o2) {
            String v1 = StringUtils.substringAfterLast(o1, ":");
            String v2 = StringUtils.substringAfterLast(o2, ":");
            return JkVersion.of(v1).compareTo(JkVersion.of(v2));
        }
    }




}
