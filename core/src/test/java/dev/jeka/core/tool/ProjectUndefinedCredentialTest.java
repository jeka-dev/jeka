package dev.jeka.core.tool;

import dev.jeka.core.api.depmanagement.JkDependencySet;
import dev.jeka.core.api.depmanagement.JkRepoSet;
import dev.jeka.core.tool.builtins.project.ProjectKBean;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * A credential referencing an undefined variable, as 'setup: importMavenSettings' writes them in global.properties,
 * doesn't prevent loading the project KBean. Global properties are read lazily, as system properties: the test
 * declares the credential as a system property, as it can't write in the global.properties of the JeKa user home.
 */
class ProjectUndefinedCredentialTest {

    @TempDir
    Path baseDir;

    private BehaviorSettings initialSettings;

    private ClassLoader initialClassloader;

    @BeforeEach
    void setUp() {
        initialSettings = BehaviorSettings.INSTANCE;
        initialClassloader = Thread.currentThread().getContextClassLoader();
        BehaviorSettings.INSTANCE = BehaviorSettings.ofDefault();
    }

    @AfterEach
    void tearDown() {
        BehaviorSettings.INSTANCE = initialSettings;
        Thread.currentThread().setContextClassLoader(initialClassloader);
    }

    @Test
    void load_undefinedCredentialReference_noFailure() throws IOException {
        Path dir = baseDir.toRealPath();
        Files.writeString(dir.resolve("jeka.properties"), """
                @project=on
                @project.moduleId=org.example:my-app
                """);
        String credentialProp = "jeka.repos.jktestcompany.password";
        System.setProperty(credentialProp, "${UNDEFINED_JK_TEST_COMPANY_PASSWORD}");
        try {
            Engine engine = Engine.of(true, dir, JkRepoSet.ofLocal(), JkDependencySet.of());
            engine.resolveKBeans();
            Engines.registerMaster(engine);
            JkRunbase runbase = engine.getOrCreateRunbase(new KBeanAction.Container(), true);
            ProjectKBean project = runbase.load(ProjectKBean.class);

            assertEquals("org.example:my-app", project.project.getModuleId().toString());
        } finally {
            System.clearProperty(credentialProp);
        }
    }

}
