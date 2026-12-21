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

import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.api.system.JkProperties;
import dev.jeka.core.internal.utils.StringUtils;

import java.util.*;
import java.util.stream.Collectors;

import static dev.jeka.core.tool.JkConstants.*;

/**
 * The arguments of the <code>jeka</code> command line, with methods to filter, split and interpolate them.
 */
class CmdLineArgs {

    private static final List<String> NO_ANSI  = Arrays.asList("--no-ansi", "--no-ansi=true");

    private final String[] args;

    CmdLineArgs(String ...args) {
        this.args = args;
    }

    private CmdLineArgs(List<String> args) {
        this(args.toArray(new String[0]));
    }

    CmdLineArgs withoutShellArgs() {
        return new CmdLineArgs(filterShellArgs(args));
    }

    CmdLineArgs interpolated(JkProperties properties) {
        return new CmdLineArgs(interpolatedCommandLine(args, properties));
    }

    /**
     * Returns the options, with the values passed as separate arguments (as <code>DEBUG</code> in
     * <code>-ls DEBUG</code>).
     */
    CmdLineArgs withOptionsOnly() {
        return new CmdLineArgs(partition(true));
    }

    /**
     * Returns the arguments that are neither options nor option values.
     */
    CmdLineArgs withoutOptions() {
        return new CmdLineArgs(partition(false));
    }

    private List<String> partition(boolean options) {
        List<String> result = new LinkedList<>();
        boolean optionValue = false;  // true for the separate value of the previous option
        for (int i = 0; i < args.length; i++) {
            String arg = args[i];
            boolean isOption = arg.startsWith("-") && !optionValue;
            boolean inOptions = isOption || optionValue;
            if (inOptions == options) {
                result.add(arg);
            }
            optionValue = isOption && i + 1 < args.length && isSeparateOptionValue(arg, args[i + 1]);
        }
        return result;
    }

    // Values starting with '-' or ending with ':' are left to picocli, that reports the missing value.
    private static boolean isSeparateOptionValue(String option, String next) {
        if (next.startsWith("-") || isKbeanRef(next)) {
            return false;
        }
        if (OptionNames.VALUE_REQUIRED.contains(option)) {
            return true;
        }
        return OptionNames.VALUE_OPTIONAL_BOOLEAN.contains(option)
                && (next.equalsIgnoreCase("true") || next.equalsIgnoreCase("false"));
    }

    // Names of the PicocliMainCommand options taking a value, computed on first use
    private static final class OptionNames {

        static final Set<String> VALUE_REQUIRED = new HashSet<>();

        static final Set<String> VALUE_OPTIONAL_BOOLEAN = new HashSet<>();

        static {
            CommandLine.Model.CommandSpec.forAnnotatedObject(new PicocliMainCommand()).options().forEach(spec -> {
                if (spec.arity().min() > 0) {
                    VALUE_REQUIRED.addAll(Arrays.asList(spec.names()));
                } else if (spec.arity().max() > 0 && (spec.type() == Boolean.class || spec.type() == boolean.class)) {
                    VALUE_OPTIONAL_BOOLEAN.addAll(Arrays.asList(spec.names()));
                }
            });
        }
    }

    boolean isEmpty() {
        return args.length == 0;
    }

    boolean isUsageHelpRequested() {
        return args.length == 0 || containsJekaOption("--help", "-h");
    }

    boolean isVersionHelpRequested() {
        return containsJekaOption("--version", "-V");
    }

    // The args after '-p' belong to the program
    private boolean containsJekaOption(String... names) {
        List<String> nameList = Arrays.asList(names);
        for (String arg : args) {
            if (arg.equals("-p") || arg.equals("--program")) {
                return false;
            }
            if (nameList.contains(arg)) {
                return true;
            }
        }
        return false;
    }

    // 'jeka --llms [topic]' or 'jeka --llms-full': the guide for AI agents
    boolean isLlmsRequested() {
        return containsJekaOption("--llms", "--llms-full");
    }

    boolean isLlmsFullRequested() {
        return containsJekaOption("--llms-full");
    }

    // The topic following '--llms', or null
    String llmsTopic() {
        List<String> argList = Arrays.asList(args);
        int index = argList.indexOf("--llms");
        if (index < 0 || index + 1 >= args.length || args[index + 1].startsWith("-")) {
            return null;
        }
        return args[index + 1];
    }

    boolean isDocPluginsRequested() {
        return Arrays.asList(args).contains("--doc-plugins");
    }

    boolean isNoAnsi() {
        return Arrays.stream(args).anyMatch(NO_ANSI::contains);
    }

    /**
     * Returns the KBean name referenced by the first argument (as <code>project</code> for <code>project:</code>),
     * or an empty string if the first argument is not a KBean reference.
     */
    String findKbeanName() {
        if (args.length == 0 || args[0].isEmpty()
                || args[0].equals(KBEAN_CMD_SUFFIX) || !isKbeanRef(args[0])) {
            return "";
        }
        return args[0].substring(0, args[0].length() - 1);
    }

    /**
     * Returns the same arguments without the leading KBean reference, if any.
     */
    CmdLineArgs truncatedKBeanRef() {
        if (args.length == 0) {
            return this;
        }
        if (isKbeanRef(args[0])) {
            return new CmdLineArgs(Arrays.copyOfRange(args, 1, args.length));
        }
        return this;
    }

    List<CmdLineArgs> splitByKbeanContext() {
        List<CmdLineArgs> result = new LinkedList<>();
        List<String> currentArgs = new LinkedList<>();
        for (String arg : args) {
            if (isKbeanRef(arg) && !currentArgs.isEmpty()) {
                CmdLineArgs subArgs = new CmdLineArgs(currentArgs);
                result.add(subArgs);
                currentArgs.clear();
            }
            currentArgs.add(arg);
        }
        result.add(new CmdLineArgs(currentArgs));
        return result;
    }

    boolean containsAdminKBeans() {
        return splitByKbeanContext().stream()
                .map(CmdLineArgs::findKbeanName)
                .anyMatch(KBean.ADMIN_KBEAN_NAMES::contains);
    }

    private static boolean isKbeanRef(String arg) {
        return arg.endsWith(KBEAN_CMD_SUFFIX);
    }

    // non-private for testing
    static String[] filterShellArgs(String... originalArgs) {
        if (originalArgs.length == 0) {
            return originalArgs;
        }
        List<String> result = new LinkedList<>(Arrays.asList(originalArgs));
        String[] candidates = {"-r", "-ru", "-ur", "--remote"};
        for (String candidate : candidates) {
            int index = result.indexOf(candidate);
            if (index != -1) {
                removeRemoteOption(result, index);
                return result.toArray(new String[0]);
            }
        }
        return originalArgs;
    }

    // Removes the remote option at the specified index, and its remote location argument
    private static void removeRemoteOption(List<String> args, int index) {
        args.remove(index);
        if (index >= args.size()) {
            return;
        }
        String nextToken = args.get(index);

        // if there is a -u or --update between -r and remote location arg, we must add +1 offset
        boolean update = "-u".equals(nextToken) || "--update".equals(nextToken);
        int locationIndex = update ? index + 1 : index;
        if (locationIndex < args.size()) {
            args.remove(locationIndex);
        }
    }


    String[] get() {
        return args;
    }

    private static String[] interpolatedCommandLine(String[] original, JkProperties props) {

        List<String> effectiveCommandLineArgs = new LinkedList<>(Arrays.asList(original));

        // Add arguments contained in local.properties 'jeka.cmd._appendXXXX'
        List<String> appendedArgs = props.getAllStartingWith(CMD_APPEND_PROP, true).keySet().stream()
                .sorted()
                .map(props::get)
                .flatMap(value -> Arrays.stream(StringUtils.parseCommandline(value)))
                .collect(Collectors.toList());
        effectiveCommandLineArgs.addAll(appendedArgs);

        // Interpolate arguments passed as $key to respective value
        for (ListIterator<String> it = effectiveCommandLineArgs.listIterator(); it.hasNext(); ) {
            String word = it.next();
            if (word.startsWith(CMD_SUBSTITUTE_SYMBOL)) {
                String token = word.substring(CMD_SUBSTITUTE_SYMBOL.length());
                String propName = CMD_PREFIX_PROP + token;
                String presetValue = props.get(propName);
                if (presetValue != null) {
                    String[] replacingItems = StringUtils.parseCommandline(presetValue);
                    it.remove();
                    Arrays.stream(replacingItems).forEach(it::add);
                }
            }
        }
        JkLog.verbose("Effective command line : %s", effectiveCommandLineArgs);

        return effectiveCommandLineArgs.toArray(new String[0]);
    }

    String kbeanDoc(String docOption) {
        List<String> argList  = Arrays.asList(args);
        int docIndex = argList.indexOf(docOption);
        if (docIndex < 0) {
            return null;
        } else if (docIndex == 0) {
            return "";
        }
        String kbeanArg = argList.get(docIndex -1);
        if (!kbeanArg.endsWith(":")) {
            return "";
        }
        String prefix =  StringUtils.substringBeforeFirst(kbeanArg, ":");
        return prefix.isEmpty() ? "-default-" : prefix;
    }
}
