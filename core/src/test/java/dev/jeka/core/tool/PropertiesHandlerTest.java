package dev.jeka.core.tool;

import dev.jeka.core.api.system.JkLocator;
import dev.jeka.core.api.depmanagement.JkRepoProperties;
import dev.jeka.core.api.system.JkProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class PropertiesHandlerTest {

    private static final String REPO_URL = "https://my.repo.example/maven";

    @TempDir
    Path baseDir;

    @BeforeEach
    void writeJekaProperties() throws IOException {
        String content = "jeka.cmd.zzq=project: pack\njeka.repos.download=" + REPO_URL + "\n";
        Files.write(baseDir.resolve(JkLocator.PROPERTIES_FILE), content.getBytes());
    }

    @Test
    void constructProperties_regularKBean_usesJekaProperties() {
        JkProperties props = masterProperties("::zzq");
        assertArrayEquals(new String[] {"project:", "pack"},
                new CmdLineArgs("::zzq").interpolated(props).get());
        assertTrue(JkRepoProperties.of(props).getDownloadRepos().getRepos().stream()
                .anyMatch(repo -> repo.getUrl().toString().startsWith(REPO_URL)));
    }

    @Test
    void constructProperties_adminKBean_ignoresJekaProperties() {
        assertNull(masterProperties("app:", "list").get("jeka.cmd.zzq"));
        assertNull(masterProperties("setup:", "openHomeDir").get("jeka.cmd.zzq"));
    }

    @Test
    void interpolation_fromEnvSystemParentAndLocal_ok() throws IOException {
        Path child = Files.createDirectories(baseDir.resolve("child"));
        write(baseDir, "a=parent\nref=${a}\nplus=p\n_hidden=h\n");
        write(child, "a=child\nown=${a}\nfromParent=${ref}\nuser=${user.name}\npath=${PATH}\n+plus=${a}\n_loc=${a}\nloc2=${loc}\n");
        JkProperties props = PropertiesHandler.constructRunbaseProperties(child);
        assertEquals("child", props.get("own"));
        assertEquals("parent", props.get("ref"));   // the child can't alter parent references
        assertEquals("parent", props.get("fromParent"));
        assertEquals(System.getProperty("user.name"), props.get("user"));
        assertEquals(System.getenv("PATH"), props.get("path"));
        assertEquals("p child", props.get("plus"));
        assertEquals("child", props.get("loc2"));
        assertNull(props.get("hidden"));
    }

    // With no parent jeka.properties, there is nothing to append to: '+my.x' is read as 'my.x'
    @Test
    void plusPrefix_noParentJekaProperties_readAsPlainKey() throws IOException {
        write(baseDir, "+my.x=plus\nref=${my.x}\n");
        JkProperties props = PropertiesHandler.constructRunbaseProperties(baseDir);
        assertEquals("plus", props.get("my.x"));
        assertEquals("plus", props.get("ref"));
        assertNull(props.get("+my.x"));
    }

    @Test
    void interpolation_undefined_fails() throws IOException {
        write(baseDir, "foo=${undefined.zzz}\n");
        Exception e = assertThrows(IllegalArgumentException.class,
                () -> PropertiesHandler.constructRunbaseProperties(baseDir));
        assertTrue(e.getMessage().contains("'foo' references '${undefined.zzz}'"));
    }

    @Test
    void interpolation_undefinedWithDefault_givesTheDefault() throws IOException {
        write(baseDir, "foo=[${undefined.zzz:}]\nbar=${my.a:b:c}\nbaz=${foo:other}\n");
        JkProperties props = PropertiesHandler.constructRunbaseProperties(baseDir);
        assertEquals("[]", props.get("foo"));
        assertEquals("b:c", props.get("bar"));
        assertEquals("[]", props.get("baz"));
    }

    @Test
    void localProperties_overrideJekaPropertiesAndAreReferenced() throws IOException {
        write(baseDir, "a=committed\nb=committed\nref=${a}\nfromLocal=${secret.only}\n");
        writeLocal(baseDir, "a=local\nsecret.only=s3\nown=${a}-${user.name}\n_rootOnly=r\njeka.repos.publish.password=p4ss\n");
        JkProperties props = PropertiesHandler.constructRunbaseProperties(baseDir);
        assertEquals("local", props.get("a"));
        assertEquals("committed", props.get("b"));
        assertEquals("local", props.get("ref"));
        assertEquals("s3", props.get("fromLocal"));
        assertEquals("local-" + System.getProperty("user.name"), props.get("own"));
        assertEquals("r", props.get("rootOnly"));
        String listing = props.toColumnText(30, 90, false).toString();
        assertFalse(listing.contains("p4ss"), listing);
    }

    @Test
    void localProperties_overriddenBySystemProperties() throws IOException {
        String key = "jk.test.local.sys";
        writeLocal(baseDir, key + "=local\n");
        System.setProperty(key, "sys");
        try {
            assertEquals("sys", PropertiesHandler.constructRunbaseProperties(baseDir).get(key));
        } finally {
            System.clearProperty(key);
        }
        assertEquals("local", PropertiesHandler.constructRunbaseProperties(baseDir).get(key));
    }

    @Test
    void localProperties_ofRootApplyToChildBases_othersIgnored() throws IOException {
        Path child = Files.createDirectories(baseDir.resolve("mods/a"));
        Files.createDirectories(baseDir.resolve("mods"));
        write(baseDir.resolve("mods"), "");
        write(child, "a=child\nref=${a}\n");
        writeLocal(baseDir, "a=root-local\n_rootOnly=r\n");
        writeLocal(child, "a=child-local\n");
        assertEquals(baseDir.toAbsolutePath().normalize(), PropertiesHandler.buildRoot(child));
        JkProperties props = PropertiesHandler.constructRunbaseProperties(child);
        assertEquals("root-local", props.get("a"));
        assertEquals("root-local", props.get("ref"));
        assertNull(props.get("rootOnly"));
    }

    @Test
    void jekaRoot_stopsInheritanceAndIsTheBuildRoot() throws IOException {
        Path sample = Files.createDirectories(baseDir.resolve("plugin/sample"));
        write(baseDir, "a=root\nb=root\n");
        write(baseDir.resolve("plugin"), "a=plugin\n");
        write(sample, "jeka.root=true\nc=sample\n");
        writeLocal(baseDir, "b=root-local\n");
        writeLocal(sample, "d=sample-local\n");
        assertEquals(sample.toAbsolutePath().normalize(), PropertiesHandler.buildRoot(sample));
        JkProperties props = PropertiesHandler.constructRunbaseProperties(sample);
        assertNull(props.get("a"));
        assertNull(props.get("b"));
        assertEquals("sample", props.get("c"));
        assertEquals("sample-local", props.get("d"));

        // A child of the declared root inherits from it, and stops there
        Path child = Files.createDirectories(sample.resolve("child"));
        write(child, "e=child\n");
        assertEquals(sample.toAbsolutePath().normalize(), PropertiesHandler.buildRoot(child));
        JkProperties childProps = PropertiesHandler.constructRunbaseProperties(child);
        assertEquals("sample", childProps.get("c"));
        assertNull(childProps.get("a"));
    }

    @Test
    void jekaRoot_falseOrAbsent_inheritanceUnchanged() throws IOException {
        Path child = Files.createDirectories(baseDir.resolve("child"));
        write(baseDir, "a=root\n");
        write(child, "jeka.root=false\n");
        assertEquals("root", PropertiesHandler.constructRunbaseProperties(child).get("a"));
    }

    @Test
    void localProperties_absent_unchanged() throws IOException {
        write(baseDir, "a=committed\n");
        assertEquals("committed", PropertiesHandler.constructRunbaseProperties(baseDir).get("a"));
    }

    private static void writeLocal(Path dir, String content) throws IOException {
        Files.write(dir.resolve(JkConstants.LOCAL_PROPERTIES_FILE), content.getBytes());
    }

    private static void write(Path dir, String content) throws IOException {
        Files.write(dir.resolve(JkLocator.PROPERTIES_FILE), content.getBytes());
    }

    private JkProperties masterProperties(String... args) {
        return PropertiesHandler.constructProperties(baseDir, new CmdLineArgs(args).containsAdminKBeans());
    }
}
