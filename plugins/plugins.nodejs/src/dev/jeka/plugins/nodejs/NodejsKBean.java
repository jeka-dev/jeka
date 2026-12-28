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

package dev.jeka.plugins.nodejs;

import dev.jeka.core.api.system.JkException;
import dev.jeka.core.api.depmanagement.JkDepSuggest;
import dev.jeka.core.api.project.JkProject;
import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.internal.text.TwoColumnsText;
import dev.jeka.core.internal.utils.PathUtils;
import dev.jeka.core.internal.utils.StringUtils;
import dev.jeka.core.tool.*;
import dev.jeka.core.tool.builtins.project.ProjectKBean;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

@JkDoc("Handles building a Node.js project.\n\n" +
        "This KBean expects the project to include a folder with a Node.js application. " +
        "Simply specify the Node.js version and the commands to build or test the application. " +
        "The KBean guides the `project KBean` to build and test it.\n" +
        "Node.js is automatically downloaded and installed on first use, so no manual setup is required.")
@JkDocUrl("https://github.com/jeka-dev/jeka/tree/master/plugins/plugins.nodejs")
@JkFormerNames("nodeJs")
public class NodejsKBean extends KBean {

    /**
     * Name of the clean action, registered in the runbase, that deletes the build directory of the JS application.
     */
    public static final String CLEAN_ACTION = "nodejs-clean";

    /**
     * Default directory of the JS application, relative to the base directory.
     */
    public static final String DEFAULT_APP_JS_DIR= "app-js";

    @JkDoc("The version of NodeJs to use")
    @JkDepSuggest(versionOnly = true, hint = "22.11.0,20.9.0,18.19.0,16.20.2")
    public String nodeVersion = JkNodeJs.DEFAULT_NODE_VERSION;

    @JkDoc("Command-line to run when `exec` is called, e.g., 'npx cowsay'.")
    public String cmdLine;

    @JkDoc("Comma separated, command-lines to execute for building js application or in conjunction with #exec method. " +
            "This can be similar to something like 'npx ..., npm ...'")
    public String buildCmd;

    @JkDoc("Comma separated, command-lines to execute for testing the js application. " +
            "They run before 'buildCmd', so they must install the dependencies themselves, e.g. 'npm install, npm test'")
    public String testCmd;

    @JkDoc("Path of js project root. It is expected to be relative to the base directory.")
    public String appDir = DEFAULT_APP_JS_DIR;

    @JkDoc("Path to the built app (usually contains an index.html file). Relative to the JS app directory.")
    public String buildDir = "build";

    @JkDoc("If set, copies the client build output to this directory, relative to the generated class directory (e.g., 'static').")
    public String targetResourceDir;

    @JkDoc("If true, and if 'buildCmd' or 'testCmd' is set, the JS application is built and tested along with the project.")
    public boolean configureProject = true;

    private static final String NOT_CONFIGURED = "No JS application configured: set '@nodejs.buildCmd' or " +
            "'@nodejs.testCmd', and don't set '@nodejs.configureProject=false'.";

    private JkNodeJsProject nodeJsProject;

    @JkDoc("Registers the deletion of the JS build directory as a clean action.")
    @Override
    protected void init() {
        getRunbase().registerCleanAction(CLEAN_ACTION, this::cleanBuildDir);
    }

    @JkDoc("Builds the JS project by running the specified build commands. " +
            "This usually generates packaged JS resources in the project's build directory.")
    public void build() {
        if (nodeJsProject == null) {
            throw new JkException(NOT_CONFIGURED);
        }
        nodeJsProject.build();
        JkLog.info("Build generated in %s dir.", getBaseDir().relativize(nodeJsProject.getBuildDir()));
    }

    @JkDoc("Runs the test commands configured for the JS project.")
    public void test() {
        if (nodeJsProject == null) {
            throw new JkException(NOT_CONFIGURED);
        }
        nodeJsProject.test();
    }

    @JkDoc("Packs the JS project as specified in project configuration. " +
            "It usually leads to copy the build dir into the static resource dir of the webapp.")
    public void pack() {
        if (nodeJsProject == null) {
            throw new JkException(NOT_CONFIGURED);
        }
        nodeJsProject.pack();
    }

    @JkDoc("Executes the Node.js command line mentioned in `cmdLine` field.")
    public void exec() {
        JkNodeJs.ofVersion(nodeVersion).setShowOutput(true).exec(cmdLine);
    }

    @JkDoc("Displays configuration info.")
    public void info() {
        String version = this.nodeJsProject == null ? this.nodeVersion : nodeJsProject.getNodeJs().getVersion();
        TwoColumnsText text =TwoColumnsText.of(18, 80)
                .add("NodeJs Version", nodeVersion);
        if (nodeJsProject != null) {
            text    .add("Build Commands", String.join(", ", nodeJsProject.getBuildCommands()))
                    .add("Test Commands", String.join(", ", nodeJsProject.getTestCommands()))
                    .add("Build dir", this.getBaseDir().relativize(nodeJsProject.getBuildDir()))
                    .add("Deploy action?", Boolean.toString(nodeJsProject.getPackAction() != null));
        }
        System.out.println(text);
    }

    @JkDoc("Deletes the build directory.")
    public void clean() {
        if (nodeJsProject == null) {
            JkLog.info("Nothing to clean: the project has not been configured to build with NodeJs.");
            return;
        }
        cleanBuildDir();

        JkLog.info("Build dir %s deleted.", getBaseDir().relativize(nodeJsProject.getBuildDir()));
    }

    @JkDoc("Prepends the Node.js build to `pack` actions in order to embed js build in JAR," +
            " appends js tests to `test` actions, and copies the existing js build after each compilation.")
    @JkPostInit(required = true)
    private void postInit(ProjectKBean projectKBean) {
        if (configureProject && (!StringUtils.isBlank(buildCmd) || !StringUtils.isBlank(testCmd))) {
            configureProject(projectKBean.project);
        }
    }

    /**
     * Creates the {@link JkNodeJsProject} from the properties of this KBean, and registers it in the project of
     * {@link ProjectKBean}, so the JS application is built and tested along with the project.
     * If {@link #targetResourceDir} is set, the build output is copied into the project resources.
     *
     * @return the created {@link JkNodeJsProject}.
     */
    public JkNodeJsProject configureProject() {
        JkProject project = load(ProjectKBean.class).project;
        return configureProject(project);
    }

    /**
     * Returns the {@link JkNodeJsProject} created by {@link #configureProject()}, or <code>null</code> if the
     * project has not been configured.
     */
    public JkNodeJsProject getNodeJsProject() {
        return nodeJsProject;
    }

    private JkNodeJsProject configureProject(JkProject project) {
        JkNodeJs nodeJs = JkNodeJs.ofVersion(this.nodeVersion);
        Path baseJsDirPath = resolve(appDir);
        this.nodeJsProject = JkNodeJsProject.of(nodeJs, baseJsDirPath, buildDir)
                .setBuildCommands(commandLines(buildCmd))
                .setTestCommands(commandLines(testCmd));
        if (!StringUtils.isBlank(targetResourceDir)) {
            this.nodeJsProject.setCopyToResourcesPackAction(project, targetResourceDir);
        }
        this.nodeJsProject.registerIn(project);
        return this.nodeJsProject;
    }

    private void cleanBuildDir() {
        if (nodeJsProject != null) {
            PathUtils.deleteQuietly(nodeJsProject.getBuildDir(), false);
        }
    }

   private static String[] commandLines(String cmd) {
        if (cmd == null) {
            return new String[0];
        }
        return Stream.of(cmd.split(","))
                .map(String::trim)
                .toArray(String[]::new);
   }

}
