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

import dev.jeka.core.api.crypto.JkFileSigner;
import dev.jeka.core.api.http.JkHttpRequest;
import dev.jeka.core.api.http.JkHttpResponse;
import dev.jeka.core.api.marshalling.xml.JkDomDocument;
import dev.jeka.core.api.marshalling.xml.JkDomElement;
import dev.jeka.core.api.system.JkLocator;
import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.api.utils.JkUtilsAssert;
import dev.jeka.core.api.utils.JkUtilsIterable;
import dev.jeka.core.api.utils.JkUtilsPath;
import dev.jeka.core.api.utils.JkUtilsString;
import org.apache.ivy.core.module.id.ModuleId;

import java.io.File;
import java.net.HttpURLConnection;
import java.net.MalformedURLException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.*;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/**
 * A binary repository (Maven or Ivy) to download dependencies from or to publish artifacts to. It holds the URL,
 * the credentials, the HTTP headers and the configurations specific to Ivy and to publication.
 */
public final class JkRepo {

    private static final String AUTHORIZATION = "Authorization";

    private static final String LOCAL_NAME = "local";

    private final static Predicate<JkVersion> SNAPSHOT_ONLY = new Predicate<JkVersion>() {

        @Override
        public boolean test(JkVersion jkVersion) {
            return jkVersion.isSnapshot();
        }

        @Override
        public String toString() {
            return "Snapshot Only";
        }
    };

    private final static Predicate<JkVersion> NO_SNAPSHOT = new Predicate<JkVersion>() {

        @Override
        public boolean test(JkVersion jkVersion) {
            return !jkVersion.isSnapshot();
        }

        @Override
        public String toString() {
            return "No Snapshot";
        }
    };

    /**
     * URL of the Maven central repository.
     */
    public static final String MAVEN_CENTRAL_URL = "https://repo.maven.apache.org/maven2";

    /**
     * URL of the OSSRH repository for both deploying snapshot and download artifacts.
     */
    public static final String MAVEN_OSSRH_DOWNLOAD_AND_DEPLOY_SNAPSHOT = "https://oss.sonatype.org/content/repositories/snapshots/";

    /**
     * URL for the OSSRH repository for downloading released artifacts.
     */
    public static final String MAVEN_OSSRH_DOWNLOAD_RELEASE = "https://oss.sonatype.org/content/repositories/releases/";

    /**
     * URL of the OSSRH repository for deploying released artifacts.
     */
    public static final String MAVEN_OSSRH_DEPLOY_RELEASE = "https://oss.sonatype.org/service/local/staging/deploy/maven2/";

    /**
     * URL of the OSSRH repository for downloading both snapshot and released artifacts.
     */
    public static final String MAVEN_OSSRH_PUBLIC_DOWNLOAD_RELEASE_AND_SNAPSHOT = "https://oss.sonatype.org/content/groups/public/";

    private static final String IVY_PREFIX = "ivy:";

    private static final Set<String> INSECURE_URLS_WARNED = java.util.concurrent.ConcurrentHashMap.newKeySet();

    private final URL url;

    private JkRepoCredentials credentials;

    /**
     * Configuration specific to Ivy repositories. It is ignored for Maven repositories.
     */
    public final JkRepoIvyConfig ivyConfig;

    /**
     * Configuration used when publishing to this repository. It is <code>null</code> if the repository is
     * read-only (see {@link #toReadonly()}).
     */
    public final JkPublishConfig publishConfig;

    private Map<String, String> httpHeaders = new HashMap<>();

    /**
     * <code>true</code> if this repository is an Ivy one, <code>false</code> if it is a Maven one.
     */
    public final boolean ivyRepo;

    private JkRepo(URL url, boolean ivyRepo, JkRepoIvyConfig ivyConfig, JkPublishConfig publishConfig) {
        this.url = url;
        this.ivyRepo = ivyRepo;
        this.ivyConfig = ivyConfig;
        this.publishConfig = publishConfig;
    }

    private JkRepo(URL url, boolean ivyRepo) {
        this(url, ivyRepo, new JkRepoIvyConfig(), new JkPublishConfig());
    }

    /**
     * Creates a repository having the specified url. For an Ivy repository,
     * the url must start with <code>ivy:</code>, as <code>ivy:http://myrepolocation</code>.
     * If the specified url is "local", it returns the local repository (see {@link #ofLocal()}).
     * The url can also be an absolute file path. A warning is logged if the url uses plain HTTP to reach a remote host.
     */
    public static JkRepo of(String url) {
        if (url.equals(LOCAL_NAME)) {
            return ofLocal();
        }
        boolean ivy = url.toLowerCase().startsWith(IVY_PREFIX);
        URL repoUrl = toUrl(ivy ? url.substring(4) : url);
        warnIfInsecure(repoUrl);
        return new JkRepo(repoUrl, ivy);
    }

    // Warns once per url, as the same repository is generally declared many times in a build.
    private static void warnIfInsecure(URL url) {
        if (isInsecure(url) && INSECURE_URLS_WARNED.add(url.toString())) {
            JkLog.warn("Repository %s uses plain HTTP: artifacts and credentials are neither encrypted nor "
                    + "protected against tampering. Use HTTPS if the repository supports it.", url);
        }
    }

    /*
     * Returns true if the url uses plain HTTP to reach another machine. The host name is not resolved.
     */
    // non-private for testing
    static boolean isInsecure(URL url) {
        if (!"http".equalsIgnoreCase(url.getProtocol())) {
            return false;
        }
        String host = JkUtilsString.nullToEmpty(url.getHost()).toLowerCase(Locale.ROOT);
        boolean loopback = host.equals("localhost") || host.endsWith(".localhost")
                || host.matches("127(\\.\\d{1,3}){3}") || host.equals("[::1]") || host.equals("::1");
        return !loopback;
    }

    /**
     * Creates a Maven repository located in the specified directory. A relative path is resolved against the
     * working directory.
     */
    public static JkRepo of(Path dir) {
        dir = dir.isAbsolute() ? dir : dir.toAbsolutePath().normalize();
        return JkRepo.of(dir.toString());
    }

    /**
     * Creates a read-only repository for Maven Central.
     */
    public static JkRepo ofMavenCentral() {
        return of(MAVEN_CENTRAL_URL).toReadonly();
    }

    /**
     * Creates a repository for the GitHub Package Registry of the specified GitHub repository. If the
     * <code>GITHUB_TOKEN</code> environment variable is set, it is used as credential.
     */
    public static JkRepo ofGitHub(String owner, String repoName) {
        String baseUrl = "https://maven.pkg.github.com/" + owner + "/" + repoName;
        String username = null;
        String pwd = null;
        String githubToken = System.getenv("GITHUB_TOKEN");
        if (!JkUtilsString.isBlank(githubToken)) {
            JkLog.verbose("Github token found, configure repo %s with associate credential", baseUrl);
            username = "GITHUB_TOKEN";
            pwd = githubToken;
        } else {
            JkLog.verbose("No Github token found to make credential on repo %s.", baseUrl);
        }
        JkRepo repo = of(baseUrl)
                .setCredentials(JkRepoCredentials.of(username, pwd, "GitHub Package Registry"));
        repo.publishConfig.setUniqueSnapshot(false);
        return repo;
    }

    /**
     * Creates an OSSRH repository for downloading artifacts and for deploying snapshots. Only snapshot versions
     * are published on it.
     */
    public static JkRepo ofMavenOssrhDownloadAndDeploySnapshot(String jiraId, String jiraPassword) {
        JkRepo repo = of(MAVEN_OSSRH_DOWNLOAD_AND_DEPLOY_SNAPSHOT)
                .setCredentials(JkRepoCredentials.of(jiraId, jiraPassword, "Sonatype Nexus Repository Manager"));
        repo.publishConfig
                    .setUniqueSnapshot(false)
                    .setVersionFilter(SNAPSHOT_ONLY);
        return repo;
    }

    /**
     * Creates an OSSRH repository for deploying released artifacts. Only non-snapshot versions are published on it,
     * and they must be signed with the specified signer.
     */
    public static JkRepo ofMavenOssrhDeployRelease(String jiraId, String jiraPassword,
                                                   JkFileSigner signer) {
        JkRepo repo =  of(MAVEN_OSSRH_DEPLOY_RELEASE)
                .setCredentials(jiraId, jiraPassword, "Sonatype Nexus Repository Manager");
        repo.publishConfig
                .setSignatureRequired(true)
                .setVersionFilter(NO_SNAPSHOT)
                .setSigner(signer)
                .setChecksumAlgos("md5", "sha1");
        return repo;
    }

    /**
     * Creates an OSSRH repository for downloading both snapshot and released artifacts.
     */
    public static JkRepo ofMavenOssrhPublicDownload() {
        return of(MAVEN_OSSRH_PUBLIC_DOWNLOAD_RELEASE_AND_SNAPSHOT);
    }

    /**
     * Creates a Maven repository for publishing locally, in the <code>maven-publish-dir</code> folder of the JeKa
     * user home (<code>[USER HOME]/.jeka</code> by default).
     */
    public static JkRepo ofLocal() {
        final Path file = JkLocator.getJekaUserHomeDir().resolve("maven-publish-dir");
        return JkRepo.of(file);
    }

    /**
     * Creates an Ivy repository for publishing locally, in the <code>ivy-publish-dir</code> folder of the JeKa
     * user home (<code>[USER HOME]/.jeka</code> by default).
     */
    public static JkRepo ofLocalIvy() {
        final Path file = JkLocator.getJekaUserHomeDir().resolve("ivy-publish-dir");
        return JkRepo.of(IVY_PREFIX + file);
    }

    /**
     * Returns a new JkRepo instance with the same configuration as the current one,
     * but without any publication configuration, effectively making it read-only.
     *
     * @return a new JkRepo instance configured as read-only
     */
    public JkRepo toReadonly() {
        return new JkRepo(this.url, this.ivyRepo, this.ivyConfig, null)
                .setCredentials(this.credentials)
                .setHttpHeaders(this.httpHeaders);
    }

    /**
     * Returns <code>true</code> if this repository is read-only.
     * A repository is considered read-only if it does not have a publishing configuration.
     */
    public boolean isReadonly() {
        return this.publishConfig == null;
    }

    /**
     * Returns the url of this repository.
     */
    public URL getUrl() {
        return url;
    }


    /**
     * Returns the configuration specific to Ivy repositories.
     */
    public JkRepoIvyConfig getIvyConfig() {
        return this.ivyConfig;
    }

    /**
     * Returns <code>true</code> if this repository is an Ivy one, <code>false</code> if it is a Maven one.
     */
    public boolean isIvyRepo() {
        return this.ivyRepo;
    }

    /**
     * Returns <code>true</code> if this repository is located on the file system.
     */
    public boolean isLocal() {
        return url.getProtocol().equals("file");
    }

    /**
     * Retrieves the credentials associated with this repository.
     *
     * @return the credentials configured for this repository, or null if no credentials are set
     */
    public JkRepoCredentials getCredentials() {
        return credentials;
    }

    /**
     * Sets the credentials to access this repository.
     */
    public JkRepo setCredentials(JkRepoCredentials credentials) {
        this.credentials = credentials;
        return this;
    }

    JkRepo mergeCredential(JkRepoCredentials credentials) {
        if (this.credentials == null) {
            this.credentials = credentials;
            return this;
        }
        this.credentials = this.credentials.merge(credentials);
        return this;
    }

    /**
     * Sets the credentials to access this repository.
     *
     * @see #setCredentials(JkRepoCredentials)
     */
    public JkRepo setCredentials(String username, String password, String realm) {
        return this.setCredentials(JkRepoCredentials.of(username, password, realm));
    }

    /**
     * Sets the credentials to access this repository, keeping the realm of the current credentials, if any.
     *
     * @see #setCredentials(JkRepoCredentials)
     */
    public JkRepo setCredentials(String username, String password) {
        String realm = this.getCredentials() == null ? null : this.getCredentials().realm;
        return this.setCredentials(username, password, realm);
    }

    /**
     * Returns the HTTP headers sent with each request to this repository.
     */
    public Map<String, String> getHttpHeaders() {
        return Collections.unmodifiableMap(this.httpHeaders);
    }

    /**
     * Sets the HTTP headers sent with each request to this repository, replacing the current ones.
     *
     * @param keysAndValues Header names and values, alternately (name1, value1, name2, value2, ...).
     */
    public JkRepo setHttpHeaders(String ...keysAndValues) {
        return setHttpHeaders(JkUtilsIterable.mapOfAny((Object[]) keysAndValues));
    }

    /**
     * Sets the HTTP headers sent with each request to this repository, replacing the current ones.
     */
    public JkRepo setHttpHeaders(Map<String, String> headers) {
        this.httpHeaders = new HashMap<>(headers);
        return this;
    }

    /**
     * Same as {@link #getHttpHeaders()}.
     */
    public Map<String, String> getHeaders() {
        return Collections.unmodifiableMap(this.httpHeaders);
    }

    /**
     * Returns a {@link JkRepoSet} containing only this repository.
     */
    public JkRepoSet toSet() {
        return JkRepoSet.of(this);
    }

    /**
     * Returns <code>true</code> if an <i>Authorization</i> HTTP header is set on this repository.
     */
    public boolean hasAuthorizationHeader() {
        return this.httpHeaders.containsKey(AUTHORIZATION);
    }

    /**
     * Retrieves the list of available versions for a given module identifier.
     * This method fetches and parses the associated Maven metadata to extract the versions.
     * The request carries the credentials and HTTP headers of this repository.
     * If the repository responds with client or server errors, an empty list is returned: a warning is logged,
     * unless the module is not found (HTTP 404 or 410).
     *
     * @param moduleId a string representing the module identifier in the format group:name
     * @return the available versions of the specified module, latest first
     */
    public List<String> findVersionsOf(String moduleId) {
        JkModuleId jkModuleId = JkModuleId.of(moduleId);
        String path = jkModuleId.getGroup().replace('.', '/') + "/" + jkModuleId.getName() + "/maven-metadata.xml";
        String fullPath = url.toString() + "/" + path;
        JkHttpResponse response = JkHttpRequest.of(fullPath)
                .customize(this::customizeUrlConnection)
                .execute();
        int status = response.getStatusCode();
        if (status == 404 || status == 410) {
            return Collections.emptyList();
        } else if (response.isError()) {
            // A throttled (429), refused (401, 403) or failing (5xx) request does not mean the module is missing
            JkLog.warn("Cannot list the versions of %s: HTTP %s from %s.", moduleId, status, fullPath);
            return Collections.emptyList();
        }
        JkDomDocument domDocument = JkDomDocument.parse(response.getBody());
        List<String> result = domDocument.root().get("versioning").children("version").stream()
                .map(JkDomElement::text)
                .collect(Collectors.toCollection(LinkedList::new));
        Collections.reverse(result);
        return result;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (o == null || getClass() != o.getClass()) {
            return false;
        }
        final JkRepo jkRepo = (JkRepo) o;
        return url.toExternalForm().equals(jkRepo.url.toExternalForm());
    }

    /**
     * Returns a copy of this repository, with copies of its Ivy and publish configurations, and of its HTTP headers.
     */
    public JkRepo copy() {
        JkPublishConfig publishCopy = publishConfig == null ? null : publishConfig.copy();
        JkRepo result = new JkRepo(url, ivyRepo, ivyConfig.copy(), publishCopy );
        result.credentials = credentials;
        result.httpHeaders = new HashMap<>(httpHeaders);
        return result;

    }

    @Override
    public int hashCode() {
        return url.toExternalForm().hashCode();
    }

    @Override
    public String toString() {
        StringBuilder sb = new StringBuilder();
        sb.append("url:").append(url);
        if (httpHeaders.containsKey(AUTHORIZATION)) {
            sb.append(" - header Authorization: ***");
        }
        //sb.append("credentials: ").append(credentials).append(", ");
        if (this.publishConfig != null) {
            sb.append(" - publish config: ").append(this.publishConfig);
        }
        return sb.toString();
    }

    /**
     * Returns a multi-line description of this repository, with each line prefixed by the specified margin.
     * Passwords are masked.
     */
    public String toStringMultiline(String margin) {
        StringBuilder sb = new StringBuilder();
        sb.append(margin).append("url: ").append(url).append("\n");
        String subMargin = "  " + margin;
        if (credentials != null) {
            sb.append(margin).append("credentials: ").append("\n");
            sb.append(subMargin).append("realm: ").append(credentials.getRealm()).append("\n");
            sb.append(subMargin).append("username: ").append(credentials.getUserName()).append("\n");
            String displayedPassword = credentials.password == null ? "-no password set-" : "***";
            sb.append(subMargin).append("password: ").append(displayedPassword).append("\n");
        } else {
            sb.append(margin).append("credentials: none").append("\n");
        }
        if (publishConfig != null) {
            sb.append(margin).append("publish-configuration: ").append("\n");
            sb.append(subMargin).append("checksums: ").append(publishConfig.checksumAlgos).append("\n");
            sb.append(subMargin).append("version-filter: ").append(publishConfig.versionFilter).append("\n");
            sb.append(subMargin).append("sign-artifacts: ").append(publishConfig.signatureRequired).append("\n");
            if (publishConfig.signatureRequired) {
                sb.append(subMargin).append("file-signer: ").append(publishConfig.signer).append("\n");
            }
            sb.append(subMargin).append("unique-snapshot: ").append(publishConfig.uniqueSnapshot);
        } else {
            sb.append(margin).append("publish config: none");
        }
        return sb.toString();
    }

    /**
     * Adds the authorization header (from credentials) and the HTTP headers of this repository to the specified
     * connection.
     */
    public void customizeUrlConnection(HttpURLConnection connection) {
        if (credentials != null) {
            String basicAuth = credentials.toAuthorizationHeader();
            if (basicAuth != null) {
                connection.setRequestProperty(AUTHORIZATION, basicAuth);
            }
        }
        this.httpHeaders.forEach(connection::setRequestProperty);
    }

    private static URL toUrl(String urlOrDir) {
        try {
            return new URL(urlOrDir);
        } catch (final MalformedURLException e) {
            final File file = new File(urlOrDir);
            if (file.isAbsolute()) {
                return JkUtilsPath.toUrl(file);
            } else {
                throw new IllegalArgumentException("<Malformed url " + urlOrDir, e);
            }
        }
    }

    /**
     * Credentials (user name, password and optional realm) to access a repository.
     */
    public static final class JkRepoCredentials {

        private final String realm;

        private final String userName;

        private final String password;

        private JkRepoCredentials(String realm, String userName, String password) {
            this.realm = realm;
            this.userName = userName;
            this.password = password;
        }

        /**
         * Creates credentials with no realm.
         */
        public static JkRepoCredentials of(String username, String password) {
            return new JkRepoCredentials(null, username, password);
        }

        /**
         * Creates credentials for the specified realm.
         */
        public static JkRepoCredentials of(String username, String password, String realm) {
            return new JkRepoCredentials(realm, username, password);
        }

        String encodedBase64() {
            return Base64.getEncoder().encodeToString((JkUtilsString.nullToEmpty(userName) + ":" +
                    JkUtilsString.nullToEmpty(password)).getBytes(StandardCharsets.UTF_8));
        }

        private JkRepoCredentials merge(JkRepoCredentials other) {
            String username = Optional.ofNullable(this.userName).orElse(other.userName);
            String mergedPassword = Optional.ofNullable(this.password).orElse(other.password);
            String mergedRealm = Optional.ofNullable(this.realm).orElse(other.realm);
            return of(username ,mergedPassword, mergedRealm);
        }

        /**
         * Returns the realm, or <code>null</code> if none is specified.
         */
        public String getRealm() {
            return realm;
        }

        /**
         * Returns the user name.
         */
        public String getUserName() {
            return userName;
        }

        /**
         * Returns the password.
         */
        public String getPassword() {
            return password;
        }

        /**
         * Returns <code>true</code> if both the user name and the password are blank.
         */
        public boolean isEmpty() {
            return JkUtilsString.isBlank(userName) && JkUtilsString.isBlank(password);
        }

        /**
         * Returns the value of a <i>Basic</i> HTTP authorization header for these credentials, or <code>null</code> if
         * they are empty.
         */
        public String toAuthorizationHeader() {
            if (isEmpty()) {
                return null;
            }
            String auth = JkUtilsString.nullToEmpty(userName) + ":" + JkUtilsString.nullToEmpty(password);
            String encodedAuth = Base64.getEncoder().encodeToString(auth.getBytes(StandardCharsets.UTF_8));
            return "Basic " + encodedAuth;
        }

        @Override
        public String toString() {
            return "realm:" + realm + ", userName:" + userName;
        }
    }

    /**
     * Configuration specific to Ivy repositories: the patterns locating artifacts and Ivy files. It has no effect
     * on Maven repositories.
     */
    public static final class JkRepoIvyConfig {

        /**
         * Default pattern locating artifacts in an Ivy repository.
         */
        public static final String DEFAULT_IVY_ARTIFACT_PATTERN = "[organisation]/[module]/[type]s/[artifact]-[revision](-[type]).[ext]";

        /**
         * Default pattern locating Ivy files in an Ivy repository.
         */
        public static final String DEFAULT_IVY_IVY_PATTERN = "[organisation]/[module]/ivy-[revision].xml";

        private final List<String> artifactPatterns;

        private final List<String> ivyPatterns;

        private JkRepoIvyConfig() {
            this.artifactPatterns = new LinkedList<>(List.of(DEFAULT_IVY_ARTIFACT_PATTERN));
            this.ivyPatterns = new LinkedList<>(List.of(DEFAULT_IVY_IVY_PATTERN));
        }

        /**
         * Returns the patterns locating artifacts.
         */
        public List<String> artifactPatterns() {
            return Collections.unmodifiableList(artifactPatterns);
        }

        /**
         * Returns the patterns locating Ivy files.
         */
        public List<String> ivyPatterns() {
            return Collections.unmodifiableList(ivyPatterns);
        }

        /**
         * Removes all the artifact patterns, including the default one.
         */
        public JkRepoIvyConfig emptyArtifactPatterns() {
            this.artifactPatterns.clear();
            return this;
        }

        /**
         * Adds the specified artifact patterns.
         */
        public JkRepoIvyConfig addArtifactPatterns(String ... patterns) {
            this.artifactPatterns.addAll(Arrays.asList(patterns));
            return this;
        }

        /**
         * Removes all the Ivy file patterns, including the default one.
         */
        public JkRepoIvyConfig emptyIvyPatterns() {
            this.ivyPatterns.clear();
            return this;
        }

        /**
         * Adds the specified Ivy file patterns.
         */
        public JkRepoIvyConfig addIvyPatterns(String ... patterns) {
            this.ivyPatterns.addAll(Arrays.asList(patterns));
            return this;
        }

        private JkRepoIvyConfig copy() {
            JkRepoIvyConfig result = new JkRepoIvyConfig();
            result.artifactPatterns.clear();
            result.artifactPatterns.addAll(artifactPatterns);
            result.ivyPatterns.clear();
            result.ivyPatterns.addAll(ivyPatterns);
            return result;
        }
    }

    /**
     * Configuration specific to publishing.
     */
    public static class JkPublishConfig {

        private final static Predicate<JkVersion> NO_FILTER = new Predicate<JkVersion>() {

            @Override
            public boolean test(JkVersion jkVersion) {
                return true;
            }

            @Override
            public String toString() {
                return "none";
            }
        };

        private Predicate<JkVersion> versionFilter = NO_FILTER;

        private boolean signatureRequired;

        private boolean uniqueSnapshot;

        private Set<String> checksumAlgos = new HashSet<>();

        private JkFileSigner signer;

        /**
         * Returns the version filter of this configuration.
         * Only modules whose version is accepted by this filter are published on this repository.
         */
        public Predicate<JkVersion> getVersionFilter() {
            return versionFilter;
        }

        /**
         * Returns <code>true</code> if the published artifacts must be signed.
         */
        public boolean isSignatureRequired() {
            return signatureRequired;
        }

        /**
         * Returns <code>true</code> if snapshots are published with a unique timestamped version (Maven
         * <i>uniqueVersion</i>), rather than overwriting the same <i>-SNAPSHOT</i> files.
         */
        public boolean isUniqueSnapshot() {
            return uniqueSnapshot;
        }

        /**
         * Returns the algorithms (e.g. "md5", "sha1") of the checksum files published along the artifacts.
         */
        public Set<String> getChecksumAlgos() {
            return checksumAlgos;
        }

        /**
         * Returns the signer used to sign the published artifacts, or <code>null</code> if none is set.
         */
        public JkFileSigner getSigner() {
            return signer;
        }

        /**
         * Sets whether snapshots are published with a unique timestamped version.
         */
        public JkPublishConfig setUniqueSnapshot(boolean uniqueSnapshot) {
            this.uniqueSnapshot = uniqueSnapshot;
            return this;
        }

        /**
         * Sets whether the published artifacts must be signed.
         */
        public JkPublishConfig setSignatureRequired(boolean signatureRequired) {
            this.signatureRequired = signatureRequired;
            return this;
        }

        /**
         * Sets the filter on versions: only modules whose version it accepts are published on this repository.
         */
        public JkPublishConfig setVersionFilter(Predicate<JkVersion> versionFilter) {
            JkUtilsAssert.argument(versionFilter != null, "Filter cannot be null.");
            this.versionFilter = versionFilter;
            return this;
        }

        /**
         * Sets the algorithms (e.g. "md5", "sha1") of the checksum files published along the artifacts.
         */
        public JkPublishConfig setChecksumAlgos(String... algos) {
            this.checksumAlgos = JkUtilsIterable.setOf(algos);
            return this;
        }

        /**
         * Sets the signer used to sign the published artifacts.
         */
        public JkPublishConfig setSigner(JkFileSigner signer) {
            this.signer = signer;
            return this;
        }

        private JkPublishConfig copy() {
            JkPublishConfig result = new JkPublishConfig();
            result.signer = signer;
            result.checksumAlgos = new HashSet<>(checksumAlgos);
            result.signatureRequired = signatureRequired;
            result.uniqueSnapshot = uniqueSnapshot;
            result.versionFilter = versionFilter;
            return result;
        }

        @Override
        public String toString() {
            boolean hasVersionFilter = versionFilter != NO_FILTER;
            boolean hasSigner = signer != null;
            return "publishConfig:{" +
                    "versionFilter:" + hasVersionFilter +
                    ", signatureRequired:" + signatureRequired +
                    ", uniqueSnapshot:" + uniqueSnapshot +
                    ", checksumAlgos:" + checksumAlgos +
                    ", signer:" + hasSigner +
                    '}';
        }
    }



}
