package dev.jeka.core.api.tooling.maven;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class JkMvnLocalRepoTest {

    private static final Map<String, String> ENV = Map.of("REPO_ROOT", "/data");

    @Test
    void localRepo_noSettings_isDefault(@TempDir Path home) {
        assertEquals(home.resolve(".m2/repository"),
                JkMvn.localRepo(null, home.resolve(".m2/settings.xml"), home, ENV::get));
    }

    @Test
    void localRepo_systemProperty_wins(@TempDir Path home) throws Exception {
        Path settings = writeSettings(home, "<localRepository>/from/settings</localRepository>");
        assertEquals(Paths.get("/from/property"), JkMvn.localRepo(" /from/property ", settings, home, ENV::get));
    }

    @Test
    void localRepo_fromSettings_withVariables(@TempDir Path home) throws Exception {
        Path settings = writeSettings(home, "<localRepository>${user.home}/repo</localRepository>");
        assertEquals(Paths.get(home + "/repo"), JkMvn.localRepo(null, settings, home, ENV::get));

        settings = writeSettings(home, "<localRepository>${env.REPO_ROOT}/m2</localRepository>");
        assertEquals(Paths.get("/data/m2"), JkMvn.localRepo("", settings, home, ENV::get));
    }

    @Test
    void localRepo_settingsWithoutLocalRepository_isDefault(@TempDir Path home) throws Exception {
        Path settings = writeSettings(home, "<offline>false</offline>");
        assertEquals(home.resolve(".m2/repository"), JkMvn.localRepo(null, settings, home, ENV::get));
    }

    @Test
    void localRepo_invalidSettings_isDefault(@TempDir Path home) throws Exception {
        Path settings = Files.createDirectories(home.resolve(".m2")).resolve("settings.xml");
        Files.writeString(settings, "<settings><localRepository>");
        assertEquals(home.resolve(".m2/repository"), JkMvn.localRepo(null, settings, home, ENV::get));
    }

    private static Path writeSettings(Path home, String content) throws Exception {
        Path settings = Files.createDirectories(home.resolve(".m2")).resolve("settings.xml");
        Files.writeString(settings, "<settings xmlns=\"http://maven.apache.org/SETTINGS/1.0.0\">" + content
                + "</settings>");
        return settings;
    }

}
