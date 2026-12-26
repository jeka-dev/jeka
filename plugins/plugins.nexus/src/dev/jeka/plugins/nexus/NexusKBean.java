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

package dev.jeka.plugins.nexus;

import dev.jeka.core.api.depmanagement.publication.JkMavenPublication;
import dev.jeka.core.api.function.JkConsumers;
import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.internal.utils.StringUtils;
import dev.jeka.core.tool.JkDoc;
import dev.jeka.core.tool.JkDocUrl;
import dev.jeka.core.tool.JkPostInit;
import dev.jeka.core.tool.KBean;
import dev.jeka.core.tool.builtins.tooling.maven.MavenKBean;

import java.util.function.Consumer;

@JkDoc("Releases Nexus repositories (as OSSRH) after publication.")
@JkDocUrl("https://github.com/jeka-dev/jeka/tree/master/plugins/plugins.nexus")
public class NexusKBean extends KBean {

    @JkDoc("Comma separated filters for taking in account only repositories with specified profile names.")
    public String profileNamesFilter = "";

    @JkDoc("Timeout in seconds, before the 'close' operation times out.")
    public int closeTimeout = JkNexusRepos.DEFAULT_CLOSE_TIMEOUT_SECONDS;

    @JkDoc("Read timeout in millis, when querying the Nexus repo via http. 0 means no timeout.")
    public int readTimeout;

    private final JkConsumers<JkNexusRepos> nexusReposConfigurators = JkConsumers.of();

    @JkDoc("Closes and releases the Nexus staging repositories once the artifacts are published.")
    @JkPostInit
    private void postInit(MavenKBean mavenKBean) {
        JkMavenPublication mavenPublication = mavenKBean.getPublication();
        mavenPublication.postActions.replaceOrAppend(JkNexusRepos.TASK_NAME, () -> {
            JkNexusRepos nexusRepos = getJkNexusRepos(mavenPublication);
            nexusRepos.closeAndReleaseOpenRepositories();
        });
    }

    @JkDoc("Closes and releases the nexus repositories used by project KBean to publish artifacts.")
    public void closeAndRelease() {
        MavenKBean mavenKBean = getRunbase().find(MavenKBean.class).orElse(null);
        if (mavenKBean == null) {
            JkLog.error("No MavenKBean found in runbase %s.", getBaseDir());
            return;
        }
        JkNexusRepos nexusRepos  = getJkNexusRepos(mavenKBean.getPublication());
        if (nexusRepos == null) {
            return;
        }
        nexusRepos.closeAndRelease();
    }

    /**
     * Adds a configurator of the {@link JkNexusRepos} used to close and release repositories. Configurators run
     * when the {@link JkNexusRepos} is created, just before closing and releasing.
     */
    public NexusKBean configureNexusRepo(Consumer<JkNexusRepos> nexusReposConfigurator) {
        this.nexusReposConfigurators.append(nexusReposConfigurator);
        return this;
    }

    /**
     * Sets the read timeout, in milliseconds, of the HTTP request listing the staging repositories.
     * Zero means no timeout. See {@link JkNexusRepos#setReadTimeout(int)}.
     */
    public NexusKBean setRepoReadTimeout(int millis) {
        return configureNexusRepo(nexusRepo -> nexusRepo.setReadTimeout(millis));
    }

    private String[] profiles() {
        return StringUtils.isBlank(profileNamesFilter) ? new String[0] : profileNamesFilter.split(",");
    }

    private JkNexusRepos getJkNexusRepos(JkMavenPublication mavenPublication) {
        JkNexusRepos result = JkNexusRepos.ofPublishRepo(mavenPublication)
                .setProfileNameFilters(profiles())
                .setCloseTimeout(closeTimeout)
                .setReadTimeout(readTimeout);
        this.nexusReposConfigurators.accept(result);  // after the fields, so configurators can override them

        return result;
    }

}
