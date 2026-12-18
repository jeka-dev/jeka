package dev.jeka.core.tool.builtins.setup;

import dev.jeka.core.api.system.JkProperties;
import dev.jeka.core.tool.builtins.setup.MavenSettingsImport.Entry;
import dev.jeka.core.tool.builtins.setup.MavenSettingsImport.Result;
import dev.jeka.core.tool.builtins.setup.MavenSettingsImport.Variable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.function.UnaryOperator;

import static org.junit.jupiter.api.Assertions.*;

class MavenSettingsImportTest {

    private static final String USER_SETTINGS = """
            <settings>
              <servers>
                <server><id>company-nexus</id><username>me</username><password>s3cret</password></server>
                <server><id>snapshots</id><username>me</username><password>s3cret</password></server>
                <server><id>from-env</id><username>me</username><password>${env.MY_PWD}</password></server>
                <server><id>encrypted</id><username>bob</username><password>{COQLCE6DU6GtcS5P=}</password></server>
                <server>
                  <id>with-headers</id>
                  <configuration><httpHeaders>
                    <property><name>Authorization</name><value>Bearer t0ken</value></property>
                  </httpHeaders></configuration>
                </server>
                <server><id>ssh</id><username>git</username><passphrase>p4ssphrase</passphrase></server>
              </servers>
              <mirrors>
                <mirror><id>external</id><url>https://ext.mycompany.com/maven</url><mirrorOf>external:*</mirrorOf></mirror>
                <mirror><id>company-nexus</id><url>https://nexus.mycompany.com/repository/maven-public</url><mirrorOf>*</mirrorOf></mirror>
              </mirrors>
              <profiles>
                <profile>
                  <id>dev</id>
                  <repositories>
                    <repository><id>snapshots</id><url>https://nexus.mycompany.com/repository/snapshots</url></repository>
                    <repository><id>from-env</id><url>https://other.example.org/maven</url></repository>
                  </repositories>
                  <pluginRepositories>
                    <pluginRepository><id>encrypted</id><url>https://plugins.example.org/m2</url></pluginRepository>
                  </pluginRepositories>
                </profile>
                <profile>
                  <id>by-default</id>
                  <activation><activeByDefault>true</activeByDefault></activation>
                  <repositories>
                    <repository><id>with-headers</id><url>https://pkg.example.net/maven</url></repository>
                    <repository><id>ssh</id><url>https://ssh.example.net/maven</url></repository>
                  </repositories>
                </profile>
                <profile>
                  <id>inactive</id>
                  <repositories>
                    <repository><id>never</id><url>https://never.example.com</url></repository>
                  </repositories>
                </profile>
              </profiles>
              <activeProfiles><activeProfile>dev</activeProfile></activeProfiles>
            </settings>
            """;

    // Global settings: the user ones win for the same ids
    private static final String GLOBAL_SETTINGS = """
            <settings>
              <servers>
                <server><id>snapshots</id><username>global</username><password>global</password></server>
                <server><id>global-only</id><username>g</username><password>gpwd</password></server>
              </servers>
              <profiles>
                <profile>
                  <id>dev</id>
                  <repositories>
                    <repository><id>ignored</id><url>https://ignored.example.com</url></repository>
                  </repositories>
                </profile>
                <profile>
                  <id>global</id>
                  <repositories>
                    <repository><id>global-only</id><url>https://global.example.com/m2</url></repository>
                  </repositories>
                </profile>
              </profiles>
              <activeProfiles><activeProfile>global</activeProfile></activeProfiles>
            </settings>
            """;

    @TempDir
    Path dir;

    @Test
    void entries_mirrorOfAllFirst_activeProfilesOnly_userSettingsWin() throws Exception {
        List<Entry> entries = MavenSettingsImport.entries(settings(), new Properties());
        assertEquals(List.of("company-nexus", "external", "snapshots", "from-env", "encrypted", "with-headers", "ssh",
                "global-only"), entries.stream().map(Entry::name).toList());
        assertTrue(entries.get(0).mirrorsAll());
        assertEquals("mirror of external:*", entries.get(1).kind());
        assertEquals("profile 'dev'", entries.get(2).kind());
        assertEquals("me", entries.get(2).server().username());

        String rendered = MavenSettingsImport.render(entries, List.of(dir.resolve("settings.xml")));
        assertTrue(rendered.contains("credentials: server 'company-nexus'"), rendered);
        assertTrue(rendered.contains("credentials: same as 1"), rendered);
        assertFalse(rendered.contains("s3cret"), rendered);
    }

    @Test
    void toProperties_secretsAsVariables() throws Exception {
        List<Entry> entries = MavenSettingsImport.entries(settings(), new Properties());
        Result result = MavenSettingsImport.toProperties(entries);
        Map<String, String> props = result.props();

        // Shared password and username: one variable each, named after the common host
        assertEquals("${NEXUS_MYCOMPANY_PASSWORD}", props.get("jeka.repos.company-nexus.password"));
        assertEquals("${NEXUS_MYCOMPANY_PASSWORD}", props.get("jeka.repos.snapshots.password"));
        assertEquals("https://nexus.mycompany.com/repository/maven-public", props.get("jeka.repos.company-nexus"));
        // 'me' is the username of servers on several hosts: named after the first server id
        assertEquals("${COMPANY_NEXUS_USERNAME}", props.get("jeka.repos.company-nexus.username"));
        assertEquals("${COMPANY_NEXUS_USERNAME}", props.get("jeka.repos.from-env.username"));
        // An environment variable reference stays a reference to the same variable
        assertEquals("${MY_PWD}", props.get("jeka.repos.from-env.password"));
        // Encrypted: a variable, flagged
        assertEquals("${PLUGINS_EXAMPLE_PASSWORD}", props.get("jeka.repos.encrypted.password"));
        // Header
        assertEquals("${PKG_EXAMPLE_AUTHORIZATION_TOKEN}", props.get("jeka.repos.with-headers.headers.Authorization"));
        // No passphrase property
        assertTrue(props.keySet().stream().noneMatch(key -> key.contains("passphrase")));

        // No secret value written
        assertTrue(props.values().stream().noneMatch(v -> v.contains("s3cret") || v.contains("t0ken")
                || v.contains("COQLCE6DU6GtcS5P") || v.contains("p4ssphrase") || v.contains("gpwd")));

        List<Variable> variables = result.variables();
        Variable encrypted = variables.stream().filter(v -> v.name().equals("PLUGINS_EXAMPLE_PASSWORD"))
                .findFirst().orElseThrow();
        assertTrue(encrypted.encrypted());
        for (Variable variable : variables) {
            String name = variable.name();
            String dotted = name.toLowerCase().replace('_', '.');
            assertEquals(variable.secret(), JkProperties.SENSITIVE_KEY_PATTERN.test(name), name);
            assertEquals(variable.secret(), JkProperties.SENSITIVE_KEY_PATTERN.test(dotted), dotted);
            assertTrue(name.matches("[A-Z][A-Z0-9_]*_(USERNAME|PASSWORD|TOKEN)"), name);
        }
    }

    @Test
    void variableLines_valuesOnlyOnRequest_encryptedNeverCopied() throws Exception {
        List<Variable> variables = MavenSettingsImport.toProperties(
                MavenSettingsImport.entries(settings(), new Properties())).variables();
        String withoutValues = MavenSettingsImport.variableLines(variables, false, false);
        assertTrue(withoutValues.contains("export NEXUS_MYCOMPANY_PASSWORD='...'"), withoutValues);
        assertFalse(withoutValues.contains("s3cret"));
        String withValues = MavenSettingsImport.variableLines(variables, true, false);
        assertTrue(withValues.contains("export NEXUS_MYCOMPANY_PASSWORD='s3cret'"), withValues);
        assertTrue(withValues.contains("# PLUGINS_EXAMPLE_PASSWORD: encrypted"), withValues);
        assertFalse(withValues.contains("COQLCE6DU6GtcS5P"), withValues);
        String windows = MavenSettingsImport.variableLines(variables, true, true);
        assertTrue(windows.contains("setx NEXUS_MYCOMPANY_PASSWORD \"s3cret\""), windows);
    }

    @Test
    void run_all_mirrorOfAllIsTheOnlyDownloadRepo() throws Exception {
        Path propFile = dir.resolve("global.properties");
        Files.writeString(propFile, "# My comment\nother=value\n");
        List<String> copied = new ArrayList<>();
        MavenSettingsImport.run(settings(), List.of(), propFile, "all", null, copied::add, false);

        String content = Files.readString(propFile);
        assertTrue(content.startsWith("# My comment\nother=value\n"), content);
        Properties props = load(propFile);
        assertEquals("company-nexus", props.getProperty("jeka.repos.download"));
        assertEquals("${NEXUS_MYCOMPANY_PASSWORD}", props.getProperty("jeka.repos.company-nexus.password"));
        assertNull(props.getProperty("jeka.repos.snapshots"));
        assertFalse(content.contains("s3cret"));
        assertTrue(copied.isEmpty());  // no question without terminal
    }

    @Test
    void run_interactive_choose_replaceAndClipboard() throws Exception {
        Path propFile = dir.resolve("global.properties");
        Files.writeString(propFile, "jeka.repos.snapshots=https://old.example.com\n"
                + "jeka.repos.download=snapshots\n");
        List<String> copied = new ArrayList<>();
        // 3=snapshots (configured: replace), 4=from-env; then replace download, then copy
        Deque<String> answers = new ArrayDeque<>(List.of("c", "3,9", "3,4", "y", "y", "y"));
        Result result = MavenSettingsImport.run(settings(), List.of(), propFile, null, prompt(answers),
                copied::add, false);

        assertTrue(answers.isEmpty(), answers.toString());
        Properties props = load(propFile);
        assertEquals("https://nexus.mycompany.com/repository/snapshots", props.getProperty("jeka.repos.snapshots"));
        assertEquals("snapshots, from-env", props.getProperty("jeka.repos.download"));
        assertEquals("${MY_PWD}", props.getProperty("jeka.repos.from-env.password"));
        assertEquals(1, copied.size());
        assertTrue(copied.get(0).contains("export NEXUS_MYCOMPANY_PASSWORD='s3cret'"), copied.get(0));
        assertFalse(Files.readString(propFile).contains("s3cret"));
        assertFalse(result.props().isEmpty());
    }

    @Test
    void run_interactive_enterImportsAll_configuredKeptByDefault() throws Exception {
        Path propFile = dir.resolve("global.properties");
        Files.writeString(propFile, "jeka.repos.company-nexus=https://old.example.com\n");
        // Enter: all not configured, without the mirror of '*' (configured); download: then no copy
        Deque<String> answers = new ArrayDeque<>(List.of("", ""));
        MavenSettingsImport.run(settings(), List.of(), propFile, null, prompt(answers), text -> true, false);
        Properties props = load(propFile);
        assertEquals("https://old.example.com", props.getProperty("jeka.repos.company-nexus"));
        assertEquals("company-nexus, external, snapshots, from-env, encrypted, with-headers, ssh, global-only",
                props.getProperty("jeka.repos.download"));
    }

    @Test
    void run_notInteractive_noSelection_nothingWritten() throws Exception {
        Path propFile = dir.resolve("global.properties");
        Files.writeString(propFile, "a=b\n");
        assertTrue(MavenSettingsImport.run(settings(), List.of(), propFile, null, null, text -> true, false)
                .props().isEmpty());
        assertEquals("a=b\n", Files.readString(propFile));
        // 'n' stops
        MavenSettingsImport.run(settings(), List.of(), propFile, null, prompt(new ArrayDeque<>(List.of("n"))),
                text -> true, false);
        assertEquals("a=b\n", Files.readString(propFile));
    }

    @Test
    void names() {
        assertEquals("NEXUS_MYCOMPANY", MavenSettingsImport.hostBaseName("nexus.mycompany.com"));
        assertEquals("MYCOMPANY", MavenSettingsImport.hostBaseName("www.mycompany.com"));
        assertEquals("LOCALHOST", MavenSettingsImport.hostBaseName("localhost"));
        assertEquals("REPO_10_0_0_1", MavenSettingsImport.hostBaseName("10.0.0.1"));
        assertEquals("my-repo", MavenSettingsImport.propertyName("my.repo"));
        assertEquals("download-repo", MavenSettingsImport.propertyName("download"));
    }

    private MavenSettings settings() throws Exception {
        Path user = dir.resolve("settings.xml");
        Path global = dir.resolve("global-settings.xml");
        Files.writeString(user, USER_SETTINGS);
        Files.writeString(global, GLOBAL_SETTINGS);
        return MavenSettings.read(List.of(user, global, dir.resolve("missing.xml")));
    }

    private static UnaryOperator<String> prompt(Deque<String> answers) {
        return question -> answers.poll();
    }

    private static Properties load(Path file) throws IOException {
        Properties result = new Properties();
        try (Reader reader = Files.newBufferedReader(file)) {
            result.load(reader);
        }
        return result;
    }

}
