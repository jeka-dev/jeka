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

package dev.jeka.core.api.tooling.docker;

import dev.jeka.core.api.file.JkPathFile;
import dev.jeka.core.api.file.JkPathTree;
import dev.jeka.core.api.function.JkConsumers;
import dev.jeka.core.api.system.JkAnsi;
import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.internal.utils.ObjectUtils;
import dev.jeka.core.internal.utils.PathUtils;
import dev.jeka.core.internal.utils.StringUtils;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.*;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;

/**
 * Defines and builds Docker images.
 * <p>
 * This class builds a Docker build context directory programmatically, then runs the
 * <code>docker build</code> command on it.
 *
 * <h2>Key Features</h2>
 * <ul>
 *   <li>Configuring the base image</li>
 *   <li>Adding a non-root user to the image</li>
 *   <li>Customizing the build process with additional steps in the generated Dockerfile</li>
 * </ul>
 *
 * <h2>Docker Image Build Process</h2>
 * <ol>
 *   <li>
 *     A Dockerfile template is defined. It may include tokens such as
 *     <i>${baseImage}</i>, so that the base image or the user creation steps
 *     can be determined when the Dockerfile is rendered.
 *   </li>
 *   <li>
 *     Tokens in the static template are resolved dynamically to produce the final Dockerfile.
 *   </li>
 *   <li>
 *     The build context directory is created. The generated Dockerfile and any specified files
 *     are copied into this directory.
 *   </li>
 *   <li>
 *     The <code>docker build</code> command is executed using the generated build context directory.
 *     This operation requires Docker CLI (e.g., Docker Desktop) installed on the host machine.
 *   </li>
 * </ol>
 *
 * <h2>Default Dockerfile Template</h2>
 * <p>The default Dockerfile template is as follows:</p>
 * <pre><code>
 * FROM ${baseImage}
 * ${createNonRootUser}
 * ${switchNonRootUser}
 * </code></pre>
 *
 * <p>
 * Users can customize this template by adding steps to the {@link #dockerfileTemplate} field.
 * Custom tokens (e.g., <i>${myToken}</i>) can also be defined, and their resolution logic specified
 * using the {@link #addTokenResolver(String, Supplier)} method.
 * </p>
 *
 * <h2>Importing Files</h2>
 * <p>
 * Files can be imported into the build context using:
 * </p>
 * <ul>
 *   <li>{@link #addFsOperation(Consumer)}</li>
 *   <li>{@link DockerfileTemplate#addCopy(Path, String)}</li>
 * </ul>
 *
 * <h2>Building and Pushing Images</h2>
 * <p>
 * Once the Docker build is configured, the image can be built using the
 * {@link #buildImage(Path, String)} or {@link #buildImageInTemp(String)} methods. The image is built in the
 * local Docker daemon: it is not pushed to any registry.
 * </p>
 *
 * <h2>Intermediate Steps</h2>
 * <p>
 * Intermediate steps such as {@link DockerfileTemplate#render()},
 * {@link #renderDockerfile()}, or {@link #generateContextDir(Path)} can be used
 * to check the configuration of the Docker build.
 * </p>
 *
 * <h2>Extensibility</h2>
 * <p>
 * This class can be extended to provide a specific default template and additional
 * convenience methods.
 * </p>
 * <p>
 * Mutable: a build-structure object, configured in place with its <code>set…</code> and <code>add…</code> methods,
 * which return this object (see {@linkplain dev.jeka.core.api the rule of the API}).
 */
public class JkDockerBuild {

    private static final String CREATE_NON_ROOT_TOKEN = "createNonRootUser";

    private static final String SWITCH_NON_ROOT_TOKEN = "switchNonRootUser";

    private static final String CHOWN_DIR_TOKEN = "chownDir";

    private static final String GROUP_ID_TOKEN = "GID";

    private static final String USER_ID_TOKEN = "UID";

    private static final String BASE_IMAGE_TOKEN = "baseImage";

    /**
     * The template of the Dockerfile, which steps can be added to.
     */
    public final DockerfileTemplate dockerfileTemplate = new DockerfileTemplate();

    private String baseImage = "ubuntu";

    private NonRootMode nonRootUserCreationMode = NonRootMode.AUTO;

    private int userId = 1001;

    private int groupId = 1002;

    private String addUserStatement;

    private final List<Integer> exposedPorts = new LinkedList<>();

    // Contains the copy or similar operation to be done, next the build context dir is created.
    // The "path" to consume stands for the build context dir.
    private final JkConsumers<Path> fsOperations = JkConsumers.of();

    // keeps the imported files into a set avoid duplicate names
    private final Set<String> importedFiles = new HashSet<>();

    // The supplied object will be turned in string via #toString()
    private final Map<String, Supplier<Object>> tokenResolvers = new HashMap<>();

    /**
     * Defines the modes for creating a nonroot user in a Docker image.<br/>
     */
    public enum NonRootMode {

        /** Always create a nonroot user */
        ALWAYS,

        /** Never create a nonroot user */
        NEVER,

        /**
         * Creates a nonroot user if it cannot be determined whether the base image already includes one.
         * The determination is based on the image name.
         */
        AUTO
    }

    /**
     * Predefined Dockerfile statements creating the 'nonroot' user and its 'nonrootgroup' group.
     */
    public enum AddUserStatement {

        /**
         * Uses <code>addgroup</code> and <code>adduser</code>, present in Alpine and small distributions.
         */
        ADD_USER("RUN addgroup --gid ${GID} nonrootgroup && \\\n" +
                "    adduser --uid ${UID} -g ${GID} --disabled-password nonroot"),

        /**
         * Uses <code>groupadd</code> and <code>useradd</code>, present in most Linux distributions, except Alpine
         * and small ones.
         */
        USER_ADD("RUN groupadd --gid ${GID} nonrootgroup && \\\n" +
                "    useradd --uid ${UID} --gid ${GID} --create-home nonroot");

        /**
         * The Dockerfile statement, with <code>${UID}</code> and <code>${GID}</code> placeholders.
         */
        public final String statement;

        AddUserStatement(String statement) {
            this.statement = statement;
        }

    }

    /**
     * Creates a {@link JkDockerBuild} with the default template.
     */
    public static JkDockerBuild of() {
        return new JkDockerBuild();
    }

    /**
     * Creates a build with the default template. For subclasses.
     */
    protected JkDockerBuild() {
        dockerfileTemplate
                .add("FROM " + decorateToken(BASE_IMAGE_TOKEN))
                .add(decorateToken(CREATE_NON_ROOT_TOKEN))
                .add(decorateToken(SWITCH_NON_ROOT_TOKEN));

        tokenResolvers.put(BASE_IMAGE_TOKEN, this::getBaseImage);
        tokenResolvers.put(USER_ID_TOKEN, () -> this.userId);
        tokenResolvers.put(GROUP_ID_TOKEN, () -> this.groupId);
        tokenResolvers.put(CREATE_NON_ROOT_TOKEN, this::userCreationStatement);
        tokenResolvers.put(SWITCH_NON_ROOT_TOKEN, () -> hasNonRootUserCreation() ? "USER nonroot" : "");
        tokenResolvers.put(CHOWN_DIR_TOKEN, this::resolveChownDir);
    }

    // ---------------- Getters / setters -----------------------------

    /**
     * Sets the name of the base image of the Dockerfile.
     */
    public final JkDockerBuild setBaseImage(String baseImage) {
        this.baseImage = baseImage;
        return this;
    }

    /**
     * Returns the name of the base image of the Dockerfile.
     */
    public String getBaseImage() {
        return baseImage;
    }

    /**
     * Sets whether a 'nonroot' user is created and used to run the container. Default is {@link NonRootMode#AUTO}.
     */
    public final JkDockerBuild setNonRootUserCreationMode(NonRootMode nonRootUserCreationMode) {
        this.nonRootUserCreationMode = nonRootUserCreationMode;
        return this;
    }

    /**
     * Returns <code>true</code> if the image includes a step creating a 'nonroot' user. In {@link NonRootMode#AUTO}
     * mode, this is the case unless the base image name contains "nonroot" or "paketobuildpacks".
     */
    public final boolean hasNonRootUserCreation() {
        if (nonRootUserCreationMode == NonRootMode.NEVER) {
            return false;
        } else if (nonRootUserCreationMode == NonRootMode.ALWAYS) {
            return true;
        }
        return !(this.baseImage.contains("nonroot")
                || this.baseImage.contains("paketobuildpacks"));
    }

    /**
     * Sets the Dockerfile statement creating the 'nonroot' user, in the 'nonrootgroup' group.<br/>
     * The placeholders "${UID}" and "${GID}" are replaced with the user ID and group ID
     * configured for this instance, respectively. If not set, the statement is chosen from the base image name.
     */
    public final JkDockerBuild setAddUserStatement(String addUserTemplate) {
        this.addUserStatement = addUserTemplate;
        return this;
    }

    /**
     * Same as {@link #setAddUserStatement(String)}, with a predefined statement.
     */
    public final JkDockerBuild setAddUserStatement(AddUserStatement addUserTemplate) {
        return setAddUserStatement(addUserTemplate.statement);
    }

    /**
     * Sets the user ID of the 'nonroot' user. Default is 1001.
     */
    public final JkDockerBuild setUserId(int userId) {
        this.userId = userId;
        return this;
    }

    /**
     * Sets the group ID of the 'nonrootgroup' group. Default is 1002.
     */
    public final JkDockerBuild setGroupId(int groupId) {
        this.groupId = groupId;
        return this;
    }

    /**
     * Sets the ports exposed by the container, replacing the previous ones.
     */
    public final JkDockerBuild setExposedPorts(int... ports) {
        this.exposedPorts.clear();
        Arrays.stream(ports).forEach(this.exposedPorts::add);
        return this;
    }

    /**
     * Returns an unmodifiable list of exposed ports in the Docker image.
     */
    public final List<Integer> getExposedPorts() {
        return Collections.unmodifiableList(exposedPorts);
    }

    /**
     * Returns the <code>docker run</code> arguments mapping each exposed port to the same host port, as
     * "-p 8080:8080 ", or an empty string if no port is exposed.
     */
    protected final String getPortMappingArgs() {
        return cmdLinePortMapping(this.exposedPorts);
    }

    // ------------------- Customize Dockerfile ------------------------------------



    /**
     * Specifies how to resolve the given token, written <code>${token}</code> in the template. The value supplier
     * can return any type of object, which is converted to a string with {@link Object#toString()}.
     */
    public JkDockerBuild addTokenResolver(String token, Supplier<Object> valueSupplier) {
        this.tokenResolvers.put(token, valueSupplier);
        return this;
    }

    // ------------------------ customize build context dir --------------------

    /**
     * Adds an operation to be executed immediately after the build context directory is created.<p>
     * This is typically used to import files or directories into the context directory.
     *
     * @param fsOperation An operation that accepts the path of the build context directory.
     */
    public JkDockerBuild addFsOperation(Consumer<Path> fsOperation) {
        fsOperations.append(fsOperation);
        return this;
    }

    // ------------------------------ Build methods  --------------------------------------------

    /**
     * Renders the final Dockerfile: the template with its tokens resolved, followed by an <code>EXPOSE</code>
     * statement if ports are exposed.
     */
    public String renderDockerfile() {
        String dockerfileContent = dockerfileTemplate.render();
        dockerfileContent = interpolate(dockerfileContent, true);

        // Adds exposed ports to the end of the Dockerfile.
        String exposedPortStatements = dockecBuildExposedPorts(this.exposedPorts);
        if (!exposedPortStatements.isEmpty()) {
            dockerfileContent =  dockerfileContent + "\n" + exposedPortStatements;
        }
        return dockerfileContent;
    }

    /**
     * Generates the build context dir, then builds the Docker image with the specified name.
     *
     * @param buildContextDir The directory where the Dockerfile is generated and from which COPY paths are resolved.
     * @param imageName The name of the image to build. It may include a tag.
     */
    public void buildImage(Path buildContextDir, String imageName) {
        JkLog.startTask("generate-build-context-dir");
        this.generateContextDir(buildContextDir);
        JkLog.endTask();
        JkLog.startTask("execute-docker-build");
        if (!JkLog.isVerbose()) {
            JkLog.info("Some Docker images, especially native ones, can take a long time to build. Please be patient.");
            JkLog.info("Use the `%s` option to show progress during the build. Build started at %s.",
                    JkAnsi.colorize(JkAnsi.Color.YELLOW, "--verbose"),
                    LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm:ss")));
        }
        JkDocker.of()
                .assertPresent()
                .setLogCommand(JkLog.isDebug())
                .setLogWithJekaDecorator(JkLog.isVerbose())
                .setInheritIO(false)
                .addParams("build", "-t", imageName, buildContextDir.toString())
                .exec();
        JkLog.endTask();

        String portMapping = getPortMappingArgs();
        JkLog.info("Build context dir generated in: file://" + buildContextDir.toAbsolutePath());
        String command = String.format("docker run --rm %s%s", portMapping, imageName);
        JkLog.info("Run docker image with: " + JkAnsi.colorize(JkAnsi.Color.YELLOW, command));
    }

    /**
     * Same as {@link #buildImage(Path, String)}, but the build context dir is a new temporary directory.
     *
     * @return The path of the created context directory.
     */
    public Path buildImageInTemp(String imageName) {
        Path contextDir = PathUtils.createTempDirectory("jeka-docker-build-context");
        JkLog.verbose("Using context dir %s for building Docker image %s" , contextDir, imageName);
        buildImage(contextDir, imageName);
        return contextDir;
    }

    /**
     * Generates the build context directory without building the Docker image: writes the Dockerfile, then runs
     * the file system operations. This can be useful for debugging purposes.<p>
     * This method is called by {@link #buildImage(Path, String)}.
     */
    public void generateContextDir(Path buildContextDir) {
        String dockerfileContent = renderDockerfile();
        JkPathFile.of(buildContextDir.resolve("Dockerfile")).write(dockerfileContent);
        this.fsOperations.accept(buildContextDir);
    }

    // ------------ utility method -------------

    /**
     * Renders a human-readable string representation of the information used
     * to build the image.
     */
    public String renderInfo() {
        String rule = "-------------------------------------------------";
        StringBuilder sb = new StringBuilder();

        sb.append(rule).append("\n");
        sb.append("Dockerfile Template:\n");
        sb.append(rule).append("\n");
        sb.append(dockerfileTemplate.render()).append("\n");

        sb.append(rule).append("\n");
        sb.append("Dockerfile :\n");
        sb.append(rule).append("\n");
        sb.append(renderDockerfile()).append("\n");
        sb.append(rule).append("\n");
        return sb.toString();
    }

    static String decorateToken(String token) {
        return "${" + token + "}";
    }

    /**
     * Returns a path, relative to the build context dir, where to import the specified file, unique among the
     * files already imported.
     */
    protected String computeImportedFileRelativePath(Path fileToCopy, String targetDirRelPath) {
        String candidateFileName = targetDirRelPath + "/" + fileToCopy.getFileName().toString();
        while (importedFiles.contains(candidateFileName)) {
            candidateFileName = "_" + candidateFileName;
        }
        importedFiles.add(candidateFileName);
        return candidateFileName;
    }

    /**
     * Transforms a list as [a,b,c] into a string as <i>"a", "b", "c"</i>.
     */
    protected static String toDoubleQuotedArgs(String ...args) {
        StringBuilder sb = new StringBuilder();
        Arrays.stream(args).forEach(arg -> sb.append("\"").append(arg).append("\", "));
        if (args.length > 0) {
            sb.setLength(sb.length() - 2);
        }
        return sb.toString();
    }

    /**
     * Same as {@link #toDoubleQuotedArgs(String...)}.
     */
    protected static String toDoubleQuotedArgs(List<String> args) {
        return toDoubleQuotedArgs(args.toArray(new String[0]));
    }

    //----------------------  private methods --------------------------------------------------

    private String interpolate(String dockerFileCandidate, boolean goRecursive) {
        String result = dockerFileCandidate;
        for (Map.Entry<String, Supplier<Object>> entry : tokenResolvers.entrySet()) {
            String token = decorateToken(entry.getKey());
            String value = ObjectUtils.toString(entry.getValue().get());
            result = result.replace(token, value);
        }
        int tokenCount = StringUtils.countOccurrence(result, '{');
        if (tokenCount == 0 || !goRecursive) {
            return result;
        }
        String redoResult = interpolate(result, false);
        if (redoResult.equals(result)) {
            return result;
        }
        return interpolate(result, true);
    }

    private String userCreationStatement() {
        if (!this.hasNonRootUserCreation()) {
            return "";
        }
        String template = inferAddUserTemplate();
        template = template
                .replace(decorateToken(USER_ID_TOKEN), Integer.toString(userId))
                .replace(decorateToken(GROUP_ID_TOKEN), Integer.toString(groupId));
        return template;
    }

    private String inferAddUserTemplate() {
        if (!StringUtils.isBlank(addUserStatement)) {
            return addUserStatement;
        }
        return containUserAdd(baseImage) ? AddUserStatement.USER_ADD.statement : AddUserStatement.ADD_USER.statement;
    }

    private static boolean containUserAdd(String imageName) {
        if (imageName.contains("alpine")) {
            return false;
        }
        return !imageName.contains("docker.io/paketobuildpacks/run-jammy-tiny");
    }

    private String mkdirStatement(String dirPath) {
        return String.format("mkdir -p %s ${%s}%s", dirPath, CHOWN_DIR_TOKEN, dirPath);
    }

    private String resolveChownDir() {
        return hasNonRootUserCreation() ? "&& chown -R nonroot:nonrootgroup " : "";
    }



    private void importFile(Path buildContextDir, String relativeInsidePath, Path ousideContextPath, boolean optional) {
        if (!optional && !Files.exists(ousideContextPath)) {
            String msg = "File " + ousideContextPath + " not found while creating a Dockerfile entry in "
                    + buildContextDir +  ".";
            throw new IllegalArgumentException(msg);
        }
        if (!Files.exists(ousideContextPath)) {
            return;  // optional file missing: its COPY step is not rendered
        }
        Path insideContextPath = buildContextDir.resolve(relativeInsidePath);
        PathUtils.createDirectories(insideContextPath.getParent());
        if (Files.isDirectory(ousideContextPath)) {
            JkPathTree.of(ousideContextPath).copyTo(insideContextPath, StandardCopyOption.REPLACE_EXISTING);
        } else {
            PathUtils.copy(ousideContextPath, insideContextPath, StandardCopyOption.REPLACE_EXISTING);
        }
    }


    static String dockecBuildExposedPorts(List<Integer> exposedPorts) {
        return exposedPorts.isEmpty() ? "" :
                "EXPOSE " + exposedPorts.stream().map(i -> Integer.toString(i))
                        .collect(Collectors.joining(" "));
    }

    static String cmdLinePortMapping(List<Integer> exposedPorts) {
        String portMapping = "";
        if (!exposedPorts.isEmpty()) {
            portMapping = exposedPorts.stream()
                    .map(Object::toString)
                    .reduce("-p ", (init, port) -> init  + port + ":" + port + " ");
        }
        return portMapping;
    }

    /**
     * The template of a Dockerfile: a list of steps, possibly holding <code>${token}</code> placeholders, with a
     * cursor telling where the next steps are inserted.
     */
    public class DockerfileTemplate {

        private int index = 0;

        private final List<String> buildSteps = new LinkedList<>();

        // COPY steps of optional files, with the file to copy: left out when the file does not exist
        private final Map<String, Path> optionalCopies = new HashMap<>();

        private DockerfileTemplate() {
        }

        /**
         * Inserts the specified step at the cursor position, then moves the cursor after it.
         */
        public final DockerfileTemplate add(String step) {
            buildSteps.add(index, step);
            index++;
            return this;
        }

        /**
         * Removes the build step currently at cursor position.
         */
        public final DockerfileTemplate remove() {
            buildSteps.remove(index);
            return this;
        }

        /**
         * Adds a COPY step for a file or directory located outside the Docker build context.<p>
         * The specified file or directory is copied into the build context when it is generated, and a COPY step
         * is added to the Dockerfile.
         *
         * @param chownNonroot If true, includes the '--chown=nonroot:nonrootgroup' option in the COPY statement.
         * @param optional If true, a missing file or directory is accepted: the COPY step is then left out of the
         *                 Dockerfile. Otherwise, an error is thrown when generating the context.
         */
        public final DockerfileTemplate addCopy(Path fileOrDirToCopy, String containerPath, boolean chownNonroot, boolean optional) {
            String insidePath = computeImportedFileRelativePath(fileOrDirToCopy, "imported-files");
            fsOperations.append(buildContextDir -> {
                importFile(buildContextDir, insidePath, fileOrDirToCopy, optional);
            });
            String ownArg = chownNonroot ? "--chown=nonroot:nonrootgroup " : "";
            String step = "COPY " + ownArg + insidePath + " " + containerPath;
            if (optional) {
                optionalCopies.put(step, fileOrDirToCopy);
            }
            return add(step);
        }

        /**
         * Same as {@link #addCopy(Path, String, boolean, boolean)}, for a mandatory file.
         */
        public DockerfileTemplate addCopy(Path fileOrDirToCopy, String containerPath, boolean chownNonroot) {
            return addCopy(fileOrDirToCopy, containerPath, chownNonroot, false);
        }

        /**
         * Same as {@link #addCopy(Path, String, boolean, boolean)}, for a mandatory file, without changing its owner.
         */
        public DockerfileTemplate addCopy(Path fileOrDirToCopy, String containerPath) {
            return addCopy(fileOrDirToCopy, containerPath, false, false);
        }

        /**
         * Adds a Dockerfile step creating the specified directories, owned by the 'nonroot' user if such a
         * user is created.
         */
        public DockerfileTemplate addNonRootMkDirs(String dirPath, String ...extraDirs) {
            StringBuilder sb = new StringBuilder("RUN ");
            sb.append(mkdirStatement(dirPath));
            for (String extraDir : extraDirs) {
                sb.append(" \\\n    && ");
                sb.append(mkdirStatement(extraDir));
            }
            return add(sb.toString());
        }

        /**
         * Adds an ENTRYPOINT step, in exec form, with the specified arguments.
         */
        public DockerfileTemplate addEntrypoint(String ...args) {
            StringBuilder sb = new StringBuilder();
            sb.append("[");
            sb.append(toDoubleQuotedArgs(args));
            sb.append("]");
            return add("ENTRYPOINT " + sb);
        }

        // ------------------------------ Move Cursor ---------------------------------------------

        /**
         * Positions the cursor just before the first build step that begins with the specified prefix.<p>
         * Steps added next are inserted from this position.
         *
         * @param prefix The prefix of the build step to locate.
         * @throws IllegalArgumentException if no step starts with this prefix.
         */
        public DockerfileTemplate moveCursorBefore(String prefix) {
            int i = 0;
            for (String step : buildSteps) {
                if (step.startsWith(prefix)) {
                    this.index = i;
                    return this;
                }
                i++;
            }
            throw noSuchStepFoundException(prefix);
        }


        /**
         * Moves the cursor one step forward.
         */
        public DockerfileTemplate moveCursorNext() {
            this.index++;
            return this;
        }

        /**
         * Moves the cursor just before ${switchNonRootUser} token.
         *
         * @see #moveCursorBefore(String)
         */
        public DockerfileTemplate moveCursorBeforeUserNonRoot() {
            return moveCursorBefore(decorateToken(SWITCH_NON_ROOT_TOKEN));
        }

        /**
         * Renders the Dockerfile template, with tokens still present.
         */
        public String render() {
            return buildSteps.stream()
                    .filter(step -> !optionalCopies.containsKey(step) || Files.exists(optionalCopies.get(step)))
                    .collect(Collectors.joining("\n"));

        }

        private IllegalArgumentException noSuchStepFoundException(String step) {
            return new IllegalArgumentException("No step starting with " + step + " found. " +
                    "Existing steps are:\n" + String.join("\n", buildSteps));
        }
    }

}


