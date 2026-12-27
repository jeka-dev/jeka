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

package dev.jeka.plugins.centralportal;

import dev.jeka.core.api.crypto.JkFileSigner;
import dev.jeka.core.api.crypto.gpg.JkGpgSigner;
import dev.jeka.core.api.depmanagement.publication.JkMavenPublication;
import dev.jeka.core.api.file.JkPathTree;
import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.tool.JkDoc;
import dev.jeka.core.tool.JkDocUrl;
import dev.jeka.core.tool.JkPostInit;
import dev.jeka.core.tool.JkPropValue;
import dev.jeka.core.tool.KBean;
import dev.jeka.core.tool.builtins.tooling.maven.MavenKBean;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@JkDoc("Plugin for publishing artifacts to Maven Central.\n" +
        "Run `jeka centralportal: publish` to publish artifacts, " +
        "or `jeka centralportal: publishAll` to publish all the modules of a multi-module build together.")
@JkDocUrl("https://github.com/jeka-dev/jeka/tree/master/plugins/plugins.centralportal")
public class CentralportalKBean extends KBean {

    @JkPropValue("JEKA_CENTRAL_PORTAL_USERNAME")
    @JkDoc("The token user name to connect to Central Portal")
    public String username;

    @JkPropValue("JEKA_CENTRAL_PORTAL_PASSWORD")
    @JkDoc("The token password to connect to Central Portal")
    public String password;

    @JkPropValue("JEKA_CENTRAL_PORTAL_SIGN_KEY")
    @JkDoc("The armored GPG key to sign published artifacts.")
    public String signingKey;

    @JkPropValue("JEKA_CENTRAL_PORTAL_SIGN_KEY_PASSPHRASE")
    @JkDoc("The passphrase of the armored GPG key.")
    public String signingKeyPassphrase;

    @JkDoc("If true, the bundle will be automatically deployed to Maven Central without manual intervention.")
    public boolean automatic = true;

    @JkDoc("Wait time in seconds for successful publication")
    public int timeout = 60 * 15;

    private String deploymentId;

    @JkDoc("Initializes it, as it holds what is published. Changes nothing in the build.")
    @JkPostInit(required = true)
    private void postInit(MavenKBean mavenKBean) {}

    @JkDoc("Publishes artifacts to Maven Central.")
    public void publish() {
        JkMavenPublication publication = this.load(MavenKBean.class).getPublication();
        if (publication.getVersion().isSnapshot()) {
            JkLog.info("Current version %s is SNAPSHOT: won't publish to Central Portal", publication.getVersion());
            return;
        }
        JkLog.startTask("Publishing artifacts to Central Portal");
        upload(bundle(List.of(publication), publication.getModuleId().getName() + "-" + publication.getVersion()));
        JkLog.endTask();
    }

    @JkDoc("In a multi-module build, publishes the artifacts of all the modules to Maven Central in a single deployment: " +
            "all of them are published, or none.")
    public void publishAll() {
        if (!isParentBase()) {
            JkLog.info("Nothing to do in this module: the parent base publishes all the modules together.");
            return;
        }
        List<JkMavenPublication> publications = new ArrayList<>();
        getRunbase().findChildren(CentralportalKBean.class)
                .forEach(child -> child.addPublicationTo(publications));
        this.addPublicationTo(publications);
        if (publications.isEmpty()) {
            JkLog.info("No module to publish to Central Portal.");
            return;
        }
        JkLog.startTask("Publishing %s modules to Central Portal", publications.size());
        upload(bundle(publications, "all"));
        JkLog.endTask();
    }

    private void addPublicationTo(List<JkMavenPublication> publications) {
        JkMavenPublication publication = this.load(MavenKBean.class).getPublication();
        String baseName = getRunbase().getRelativeBaseDirName().isEmpty() ? "parent base"
                : getRunbase().getRelativeBaseDirName();
        if (publication.getModuleId() == null) {
            JkLog.info("%s has no module ID: won't publish it to Central Portal", baseName);
        } else if (publication.getVersion().isSnapshot()) {
            JkLog.info("Version %s of %s is SNAPSHOT: won't publish it to Central Portal", publication.getVersion(),
                    baseName);
        } else {
            publications.add(publication);
        }
    }

    // Child bases are accessible from the parent base only
    private boolean isParentBase() {
        try {
            getRunbase().getChildRunbases();
            return true;
        } catch (IllegalStateException e) {
            return false;
        }
    }

    private Path bundle(List<JkMavenPublication> publications, String bundleName) {
        JkFileSigner signer = JkGpgSigner.ofAsciiKey(signingKey, signingKeyPassphrase);
        Path zipPath = getOutputDir().resolve("centralportal-bundle-" + bundleName + ".zip");

        // A release can't be published twice in a repository: without this, a new try after a failure would need '--clean'
        Path tempRepo = getOutputDir().resolve("portalcentral");
        if (Files.exists(tempRepo)) {
            JkPathTree.of(tempRepo).deleteRoot();
        }
        JkCentralPortalBundler.of(tempRepo, signer).bundle(publications, zipPath);
        return zipPath;
    }

    private void upload(Path zipPath) {
        JkCentralPortalPublisher publisher = JkCentralPortalPublisher.of(username, password);
        deploymentId = publisher.publish(zipPath, automatic);
        JkLog.info("Bundle " + zipPath + " uploaded on Central Portal server.");
        JkLog.info("DeploymentId: " + deploymentId);

        JkLog.info("Waiting for validation. Start waiting at %s.", LocalDateTime.now());
        publisher.waitUntilValidate(deploymentId, timeout);
        JkLog.info("Deployment validated successfully.");

        if (automatic) {
            JkLog.info("Waiting for publication. Start waiting at %s.", LocalDateTime.now());
            publisher.waitUntilPublishing(deploymentId, timeout);
            JkLog.info("Publication successful.");
        }
    }

    /**
     * Returns the deployment id that Central Portal gave to the bundle uploaded by {@link #publish()} or
     * {@link #publishAll()}. Returns <code>null</code> if none of them has run, or if nothing was published
     * (for a snapshot version).
     */
    public String getDeploymentId() {
        return deploymentId;
    }

}
