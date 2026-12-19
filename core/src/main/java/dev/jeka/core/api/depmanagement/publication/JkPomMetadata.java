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

package dev.jeka.core.api.depmanagement.publication;

import java.io.Serializable;
import java.util.Collections;
import java.util.LinkedList;
import java.util.List;

/**
 * Project information written in a published POM: name, description, URL, SCM, developers and licenses.
 * Maven Central requires them.
 *
 * @author Jerome Angibaud
 * <p>
 * Mutable: a build-structure object, configured in place with its <code>set…</code> and <code>add…</code> methods,
 * which return this object (see {@linkplain dev.jeka.core.api the rule of the API}).
 */
public final class JkPomMetadata  implements Serializable {

    private static final long serialVersionUID = 1L;

    private String projectName;

    private String projectDescription;

    private String projectUrl;  // Landing page url

    private String scmConnection;  // Read only scm uri

    private String scmDeveloperConnection;  // Read-Write scm uri

    private String scmUrl;

    private final List<JkDeveloperInfo> developers;

    /** License list for the project, generally there is a single license */
    private final List<JkLicenseInfo> licenses;

    /**
     * Returns the project name.
     */
    public String getProjectName() {
        return projectName;
    }

    /**
     * Returns the project description.
     */
    public String getProjectDescription() {
        return projectDescription;
    }

    /**
     * Returns the URL of the project landing page.
     */
    public String getProjectUrl() {
        return projectUrl;
    }

    /**
     * Sets the project name.
     */
    public JkPomMetadata  setProjectName(String name) {
        this.projectName = name;
        return this;
    }

    /**
     * Sets the project description.
     */
    public JkPomMetadata setProjectDescription(String description) {
        this.projectDescription = description;
        return this;
    }

    /**
     * Sets the URL of the project landing page.
     */
    public JkPomMetadata setProjectUrl(String projectUrl) {
        this.projectUrl = projectUrl;
        return this;
    }

    /**
     * Sets the read-only SCM connection URI (e.g. <i>scm:git:https://github.com/org/project.git</i>).
     */
    public JkPomMetadata setScmConnection(String scmConnection) {
        this.scmConnection = scmConnection;
        return this;
    }

    /**
     * Sets the read-write SCM connection URI, for developers.
     */
    public JkPomMetadata setScmDeveloperConnection(String scmDeveloperConnection) {
        this.scmDeveloperConnection = scmDeveloperConnection;
        return this;
    }

    /**
     * Sets the URL to browse the SCM repository.
     */
    public JkPomMetadata setScmUrl(String scmUrl) {
        this.scmUrl = scmUrl;
        return this;
    }

    /**
     * Copies the information of the specified {@link JkPomMetadata} into this one: project details and SCM
     * information are replaced, while developers and licenses are added to the existing ones.
     *
     * @param other the {@link JkPomMetadata} instance from which to copy information.
     */
    public void fillWith(JkPomMetadata other) {
        this.projectName = other.projectName;
        this.projectDescription = other.projectDescription;
        this.projectUrl = other.projectUrl;
        this.scmConnection = other.scmConnection;
        this.scmDeveloperConnection = other.scmDeveloperConnection;
        this.scmUrl = other.scmUrl;
        this.developers.addAll(other.developers);
        this.licenses.addAll(other.licenses);
    }

    /**
     * Returns the read-only SCM connection URI.
     */
    public String getScmConnection() {
        return scmConnection;
    }

    /**
     * Returns the read-write SCM connection URI.
     */
    public String getScmDeveloperConnection() {
        return scmDeveloperConnection;
    }

    /**
     * Returns the URL to browse the SCM repository.
     */
    public String getScmUrl() {
        return scmUrl;
    }

    private JkPomMetadata() {
        this.developers = new LinkedList<>();
        this.licenses = new LinkedList<>();
    }

    /**
     * Creates an empty {@link JkPomMetadata}.
     */
    public static JkPomMetadata of() {
        return new JkPomMetadata();
    }

    /**
     * Adds a developer.
     */
    public JkPomMetadata addDeveloper(JkDeveloperInfo developerInfo) {
        this.developers.add(developerInfo);
        return this;
    }

    /**
     * Adds a developer.
     *
     * @see #addDeveloper(JkDeveloperInfo)
     */
    public JkPomMetadata addDeveloper(String name, String email, String organisation,
                                         String organisationUrl) {
        return addDeveloper(new JkDeveloperInfo(name, email, organisation, organisationUrl));
    }

    /**
     * Adds a developer whose organisation is GitHub.
     *
     * @see #addDeveloper(JkDeveloperInfo)
     */
    public JkPomMetadata addGithubDeveloper(String name, String email) {
        return addDeveloper(new JkDeveloperInfo(name, email, "Github", "https://github.com"));
    }

    /**
     * Adds a license.
     */
    public JkPomMetadata addLicense(JkLicenseInfo licenseInfo) {
        this.licenses.add(licenseInfo);
        return this;
    }

    /**
     * Adds a license.
     *
     * @see #addLicense(JkLicenseInfo)
     */
    public JkPomMetadata addLicense(String name, String url) {
        this.licenses.add(JkLicenseInfo.of(name, url));
        return this;
    }

    /**
     * Adds the Apache License 2.0.
     *
     * @see #addLicense(JkLicenseInfo)
     */
    public JkPomMetadata addApache2License() {
        return addLicense("Apache License V2.0", "https://www.apache.org/licenses/LICENSE-2.0.html");
    }

    /**
     * Adds the GNU General Public License v3.
     *
     * @see #addLicense(JkLicenseInfo)
     */
    public JkPomMetadata addGpl3License() {
        return addLicense("GNU General public license V3", "https://www.gnu.org/copyleft/gpl.html");
    }

    /**
     * Adds the MIT License.
     *
     * @see #addLicense(JkLicenseInfo)
     */
    public JkPomMetadata addMitLicense() {
        return addLicense("MIT License", "https://opensource.org/licenses/MIT");
    }

    /**
     * Returns the developers.
     */
    public List<JkDeveloperInfo> getDevelopers() {
        return Collections.unmodifiableList(developers);
    }

    /**
     * Returns the licenses.
     */
    public List<JkLicenseInfo> getLicenses() {
        return Collections.unmodifiableList(licenses);
    }

    @Override
    public String toString() {
        return String.format("projectName=%s, projectUrl=%s", projectName, projectUrl);
    }

    /**
     * Information about a developer.
     */
    public static final class JkDeveloperInfo implements Serializable {

        private static final long serialVersionUID = 1L;

        /** Name of developer */
        private final String name;

        /** Email we can contact the developer */
        private final String email;

        /** Organization name the developer belong to */
        private final String organisation;

        /** Organization url the developer belong to */
        private final String organisationUrl;

        /**
         * Constructs a {@link JkDeveloperInfo} specifying its name, email, organization value
         * and organization url.
         */
         JkDeveloperInfo(String name, String email, String organisation,
                String organisationUrl) {
            super();
            this.name = name;
            this.email = email;
            this.organisation = organisation;
            this.organisationUrl = organisationUrl;
        }

        /**
         * Returns the developer name.
         */
        public String getName() {
            return name;
        }

        /**
         * Returns the developer email.
         */
        public String getEmail() {
            return email;
        }

        /**
         * Returns the name of the organisation the developer belongs to.
         */
        public String getOrganisation() {
            return organisation;
        }

        /**
         * Returns the URL of the organisation the developer belongs to.
         */
        public String getOrganisationUrl() {
            return organisationUrl;
        }
    }

    /**
     * Information about a license.
     */
    public static final class JkLicenseInfo implements Serializable {

        private static final long serialVersionUID = 1L;

        /** Name of the license (as Apache 2) */
        private final String name;

        /** An url pointing on the license terms */
        private final String url;

        /**
         * Constructs a {@link JkLicenseInfo} specifying its name and URL.
         */
        private JkLicenseInfo(String name, String url) {
            super();
            this.name = name;
            this.url = url;
        }

        /**
         * Creates license information from its name and the URL of its terms.
         */
        public static JkLicenseInfo of(String name, String url) {
            return new JkLicenseInfo(name, url);
        }

        /**
         * Returns the license name.
         */
        public String getName() {
            return name;
        }

        /**
         * Returns the URL of the license terms.
         */
        public String getUrl() {
            return url;
        }
    }

}
