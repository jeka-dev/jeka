package dev.jeka.core.tool.builtins.jekasrc;

import dev.jeka.core.api.file.JkPathFile;
import dev.jeka.core.api.file.JkPathTree;
import dev.jeka.core.internal.utils.PathUtils;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JkJekasrcScaffoldTest {

    @Test
    void scaffold_app_ok() throws Exception {
        Path baseDir = PathUtils.createTempDirectory("jk-test-");
        JekasrcKBean.JekasrcScaffoldOptions options = new JekasrcKBean.JekasrcScaffoldOptions();
        options.kind = JkJekasrcScaffold.Kind.APP;
        JkJekasrcScaffold selfScaffold = JkJekasrcScaffold.of(baseDir, options);
        selfScaffold.run();

        String readmeTitle = JkPathFile.of(baseDir.resolve("README.md")).readAsLines().get(0);
        assertEquals("# " + baseDir.getFileName(), readmeTitle);
        assertTrue(JkPathFile.of(baseDir.resolve("README.md")).readAsString().contains("[AGENTS.md](AGENTS.md)"));
        assertTrue(JkPathFile.of(baseDir.resolve("AGENTS.md")).readAsString().contains(" pack"));

        // cleanup
        JkPathTree.of(baseDir).deleteRoot();
    }

    @Test
    public void scaffold_script_ok() throws Exception {
        Path baseDir = PathUtils.createTempDirectory("jk-test-");
        JekasrcKBean.JekasrcScaffoldOptions options = new JekasrcKBean.JekasrcScaffoldOptions();
        options.kind = JkJekasrcScaffold.Kind.JEKA_SCRIPT;
        JkJekasrcScaffold selfScaffold = JkJekasrcScaffold.of(baseDir, options);
        selfScaffold.run();

        // cleanup
        JkPathTree.of(baseDir).deleteRoot();
    }

    @Test
    void scaffold_plugin_activatesCustomKBeanSettingCompatibilityRange() {
        Path baseDir = PathUtils.createTempDirectory("jk-test-");
        JekasrcKBean.JekasrcScaffoldOptions options = new JekasrcKBean.JekasrcScaffoldOptions();
        options.kind = JkJekasrcScaffold.Kind.PLUGIN;
        JkJekasrcScaffold.of(baseDir, options).run();

        // Custom.java configures the module id, version and manifest: it must be activated
        String jekaProps = JkPathFile.of(baseDir.resolve("jeka.properties")).readAsString();
        assertTrue(jekaProps.contains("@custom=on"), jekaProps);

        // getManifest() returns a new instance on each call: the range must go through manifestCustomizers
        String custom = JkPathFile.of(baseDir.resolve("jeka-src/_dev/Custom.java")).readAsString();
        assertTrue(custom.contains("jekasrcKBean.manifestCustomizers.append("), custom);

        JkPathTree.of(baseDir).deleteRoot();
    }

}
