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

package dev.jeka.core.tool;

import dev.jeka.core.api.file.JkPathSequence;
import dev.jeka.core.api.java.JkClassLoader;
import dev.jeka.core.api.system.JkAnsi;
import dev.jeka.core.api.system.JkInfo;
import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.api.system.JkProperties;
import dev.jeka.core.internal.utils.StringUtils;

import java.io.PrintStream;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Prints the help, version and KBean documentation displayed by the <code>jeka</code> command line.
 */
class PicocliHelp {

    private static final int MAX_KBEAN_NAME_WIDTH = 20;

    private PicocliHelp() {
        // Not meant to be instantiated
    }

    private static final String SECTION_OTHER_KBEANS_HEADING = "otherKBeanHeading";

    private static final String SECTION_OTHER_KBEANS_DETAILS = "otherKbeanDetails";

    private static final String SECTION_STD_KBEANS_HEADING = "stdKBeanHeading";

    private static final String SECTION_STD_KBEANS_DETAILS = "stdKbeanDetails";

    private static final String SECTION_SHORTHANDS_HEADING = "shorthandHeading";

    private static final String SECTION_SHORTHANDS_DETAILS = "shortHandDetails";

    static void printUsageHelp(PrintStream printStream) {
        CommandLine commandLine = PicocliCommands.mainCommandLine();
        commandLine.usage(printStream, colorScheme());
    }

    /*
     * The parent is the context classloader, which already loaded the classes of the classpath: none is loaded twice.
     * Otherwise, a static initializer mixing classes of both would fail.
     */
    static ClassLoader helpClassLoader(Iterable<java.nio.file.Path> classpath) {
        return JkClassLoader.of(classpath, Thread.currentThread().getContextClassLoader()).get();
    }

    static void printVersionHelp(PrintStream printStream) {
        printStream.println(JkInfo.getJekaVersion());  // no need of carriage return
    }

    // On stderr: scripts read the version on stdout
    static void printVersionHint(PrintStream printStream) {
        printStream.println("AI agents: run 'jeka --llms' before any search: a short guide, enough to create (Spring Boot or not), build and customize a project.");
    }

    static void printCmdHelp(JkPathSequence classpath,
                             KBeanResolution kbeanResolution,
                             JkProperties props,
                             PrintStream printStream) {
        cmdHelp(classpath, kbeanResolution, props)
                .usage(printStream, colorScheme());
    }

    static void printPluginsHelp(List<String> kbeanClassNames, PrintStream printStream) {
        String text = OfficialPlugins.docText(OfficialPlugins.load(), kbeanClassNames);
        printStream.print(colorScheme().ansi().string(text));
        printStream.flush();
    }

    // returns false if kbeanName does not match any KBean
    static boolean printKBeanHelp(JkPathSequence classpath,
                                 List<String> kbeanClassNames,
                                 String kbeanName,
                                 JkRunbase runbase,
                                 PrintStream printStream) {
        JkBeanDescription beanDescription = kbeanDescription(classpath, kbeanClassNames, kbeanName, runbase);
        if (beanDescription == null) {
            return false;
        }
        CommandLine commandLine = kbeanHelp(beanDescription);
        commandLine.usage(printStream, colorScheme());
        if (!StringUtils.isBlank(beanDescription.docUlr)) {
            printStream.println("\nSee: " + beanDescription.docUlr);
        }
        return true;
    }

    private static CommandLine cmdHelp(
            JkPathSequence classpath,
            KBeanResolution kbeanResolution,
            JkProperties props) {

        String defaultKBeanClassName = kbeanResolution.defaultKbeanClassName;

        ClassLoader classLoader = helpClassLoader(classpath);

        // Add commands and options from default KBean
        final CommandLine.Model.CommandSpec main;
        JkBeanDescription beanDescription = null;
        if (defaultKBeanClassName != null) {
            Class<? extends KBean> defaultKBeanClass = JkClassLoader.of(classLoader).load(defaultKBeanClassName);
            beanDescription = JkBeanDescription.of(defaultKBeanClass, false);
            main = PicocliCommands.fromKBeanDesc(beanDescription);
        } else {
            main = dev.jeka.core.tool.CommandLine.Model.CommandSpec.create().name("");
        }

        // Configure Usage
        main.usageMessage().synopsisHeading("");
        List<String> synopsis = new LinkedList<>();

        // -- Case defaultKBean is present
        if (defaultKBeanClassName != null) {
            synopsis.add(String.format("@|magenta Default KBean|@ @|yellow %s:|@ %s",
                    KBean.name(defaultKBeanClassName), defaultKBeanClassName));
            if (!StringUtils.isBlank(beanDescription.synopsisHeader)) {
                synopsis.add("Description  : " + PicocliCommands.escapeVariables(beanDescription.synopsisHeader));
            }
            if (!beanDescription.beanFields.isEmpty()) {
                synopsis.add(JkAnsi.colorize(JkAnsi.Color.MAGENTA, "\nFields"));
            }

        }
        main.usageMessage()
                .customSynopsis(synopsis.toArray(new String[0]));
        if (beanDescription != null && !beanDescription.beanMethods.isEmpty()) {
            main.usageMessage().commandListHeading(JkAnsi.colorize(JkAnsi.Color.MAGENTA, "Methods\n"));
        }

        // Add section for Standard KBeans
        Map<String, String> stdKBeans = new LinkedHashMap<>();
        for (Class<? extends KBean> kbeanClass : JkBeanDescription.STANDARD_KBEAN_CLASSES) {
            JkBeanDescription description = JkBeanDescription.of(kbeanClass, false);
            String name = KBean.name(kbeanClass);
            stdKBeans.put( String.format("@|yellow %s:|@", name),
                    PicocliCommands.escapeVariables(description.synopsisHeader));
        }
        CommandLine commandLine = PicocliAlignedHelp.apply(new CommandLine(main));
        commandLine.getHelpSectionMap().put(SECTION_STD_KBEANS_HEADING,
                help -> help.createHeading(JkAnsi.colorize(JkAnsi.Color.MAGENTA, "\nStandard KBeans\n")));
        commandLine.getHelpSectionMap().put(SECTION_STD_KBEANS_DETAILS,
                help -> help.createTextTable(stdKBeans).toString());
        List<String> keys = new ArrayList<>(commandLine.getHelpSectionKeys());
        int index = keys.indexOf(dev.jeka.core.tool.CommandLine.Model.UsageMessageSpec.SECTION_KEY_FOOTER_HEADING);
        keys.add(index, SECTION_STD_KBEANS_HEADING);
        keys.add(index + 1, SECTION_STD_KBEANS_DETAILS);
        commandLine.setHelpSectionKeys(keys);

        // Add section for other KBeans
        List<String> others = new LinkedList<>(kbeanResolution.allKbeanClassNames);
        List<String> stdKbeanClassNames = JkBeanDescription.STANDARD_KBEAN_CLASSES.stream()
                .map(Class::getName)
                .toList();
        others.removeAll(stdKbeanClassNames);
        others.remove(defaultKBeanClassName);
        if (!others.isEmpty()) {
            Map<String, Class<? extends KBean>> kbeanNameClassMap = beanNameClassMap(classLoader, others);
            Map<String, String> kbeans = new HashMap<>();
            for (Map.Entry<String, Class<? extends KBean>> entry : kbeanNameClassMap.entrySet()) {
                JkBeanDescription description = JkBeanDescription.of(entry.getValue(), false);
                kbeans.put(String.format("@|yellow %s:|@", entry.getKey()), description.synopsisHeader);
            }
            commandLine.getHelpSectionMap().put(SECTION_OTHER_KBEANS_HEADING,
                    help -> help.createHeading(JkAnsi.colorize(JkAnsi.Color.MAGENTA, "\nOther KBeans\n")));
            commandLine.getHelpSectionMap().put(SECTION_OTHER_KBEANS_DETAILS,
                    help -> help.createTextTable(kbeans).toString());
            index = keys.indexOf(dev.jeka.core.tool.CommandLine.Model.UsageMessageSpec.SECTION_KEY_FOOTER_HEADING);
            keys.add(index, SECTION_OTHER_KBEANS_HEADING);
            keys.add(index + 1, SECTION_OTHER_KBEANS_DETAILS);
            commandLine.setHelpSectionKeys(keys);
        }

        // Add Section for shortcut
        Map<String, String> shorthands = cmdShortHand(props);
        if (!shorthands.isEmpty()) {
            commandLine.getHelpSectionMap().put(SECTION_SHORTHANDS_HEADING,
                    help -> help.createHeading(JkAnsi.colorize(JkAnsi.Color.MAGENTA, "\nShorthands\n")));
            commandLine.getHelpSectionMap().put(SECTION_SHORTHANDS_DETAILS,
                    help -> help.createTextTable(shorthands).toString());
            index = keys.indexOf(dev.jeka.core.tool.CommandLine.Model.UsageMessageSpec.SECTION_KEY_FOOTER_HEADING);
            keys.add(index, SECTION_SHORTHANDS_HEADING);
            keys.add(index + 1, SECTION_SHORTHANDS_DETAILS);
            commandLine.setHelpSectionKeys(keys);
        }

        // Picocli markup, not ANSI codes: picocli would count them in the line width, and wrap the line inside one
        String msg = "@|magenta Execute|@ @|yellow jeka <kbean>: --doc|@ (as @|italic jeka docker: --doc|@)"
                + " to get details on specific KBean.";
        String pluginMsg = "@|magenta Execute|@ @|yellow jeka --doc-plugins|@"
                + " to list official plugins (coverage, Sonar, Spring Boot, Kotlin...).";
        String llmsMsg = "@|magenta AI agents:|@ run @|yellow jeka --llms|@"
                + " for a complete guide to JeKa, offline and matching this version.";
        main.usageMessage()
                .footer("", msg, pluginMsg, llmsMsg);

        return commandLine;

    }

    static CommandLine kbeanHelp(  // non-private for testing
            JkBeanDescription beanDescription) {

        CommandLine.Model.CommandSpec main = PicocliCommands.fromKBeanDesc(beanDescription);

        // Configure Usage
        main.usageMessage().synopsisHeading("");
        List<String> synopsis = new LinkedList<>();
        String kbeanClassName = beanDescription.kbeanClass.getName();
        String shortName = KBean.name(kbeanClassName);
        synopsis.add(String.format("@|magenta KBean|@ @|yellow %s:|@ %s",
                    KBean.name(shortName), beanDescription.kbeanClass.getName()));
        synopsis.add("");

        // KBean description (class level JkDoc)
        if (!StringUtils.isBlank(beanDescription.synopsisHeader)) {
            String header = PicocliCommands.escapeVariables(beanDescription.synopsisHeader).trim();
            header = header.endsWith(".") ? header : header + ".";
            synopsis.add(header);
            List<String> descLines = Arrays.asList(
                    PicocliCommands.escapeVariables(beanDescription.synopsisDetail).split("\n"));
            synopsis.addAll(descLines);
        }

        // What init(), @JkPreInit and @JkPostInit methods do
        main.usageMessage().autoWidth(true);
        List<JkBeanDescription.InitEffect> effects = beanDescription.initEffects();
        if (!effects.isEmpty()) {
            synopsis.add("\n" + JkAnsi.colorize(JkAnsi.Color.MAGENTA, "On initialization")
                    + " (@" + shortName + "=on)");
            synopsis.addAll(initLines(effects, main.usageMessage().width()));
        }

        // Fields
        if (!beanDescription.beanFields.isEmpty()) {
            synopsis.add("\n" + JkAnsi.colorize(JkAnsi.Color.MAGENTA, "Fields"));
        }
        main.usageMessage()
                .customSynopsis(synopsis.toArray(new String[0]))
                .commandListHeading(JkAnsi.colorize(JkAnsi.Color.MAGENTA, "Methods") + "\n");
        return PicocliAlignedHelp.apply(new CommandLine(main).setUsageHelpAutoWidth(true));
    }

    // One block per KBean: its name, then the descriptions in a column of their own. The lines are wrapped here, as
    // picocli would continue them at the start of the line.
    private static List<String> initLines(List<JkBeanDescription.InitEffect> effects, int width) {
        int nameWidth = effects.stream()
                .mapToInt(effect -> effect.kbeanClass().getSimpleName().length())
                .filter(length -> length <= MAX_KBEAN_NAME_WIDTH)
                .max().orElse(0);
        String margin = " ".repeat(6);
        int descriptionWidth = Math.max(20, width - margin.length() - nameWidth - 3);
        List<String> result = new LinkedList<>();
        for (JkBeanDescription.InitEffect effect : effects) {
            String name = effect.kbeanClass().getSimpleName();
            List<String> lines = new LinkedList<>();
            effect.descriptions().forEach(description ->
                    description.lines().forEach(line -> lines.addAll(wrap(line, descriptionWidth))));

            // Picocli markup, not ANSI codes, which it would count in the line width
            String coloredName = "@|yellow " + name + "|@";
            if (lines.isEmpty() || name.length() > nameWidth) {  // too long for the column: alone on its line
                result.add(margin + coloredName);
            } else {
                result.add(margin + coloredName + " ".repeat(nameWidth - name.length() + 2)
                        + PicocliCommands.escapeVariables(lines.remove(0)));
            }
            lines.forEach(line -> result.add(line.isEmpty() ? ""
                    : margin + " ".repeat(nameWidth + 2) + PicocliCommands.escapeVariables(line)));
        }
        return result;
    }

    // Wraps a line on its spaces. The next lines keep its indentation, and align with the text of a list item.
    private static List<String> wrap(String line, int width) {
        String text = line.stripLeading();
        String indent = " ".repeat(line.length() - text.length());
        String nextIndent = text.startsWith("- ") ? indent + "  " : indent;
        List<String> result = new LinkedList<>();
        StringBuilder current = new StringBuilder(indent);
        for (String word : text.split(" ")) {
            if (!current.toString().isBlank() && current.length() + word.length() > width) {
                result.add(current.toString().stripTrailing());
                current = new StringBuilder(nextIndent);
            }
            current.append(word).append(" ");
        }
        result.add(current.toString().stripTrailing());
        return result;
    }

    private static JkBeanDescription kbeanDescription(JkPathSequence classpath,
                                                      List<String> kbeanClassNames,
                                                      String kbeanName,
                                                      JkRunbase runbase) {
        ClassLoader classLoader = helpClassLoader(classpath);
        String kbeanClassName = KBeanFormerNames.findClassName(kbeanClassNames, kbeanName, classLoader).orElse(null);
        if (kbeanClassName == null) {
            return null;
        }
        Class<? extends KBean> defaultKBeanClass = JkClassLoader.of(classLoader).load(kbeanClassName);
        return JkBeanDescription.ofWithDefaultValues(defaultKBeanClass, runbase);
    }


    private static Map<String, Class<? extends KBean>> beanNameClassMap(ClassLoader classLoader,
                                                                        List<String> kbeanClasses) {
        Map<String, Class<? extends KBean>> result = new LinkedHashMap<>();
        kbeanClasses.forEach(className -> {

            // A class being in the .jeka-work cache might no longer exist.
            try {
                Class<? extends KBean>clazz = JkClassLoader.of(classLoader).load(className);
                result.put(KBean.name(className), clazz);
            } catch (Exception e) {
                JkLog.warn("Class " + className + " could not be loaded.");
            }
        });
        return result;
    }

    private static CommandLine.Help.ColorScheme colorScheme() {
        return new CommandLine.Help.ColorScheme.Builder()
                .commands    (dev.jeka.core.tool.CommandLine.Help.Ansi.Style.fg_yellow)    // combine multiple styles
                .options     (dev.jeka.core.tool.CommandLine.Help.Ansi.Style.fg_yellow)                // yellow foreground color
                .parameters  (dev.jeka.core.tool.CommandLine.Help.Ansi.Style.fg_yellow)
                .optionParams(dev.jeka.core.tool.CommandLine.Help.Ansi.Style.italic)
                .errors      (dev.jeka.core.tool.CommandLine.Help.Ansi.Style.fg_red,
                                dev.jeka.core.tool.CommandLine.Help.Ansi.Style.bold)
                .stackTraces (dev.jeka.core.tool.CommandLine.Help.Ansi.Style.italic)
                .applySystemProperties() // optional: allow end users to customize
                .build();
    }

    private static Map<String, String> cmdShortHand(JkProperties props) {
        return props.getAllStartingWith(JkConstants.CMD_PREFIX_PROP, false).entrySet().stream()
                .filter(entry -> !entry.getKey().startsWith("_"))
                .collect(Collectors.toMap(entry -> String.format("@|yellow ::%s|@", entry.getKey()),
                        Map.Entry::getValue));
    }
}
