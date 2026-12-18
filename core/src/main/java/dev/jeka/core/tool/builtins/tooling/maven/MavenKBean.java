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

package dev.jeka.core.tool.builtins.tooling.maven;

import dev.jeka.core.api.crypto.gpg.JkGpgSigner;
import dev.jeka.core.api.depmanagement.*;
import dev.jeka.core.api.depmanagement.artifact.JkArtifactId;
import dev.jeka.core.api.depmanagement.publication.JkMavenPublication;
import dev.jeka.core.api.file.JkPathFile;
import dev.jeka.core.api.file.JkPathTree;
import dev.jeka.core.api.java.JkJavaProcess;
import dev.jeka.core.api.project.JkBuildable;
import dev.jeka.core.api.project.JkProject;
import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.api.tooling.git.JkVersionFromGit;
import dev.jeka.core.internal.tooling.maven.MavenProject;
import dev.jeka.core.internal.tooling.maven.Mvn;
import dev.jeka.core.internal.utils.StringUtils;
import dev.jeka.core.tool.*;
import dev.jeka.core.tool.builtins.project.ProjectKBean;
import dev.jeka.core.tool.builtins.tooling.git.JkGitVersioning;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.function.Predicate;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;

@JkDoc("""
        Publishes artifacts to Maven repositories and runs Maven builds.
        
        Published artifacts are those produced by the 'project' or 'base' KBean.
        This KBean can also delegate the build to Maven, and helps migrating dependencies from a pom.xml file.
        """)
@JkDocUrl("https://jeka-dev.github.io/jeka/reference/kbeans-maven/")
public final class MavenKBean extends KBean {

    private static final Predicate<JkVersion> SNAPSHOT_ONLY = new Predicate<JkVersion>() {

        @Override
        public boolean test(JkVersion jkVersion) {
            return jkVersion.isSnapshot();
        }

        @Override
        public String toString() {
            return "Snapshot Only";
        }
    };

    private static final Predicate<JkVersion> NO_SNAPSHOT = new Predicate<JkVersion>() {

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
     * Predefined repositories that can be used as publication target, in place of those declared in properties.
     */
    public enum PredefinedRepo {

        /**
         * The OSSRH (Sonatype's Open Source Software Repository Hosting) repositories, for deploying to
         * Maven Central. <br/>
         * The following properties are expected, to grant publish rights:
         * <ul>
         *     <li><code>jeka.repos.publish.username</code>: OSSRH user name</li>
         *     <li><code>jeka.repos.publish.password</code>: OSSRH password</li>
         *     <li><code>jeka.gpg.secret-key</code>: ASCII-armored GPG secret key, for signing</li>
         *     <li><code>jeka.gpg.passphrase</code>: passphrase of the GPG secret key</li>
         * </ul>
         */
        OSSRH
    }

    @JkDoc("Indentation size for 'migrateDeps' output.")
    public int codeIndent = 4;

    @JkDoc("Arguments to pass to mvn command while building. Examples 'clean test', '-Pnative -X'")
    public String args = "";

    @JkDoc("In multi-module projects, the module containing the application to build. " +
            "Defaults to root module if not specified.")
    public String appModule;

    @JkDoc
    private final JkPublicationOptions pub = new JkPublicationOptions();

    private JkMavenPublication publication;

    @JkDoc("Displays Maven publication information on the console.")
    public void info() {
        JkLog.info(getPublication().info());
    }

    @JkDoc("Publishes the Maven publication on the repositories specified inside this publication.")
    public void publish() {
        getPublication().publish();
    }

    @JkDoc("Publishes the Maven publication on the local JeKa repository.")
    public void publishLocal() {
        getPublication().publishLocal();
    }

    @JkDoc("Publishes the Maven publication on the local M2 repository. This is the local repository of Maven.")
    public void publishLocalM2() {
        getPublication().publishLocalM2();
    }

    @JkDoc("Runs Maven from Jeka using arguments from 'args' field.")
    public void wrap() {
        doWrap(MavenProject.of(getBaseDir()));
    }

    @JkDoc("Calls Maven 'clean package' (skipping tests) from Jeka, empties jeka-output, then copies the produced " +
            "artifacts there, where 'jeka -p' finds the jar to run.")
    public void wrapPackage() {
        MavenProject mvnRootModule = MavenProject.of(getBaseDir());
        MavenProject mvnAppModule = mvnRootModule;
        if (!StringUtils.isBlank(appModule)) {
            mvnAppModule = MavenProject.of(getBaseDir().resolve(appModule));
        }
        doWrap(mvnRootModule, "clean", "package", "-Dmaven.test.skip=true");
        var outputFilesTree = JkPathTree.of(mvnAppModule.getTargetDir()).andMatching("*");
        if (!outputFilesTree.containFiles()) {
            throw new IllegalStateException("No output files found after Maven package execution. " +
                    "Check Maven configuration.");
        }

        // As 'clean' does for target/: a jar of a previous version must not be run by 'jeka -p'
        cleanOutput();
        outputFilesTree.getFiles().stream()
                .filter(Files::isRegularFile)
                .forEach(file -> {
                    JkLog.verbose("Copying file %s to %s ", file, getOutputDir());
                    JkPathFile.of(file).copyToDir(this.getOutputDir(), StandardCopyOption.REPLACE_EXISTING);
                });
    }

    private void doWrap(MavenProject mavenProject, String... arguments) {
        String newPath =  JkJavaProcess.CURRENT_JAVA_EXEC_DIR + File.pathSeparator + System.getenv("PATH");
        Mvn jkMvn = mavenProject.mvn()
                .addEnv("PATH", newPath)
                .addEnv("JAVA_HOME", JkJavaProcess.CURRENT_JAVA_HOME.toString())
                .addEnv("GRAALVM_HOME", JkJavaProcess.CURRENT_JAVA_HOME.toString()) // might use in the case of native compiler
                .addParams(arguments)
                .addParamsAsCmdLine(args);
        jkMvn.exec();
    }

    @JkDoc("Displays Java code and jeka.project.deps content for declaring dependencies based on pom.xml. The pom.xml file is supposed to be in root directory.")
    public void migrateDeps()  {
        String separator = "_";
        int repeat = 100;
        System.out.println(separator.repeat(repeat));
        System.out.println("Java code snippets:");
        System.out.println(separator.repeat(repeat));
        JkLog.info("%s", MavenProject.of(getBaseDir()).getDependencyAsJeKaCode(codeIndent));
        System.out.println(separator.repeat(repeat));
        System.out.println(JkProject.PROJECT_DEPENDENCIES_FILE);
        System.out.println(separator.repeat(repeat));
        JkLog.info("%s", MavenProject.of(getBaseDir()).getDependenciesAsTxt());
    }

    @JkRequire
    private static Class<? extends KBean> requireBuildable(JkRunbase runbase) {
        return runbase.getBuildableKBeanClass();
    }

    /**
     * Returns the Maven publication of the project or base of this runbase, configured with the options of
     * this KBean. The publication is created on first call.
     */
    public JkMavenPublication getPublication() {
        if (publication == null) {
            JkBuildable buildable = this.getRunbase().getBuildable();
            publication = JkMavenPublication.of(buildable);
            if (!StringUtils.isBlank(pub.moduleId)) {
                publication.setModuleId(pub.moduleId);
            }
            if (!StringUtils.isBlank(pub.version)) {
                publication.setVersion(pub.version);
            }
            if (pub.gitVersioning.enable) {
                publication.setVersionSupplier(
                        JkVersionFromGit.ofShared(this.getBaseDir(), pub.gitVersioning.tagPrefix)::getVersionAsJkVersion);
            }

            this.pub.metadata.applyTo(publication);

            // Add Publish Repos from JKProperties
            publication.setRepos(getPublishReposFromProps());

            // Add artifacts declared in "publication.extraArtifacts"
            pub.extraArtifacts().forEach(publication::putArtifact);

            if (pub.parentBom) {
                configureForBom(publication);
            }
        }
        return publication;
    }

    /**
     * Creates the OSSRH snapshot and release repositories, with the publish credentials and the GPG signer
     * taken from the properties (see {@link PredefinedRepo#OSSRH}).
     */
    public JkRepoSet createStandardOssrhRepos() {
        JkRepoProperties repoProperties = JkRepoProperties.of(this.getRunbase().getProperties());
        JkGpgSigner signer = JkGpgSigner.ofProperties(this.getRunbase().getProperties());
        String username = repoProperties.getPublishUsername();
        String password = repoProperties.getPublishPassword();
        JkRepo snapshotRepo = JkRepo.of(JkRepo.MAVEN_OSSRH_DOWNLOAD_AND_DEPLOY_SNAPSHOT)
                .setCredentials(username, password, "Sonatype Nexus Repository Manager");
        snapshotRepo.publishConfig
                .setUniqueSnapshot(false)
                .setVersionFilter(SNAPSHOT_ONLY);
        JkRepo releaseRepo = JkRepo.of(JkRepo.MAVEN_OSSRH_DEPLOY_RELEASE)
                .setCredentials(username, password, "Sonatype Nexus Repository Manager");
        releaseRepo.publishConfig
                .setSignatureRequired(true)
                .setVersionFilter(NO_SNAPSHOT)
                .setSigner(signer)
                .setChecksumAlgos("md5", "sha1");
        return JkRepoSet.of(snapshotRepo, releaseRepo);
    }

    private void configureForBom(JkMavenPublication bomPublication) {
        bomPublication.customizeDependencies(deps -> JkDependencySet.of()); // No dependencies in BOM
        bomPublication.setPomPublicationOnly();  // No artifacts in BOM
        getRunbase().loadChildren(ProjectKBean.class).forEach(projectKBean -> {

            // The module ID the child is published with: '@maven.pub.moduleId', or else the project one
            JkModuleId childModuleId = projectKBean.getRunbase().load(MavenKBean.class).getPublication().getModuleId();
            if (childModuleId == null) {
                throw new JkException("Child base %s has no module ID, required to list it in the parent BOM. "
                        + "Set '@project.moduleId' or '@maven.pub.moduleId' in its jeka.properties.",
                        projectKBean.getBaseDir());
            }
            bomPublication.addManagedDependenciesInPom(childModuleId.toColonNotation(),
                    bomPublication.getVersion().toString());
        });
    }

    private JkRepoSet getPublishReposFromProps() {
        if (pub.predefinedRepo == PredefinedRepo.OSSRH) {
            return createStandardOssrhRepos();
        }
        JkRepoProperties repoProperties = JkRepoProperties.of(this.getRunbase().getProperties());
        JkRepoSet result = repoProperties.getPublishRepository();
        if (result.getRepos().isEmpty()) {
            result = result.and(JkRepo.ofLocal());
        }
        return result;
    }

    /**
     * Metadata to include in the published POM.
     */
    public static class JkPomMetadata {

        @JkDoc("Human-friendly name for the project to publish")
        public String projectName;

        @JkDoc("Description for the project to publish")
        public String projectDescription;

        @JkDoc("The page to visit to know more about the project")
        public String projectUrl;

        @JkDoc("The url to fetch source code, as the git repo url")
        public String projectScmUrl;

        @JkDoc("Comma separated list of licenses formatted as <license name>=<license url>")
        @JkDepSuggest(versionOnly = true, hint =
                "Apache License V2.0=https://www.apache.org/licenses/LICENSE-2.0.html," +
                "MIT License=https://www.mit.edu/~amini/LICENSE.md")
        public String licenses;

        @JkDoc("Comma separated list of developers formatted as <dev name>:<dev email>")
        public String developers;


        void applyTo(JkMavenPublication publication) {
            if (projectName != null) {
                publication.pomMetadata.setProjectName(projectName);
            }
            if (projectDescription != null) {
                publication.pomMetadata.setProjectDescription(projectDescription);
            }
            if (projectUrl != null) {
                publication.pomMetadata.setProjectUrl(projectUrl);
            }
            if (projectScmUrl != null) {
                publication.pomMetadata.setScmUrl(projectScmUrl);
            }
            if (licenses != null) {
                Arrays.stream(licenses.split(",")).forEach(
                        item -> {
                            String[] licenseItems = item.split("=");
                            String licenseName = licenseItems[0];
                            String licenseUrl = licenseItems.length > 1 ? licenseItems[1] : "";
                            publication.pomMetadata.addLicense(licenseName, licenseUrl);
                        }
                );
            }
            if (developers != null) {
                Arrays.stream(developers.split(",")).forEach(
                        item -> {
                            String[] devItems = item.split(":");
                            String devName = devItems[0];
                            String devEmail = devItems.length > 1 ? devItems[1] : "";

                            publication.pomMetadata.addDeveloper(devName, devEmail, "", "");
                        }
                );
            }
        }
    }

    /**
     * Options for the Maven publication.
     */
    public static class JkPublicationOptions {

        @JkDoc("Module id of the module to publish formatted as groupId:artifactId")
        public String moduleId;

        @JkDoc("The version of the module to publish")
        public String version;

        @JkDoc("If true, the publication will generate a BOM as its only artifact. \n" +
                "The BOM manages the publication module ID of each child base that contains a project KBean, " +
                "with the version of the BOM.\n" +
                "Be careful to declare it with leading '_' as  '_@maven.pub.parentBom' in jeka.properties to not" +
                " propagate it to children.")
        public boolean parentBom;

        /**
         * Options to infer the published version from Git.
         */
        public final JkGitVersioning gitVersioning = JkGitVersioning.of();

        @JkDoc("POM metadata to publish. Mainly useful for publishing to Maven Central")
        public final JkPomMetadata metadata = new JkPomMetadata();

        @JkDoc("If not null, the publication will be published on this repo")
        public PredefinedRepo predefinedRepo;

        @JkDoc("Comma separated string of artifact classifiers to publish, in format [classifier] or [classifier].[extension].\n" +
               "This assumes the artifact file is present in jeka-output dir.\n" +
                "Example: 'uber', 'doc.zip'")
        public String extraArtifacts;

        private JkPublicationOptions() {
        }

        private List<JkArtifactId> extraArtifacts() {
            if (StringUtils.isBlank(extraArtifacts)) {
                return Collections.emptyList();
            }
            return Arrays.stream(extraArtifacts.split(","))
                    .map(String::trim)
                    .map(JkPublicationOptions::parse)
                    .collect(Collectors.toList());
        }

        private static JkArtifactId parse(String artifactId) {
            if (artifactId.contains(".")) {
                return JkArtifactId.of(StringUtils.substringBeforeFirst(artifactId, "."),
                        StringUtils.substringAfterFirst(artifactId, "."));
            }
            return JkArtifactId.of(artifactId, "jar");
        }

    }

}
