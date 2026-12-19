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

package dev.jeka.core.api.depmanagement;

import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.api.system.JkProperties;
import dev.jeka.core.internal.utils.StringUtils;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;


/**
 * Creates repositories from the standard JeKa properties.
 * <p>
 * Basic configuration can be achieved by setting below options.
 * <pre>
 * jeka.repos.download= (url)
 * jeka.repos.download.username=    (optional)
 * jeka.repos.download.password=    (optional)
 * jeka.repos.download.realm=    (optional)
 * jeka.repos.download.headers.myHeaderName= (optional : any header name fits)
 * jeka.repos.download.headers.anotherHeaderName= (optional any header name fits)
 *
 * jeka.repos.publish=  (url)
 * jeka.repos.publish.username=     (optional)
 * jeka.repos.publish.password=     (optional)
 * jeka.repos.publish.realm=     (optional)
 * jeka.repos.publish.headers.myHeaderName= (optional : any header name fits)
 * jeka.repos.publish.unique-snapshot= (optional : true to publish snapshots with timestamped file names)
 * jeka.repos.publish.checksums= (optional : comma-separated among md5, sha1, sha256, sha512)
 * </pre>
 *
 * <p>
 * If you deal with many repositories, you can define named repositories and refer to them by name. <br/>
 * <pre>
 * jeka.repos.aRepoName= (url)
 * jeka.repos.aRepoName.username=    (optional)
 * jeka.repos.aRepoName.password=    (optional)
 *
 * jeka.repos.anotherRepoName= (url)
 * jeka.repos.anotherRepoName.username=    (optional)
 * jeka.repos.anotherRepoName.password=    (optional)
 * jeka.repos.anotherRepoName.headers.myHeaderName= (optional : any header name fits)
 *
 * jeka.repos.download=aRepoName, anotherRepoName
 *
 * </pre>
 * The <i>download</i> and <i>publish</i> properties accept a comma-separated list mixing URLs and repository names.
 * The names <i>mavenCentral</i> and <i>jekaGithub</i> are predefined.
 */
public class JkRepoProperties {

    /** Name standing for the Maven Central repository. */
    public static final String MAVEN_CENTRAL_ALIAS = "mavenCentral";

    /** Name standing for the GitHub Package Registry of the JeKa repository. */
    public static final String JEKA_GITHUB_ALIAS = "jekaGithub";

    private static final String UNIQUE_SNAPSHOT = "unique-snapshot";

    private static final String CHECKSUMS = "checksums";

    private static final List<String> CHECKSUM_ALGOS = List.of("md5", "sha1", "sha256", "sha512");

    private final JkProperties properties;

    private JkRepoProperties(JkProperties properties) {
        this.properties = properties;
    }

    /**
     * Creates a {@link JkRepoProperties} reading the specified properties.
     */
    public static JkRepoProperties of(JkProperties properties) {
        return new JkRepoProperties(properties);
    }

    /**
     * Creates a {@link JkRepoProperties} reading the standard properties (system properties, environment variables
     * and the JeKa global properties file).
     */
    public static JkRepoProperties ofGlobalProperties() {
        return of(JkProperties.ofStandardProperties());
    }

    /**
     * Returns the repositories where artifacts are published. Returns an empty set if no publish repository is
     * defined.
     */
    public JkRepoSet getPublishRepository() {
        return getRepos("jeka.repos.publish");
    }

    /**
     * Returns the read-only repositories from which dependencies are downloaded. Returns Maven Central if no
     * download repository is defined.
     */
    public JkRepoSet getDownloadRepos() {
        JkRepoSet repoSet = getRepos("jeka.repos.download").toReadonly();
        if (repoSet.getRepos().isEmpty()) {
            repoSet = repoSet.and(JkRepo.ofMavenCentral());
        }
        return repoSet;
    }

    /**
     * Returns the repository having the specified name, as defined by the <code>jeka.repos.[name]</code>,
     * <code>jeka.repos.[name].username</code>, <code>jeka.repos.[name].password</code> and
     * <code>jeka.repos.[name].realm</code> properties. Returns an empty optional if no such repository is defined.
     */
    public Optional<JkRepo> findRepoByName(String name) {
        return Optional.ofNullable(findRepoByNameOrNull(name));
    }

    private JkRepo findRepoByNameOrNull(String name) {
        if (MAVEN_CENTRAL_ALIAS.equals(name)) {
            return JkRepo.ofMavenCentral();
        }
        String property = "jeka.repos." + name;
        String url = properties.get(property);
        JkRepo result;
        if (JEKA_GITHUB_ALIAS.equals(name)) {
            result = JkRepo.ofGitHub("jeka-dev", "jeka");
        } else if (StringUtils.isBlank(url)) {
            return null;
        } else {
            result = JkRepo.of(url);
        }
        JkRepo.JkRepoCredentials credentials = getCredentials(property);
        result.mergeCredential(credentials);
        Map<String, String> headers = getHttpHeaders(property);
        if (!headers.isEmpty()) {
            Map<String, String> mergedHeaders = new HashMap<>(result.getHttpHeaders());
            mergedHeaders.putAll(headers);
            result.setHttpHeaders(mergedHeaders);
        }
        applyPublishConfig(property, result);
        return result;
    }

    /**
     * Returns the value of the <code>jeka.repos.publish.username</code> property.
     */
    public String getPublishUsername() {
        return properties.get("jeka.repos.publish.username");
    }

    /**
     * Returns the value of the <code>jeka.repos.publish.password</code> property.
     */
    public String getPublishPassword() {
        return properties.get("jeka.repos.publish.password");
    }

    private JkRepoSet getRepos(String propertyName) {
        String nameOrUrls = properties.get(propertyName);
        if (StringUtils.isBlank(nameOrUrls)) {
            return JkRepoSet.of();
        }
        List<JkRepo> repos = Arrays.stream(nameOrUrls.split(","))
                .map(String::trim)
                .map(nameOrUrl -> getRepo(propertyName, nameOrUrl))
                .collect(Collectors.toList());
        return JkRepoSet.of(repos);
    }

    private JkRepo getRepo(String repoNameProperty, String nameOrUrl) {
        if (isUrl(nameOrUrl)) {
            Map<String, String> headers = new HashMap<>(getHttpHeaders(repoNameProperty));
            JkRepo repo = JkRepo.of(nameOrUrl);
            JkRepo.JkRepoCredentials credentials = getCredentials(repoNameProperty);
            if (!repo.hasAuthorizationHeader() && !credentials.isEmpty()) {
                String encoded64 = credentials.encodedBase64();
                headers.put("Authorization", "Basic " + encoded64);
            }
            repo.setCredentials(credentials);
            repo.setHttpHeaders(headers);
            applyPublishConfig(repoNameProperty, repo);
            return repo;
        }
        if (nameOrUrl.toLowerCase(Locale.ROOT).startsWith("ivy:")) {
            throw new IllegalArgumentException("Property " + repoNameProperty + " refers to the Ivy repository '"
                    + nameOrUrl + "'. Ivy repositories are no longer supported: only Maven ones can be used.");
        }
        JkRepo repo = findRepoByNameOrNull(nameOrUrl);
        if (repo == null) {
            throw new IllegalArgumentException("Property " + repoNameProperty + " refers to repository '"
                    + nameOrUrl + "', which is not defined. Define it with jeka.repos." + nameOrUrl
                    + "=<url>, or use a URL.");
        }
        return repo;
    }


    // Overrides the repo's publish config only for the properties that are set, so presets keep their defaults
    private void applyPublishConfig(String prefix, JkRepo repo) {
        String uniqueSnapshot = properties.getTrimmedNonBlank(prefix + "." + UNIQUE_SNAPSHOT);
        if (uniqueSnapshot != null) {
            if (!uniqueSnapshot.equalsIgnoreCase("true") && !uniqueSnapshot.equalsIgnoreCase("false")) {
                throw new IllegalArgumentException("Property " + prefix + "." + UNIQUE_SNAPSHOT
                        + " must be 'true' or 'false', was '" + uniqueSnapshot + "'.");
            }
            repo.publishConfig.setUniqueSnapshot(Boolean.parseBoolean(uniqueSnapshot));
        }
        String checksums = properties.get(prefix + "." + CHECKSUMS);
        if (checksums != null) {
            String[] algos = Arrays.stream(checksums.split(","))
                    .map(String::trim)
                    .map(algo -> algo.toLowerCase(Locale.ROOT))
                    .filter(algo -> !algo.isEmpty())
                    .toArray(String[]::new);
            for (String algo : algos) {
                if (!CHECKSUM_ALGOS.contains(algo)) {
                    throw new IllegalArgumentException("Property " + prefix + "." + CHECKSUMS
                            + " has an unsupported checksum algorithm '" + algo + "'. Expected some of "
                            + CHECKSUM_ALGOS + ".");
                }
            }
            repo.publishConfig.setChecksumAlgos(algos);
        }
    }

    // The username and password go together: when one is undefined, the other is not sent alone
    private JkRepo.JkRepoCredentials getCredentials(String prefix) {
        String userName;
        String password;
        try {
            userName = properties.get(prefix + ".username");
            password = properties.get(prefix + ".password");
        } catch (IllegalArgumentException e) {
            warnOnce(e.getMessage() + " The username and password of this repository are ignored until it is "
                    + "defined.");
            return JkRepo.JkRepoCredentials.of(null, null);
        }
        String realm = properties.get(prefix + ".realm");
        return JkRepo.JkRepoCredentials.of(userName, password, realm);
    }

    private Map<String, String> getHttpHeaders(String prefix) {
        String headersPropName = prefix + ".headers.";
        Map<String, String> result = new HashMap<>();
        for (String key : properties.find(headersPropName)) {
            String value = getSecret(key);
            if (value != null) {
                result.put(StringUtils.substringAfterFirst(key, headersPropName), value);
            }
        }
        return result;
    }

    /*
     * Credentials often reference environment variables, as those written by 'setup: importMavenSettings'. One that
     * is not defined must not prevent JeKa from running, as most commands download nothing from this repository:
     * the credential is ignored, with a warning.
     */
    private String getSecret(String propName) {
        try {
            return properties.get(propName);
        } catch (IllegalArgumentException e) {
            warnOnce(e.getMessage() + " This credential is ignored until it is defined.");
            return null;
        }
    }

    private static void warnOnce(String message) {
        if (WARNED_UNRESOLVED_SECRETS.add(message)) {
            JkLog.warn(message);
        }
    }

    // Warns once per JVM for each credential, as repositories are created several times per run
    private static final Set<String> WARNED_UNRESOLVED_SECRETS = ConcurrentHashMap.newKeySet();

    private static boolean isUrl(String nameOrUrl) {
        return StringUtils.startsWithAny(nameOrUrl, "http:", "https:", "file:");
    }

}