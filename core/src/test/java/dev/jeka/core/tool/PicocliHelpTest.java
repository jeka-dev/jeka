package dev.jeka.core.tool;

import dev.jeka.core.api.file.JkPathSequence;
import dev.jeka.core.api.system.JkProperties;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PicocliHelpTest {

    @Test
    void kbeanHelp_docWithDollarBraces_displayedAsIs() {
        String help = PicocliHelp.kbeanHelp(JkBeanDescription.of(DocVariablesKBean.class, false))
                .getUsageMessage(CommandLine.Help.Ansi.OFF);

        assertTrue(help.contains("Class doc with ${class.var}"), help);
        assertTrue(help.contains("Field doc with ${field.var}"), help);
        assertTrue(help.contains("Method doc with ${method.var}"), help);
        assertFalse(help.contains("null"), help);
    }

    @JkDoc("Class doc with ${class.var}.")
    public static class DocVariablesKBean extends KBean {

        @JkDoc("Field doc with ${field.var}")
        public String foo = "x";

        @JkDoc("Method doc with ${method.var}")
        public void hi() {
            // Only its doc is tested
        }
    }

    @Test
    void kbeanHelp_undocumentedPostInitOnLongKBeanName_readable() {
        String help = PicocliHelp.kbeanHelp(JkBeanDescription.of(UndocumentedPostInitKBean.class, false))
                .getUsageMessage(CommandLine.Help.Ansi.OFF)
                .replaceAll("\u001B\\[[;\\d]*m", "");  // JkAnsi colors

        assertFalse(help.contains("null"), help);
        assertTrue(help.contains("AVeryLongNameForATargetedKBean"), help);
        assertFalse(help.contains("Undocumented."), help);  // A hook without @JkDoc shows no description
    }

    public static class UndocumentedPostInitKBean extends KBean {

        @JkPostInit
        private void postInit(AVeryLongNameForATargetedKBean kbean) {
            // Only its presence in the help is tested
        }
    }

    public static class AVeryLongNameForATargetedKBean extends KBean {
    }

    @Test
    void printKBeanHelp_standardKBean_listsFields(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir)
            throws Exception {
        JkRunbase runbase = KBeanTestLoader.load(dir.toRealPath(),
                dev.jeka.core.tool.builtins.jekasrc.JekasrcKBean.class).getRunbase();
        List<String> kbeans = List.of(dev.jeka.core.tool.builtins.jekasrc.JekasrcKBean.class.getName());
        ByteArrayOutputStream out = new ByteArrayOutputStream();

        assertTrue(PicocliHelp.printKBeanHelp(JkPathSequence.of(), kbeans, "jekasrc", runbase, new PrintStream(out, true)));
        assertTrue(out.toString().contains("jarType"), out.toString());
        assertFalse(PicocliHelp.printKBeanHelp(JkPathSequence.of(), kbeans, "unknown", runbase,
                new PrintStream(new ByteArrayOutputStream(), true)));
    }

    @Test
    void printKBeanHelp_sensitiveFields_valuesMasked(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir)
            throws Exception {
        JkRunbase runbase = KBeanTestLoader.load(dir.toRealPath(), SecretsKBean.class).getRunbase();
        List<String> kbeans = List.of(SecretsKBean.class.getName());
        ByteArrayOutputStream out = new ByteArrayOutputStream();

        assertTrue(PicocliHelp.printKBeanHelp(JkPathSequence.of(), kbeans, SecretsKBean.class.getName(), runbase,
                new PrintStream(out, true)));

        String help = out.toString().replaceAll("\u001B\\[[;\\d]*m", "");
        assertFalse(help.contains("pwdValue"), help);
        assertFalse(help.contains("tokenValue"), help);
        assertFalse(help.contains("passphraseValue"), help);
        assertTrue(help.contains("{JK_TEST_UNDEFINED_TOKEN:-***}"), help);
        assertTrue(help.contains("userValue"), help);  // non-sensitive values are still displayed
    }

    public static class SecretsKBean extends KBean {

        @JkDoc("Password")
        public String repoPassword = "pwdValue";

        @JkPropValue("JK_TEST_UNDEFINED_TOKEN")
        @JkDoc("Token")
        public String apiToken = "tokenValue";

        @JkDoc("Passphrase")
        public String signingKeyPassphrase = "passphraseValue";

        @JkDoc("User")
        public String user = "userValue";
    }

    @Test
    void printKBeanHelp_fieldsWithoutDefault_noNullDefault(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir)
            throws Exception {
        JkRunbase runbase = KBeanTestLoader.load(dir.toRealPath(), DefaultsKBean.class).getRunbase();
        List<String> kbeans = List.of(DefaultsKBean.class.getName());
        ByteArrayOutputStream out = new ByteArrayOutputStream();

        assertTrue(PicocliHelp.printKBeanHelp(JkPathSequence.of(), kbeans, DefaultsKBean.class.getName(), runbase,
                new PrintStream(out, true)));

        String help = out.toString().replaceAll("\u001B\\[[;\\d]*m", "");
        assertFalse(help.contains("_NULL_"), help);
        assertTrue(help.contains("Default: set"), help);
        assertTrue(help.contains("Default: {JK_TEST_UNDEFINED_NAME}"), help);
        assertEquals(2, help.split("Default:", -1).length - 1, help);
    }

    public static class DefaultsKBean extends KBean {

        @JkDoc("With default")
        public String withDefault = "set";

        @JkDoc("Without default")
        public String withoutDefault;

        @JkPropValue("JK_TEST_UNDEFINED_NAME")
        @JkDoc("From an environment variable, without default")
        public String fromEnv;
    }

    @Test
    void printCmdHelp_defaultKBeanDocWithDollarBraces_displayedAsIs() {
        KBeanResolution resolution = new KBeanResolution(List.of(DocVariablesKBean.class.getName()), List.of(),
                DocVariablesKBean.class.getName(), true);
        ByteArrayOutputStream out = new ByteArrayOutputStream();

        PicocliHelp.printCmdHelp(JkPathSequence.of(), resolution, JkProperties.of(), new PrintStream(out, true));

        String help = out.toString().replaceAll("\u001B\\[[;\\d]*m", "");
        assertTrue(help.contains("Description  : Class doc with ${class.var}"), help);
        assertTrue(help.contains("Standard KBeans"), help);
    }

    @Test
    void printCmdHelp_otherKBeansAndShorthands_listedInTheirSections() {
        KBeanResolution resolution = new KBeanResolution(
                List.of(DocVariablesKBean.class.getName(), AVeryLongNameForATargetedKBean.class.getName()),
                List.of(), DocVariablesKBean.class.getName(), true);
        JkProperties props = JkProperties.ofMap("test",
                java.util.Map.of("jeka.cmd.packAll", "project: pack", "jeka.cmd._hidden", "jekasrc: test"));
        ByteArrayOutputStream out = new ByteArrayOutputStream();

        PicocliHelp.printCmdHelp(JkPathSequence.of(), resolution, props, new PrintStream(out, true));

        String help = out.toString().replaceAll("\u001B\\[[;\\d]*m", "");
        assertTrue(help.contains("Other KBeans"), help);
        assertTrue(help.contains("AVeryLongNameForATargeted:"), help);
        assertTrue(help.contains("Shorthands"), help);
        assertTrue(help.contains("::packAll"), help);
        assertFalse(help.contains("::_hidden"), help);
    }

    @Test
    void printCmdHelp_footer_notWrappedInsideAnsiCode() {
        KBeanResolution resolution = new KBeanResolution(List.of(DocVariablesKBean.class.getName()), List.of(),
                DocVariablesKBean.class.getName(), true);
        ByteArrayOutputStream out = new ByteArrayOutputStream();

        PicocliHelp.printCmdHelp(JkPathSequence.of(), resolution, JkProperties.of(), new PrintStream(out, true));

        // A line wrapped inside an ANSI code leaves an ESC char that is not part of a whole code
        String help = out.toString().replaceAll("\u001B\\[[;\\d]*m", "");
        assertFalse(help.contains("\u001B"), help);
        assertTrue(help.replaceAll("\\s+", " ").contains(
                "Execute jeka <kbean>: --doc (as jeka docker: --doc) to get details on specific KBean."), help);
        assertTrue(help.replaceAll("\\s+", " ").contains(
                "Execute jeka --doc-plugins to list official plugins (coverage, Sonar, Spring Boot, Kotlin...)."), help);
    }

    @Test
    void kbeanHelp_preInit_listed() {
        String help = PicocliHelp.kbeanHelp(JkBeanDescription.of(PreInitKBean.class, false))
                .getUsageMessage(CommandLine.Help.Ansi.OFF)
                .replaceAll("\u001B\\[[;\\d]*m", "");

        assertTrue(help.contains("On initialization (@"), help);
        assertTrue(help.contains("AVeryLongNameForATargetedKBean"), help);
        assertFalse(help.contains("Undocumented."), help);  // A hook without @JkDoc shows no description
    }

    public static class PreInitKBean extends KBean {

        @JkPreInit
        private static void preInit(AVeryLongNameForATargetedKBean kbean) {
            // Only its presence in the help is tested
        }
    }

    @Test
    void kbeanHelp_initAndHooks_gatheredByKBean() {
        String help = PicocliHelp.kbeanHelp(JkBeanDescription.of(HooksKBean.class, false))
                .getUsageMessage(CommandLine.Help.Ansi.OFF)
                .replaceAll("\u001B\\[[;\\d]*m", "")
                .replace("\r\n", "\n");

        String initialization = help.substring(help.indexOf("On initialization"));
        assertTrue(initialization.contains("      HooksKBean    Registers ${foo}.\n"
                + "                    Second line.\n"
                + "      ATargetKBean  Before.\n"
                + "                    After, "), help);
        assertTrue(initialization.lines().allMatch(line -> line.length() <= 80), help);
        assertEquals(initialization.indexOf("ATargetKBean"), initialization.lastIndexOf("ATargetKBean"), help);
    }

    @Test
    void kbeanHelp_undocumentedInit_notListed() {
        String help = PicocliHelp.kbeanHelp(JkBeanDescription.of(UndocumentedInitKBean.class, false))
                .getUsageMessage(CommandLine.Help.Ansi.OFF);

        assertFalse(help.contains("On initialization"), help);
    }

    public static class HooksKBean extends KBean {

        @JkDoc("Registers ${foo}.\nSecond line.")
        @Override
        protected void init() {
            // Only its doc is tested
        }

        @JkDoc("Before.")
        @JkPreInit
        private static void preInit(ATargetKBean kbean) {
            // Only its doc is tested
        }

        @JkDoc("After, with a description long enough to be wrapped on several lines of the help, each aligned.")
        @JkPostInit
        private void postInit(ATargetKBean kbean) {
            // Only its doc is tested
        }
    }

    public static class ATargetKBean extends KBean {
    }

    public static class UndocumentedInitKBean extends KBean {

        @Override
        protected void init() {
            // Only its absence from the help is tested
        }
    }

    @Test
    void mainHelp_optionsWithShortNamesOfAnyLength_aligned() {
        String help = PicocliCommands.mainCommandLine().getUsageMessage(CommandLine.Help.Ansi.OFF);

        assertTrue(help.contains("\n  -c, --clean "), help);
        assertTrue(help.contains("\n  -cw, --clean-work "), help);
        assertTrue(help.contains("\n  -cp, --classpath="), help);
        assertTrue(help.contains("\n  --strict "), help);
    }

}
