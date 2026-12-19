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

import dev.jeka.core.api.system.JkProperties;
import dev.jeka.core.tool.CommandLine.Help.Visibility;
import dev.jeka.core.tool.CommandLine.Model.CommandSpec;
import dev.jeka.core.tool.CommandLine.Model.OptionSpec;

import java.util.List;
import java.util.Objects;

/**
 * Builds picocli command specifications for the main command and for KBeans.
 */
class PicocliCommands {

    private PicocliCommands() {
        // Not meant to be instantiated
    }

    static CommandLine mainCommandLine() {
        PicocliMainCommand mainCommand = new PicocliMainCommand();
        CommandSpec mainCommandSpec = CommandSpec.forAnnotatedObject(mainCommand);
        return PicocliAlignedHelp.apply(new CommandLine(mainCommandSpec));
    }

    static CommandSpec fromKBeanDesc(JkBeanDescription beanDesc) {
        return fromKBeanDesc(beanDesc, null);
    }

    static CommandSpec fromKBeanDesc(JkBeanDescription beanDesc, List<String> fieldArgs) {
        CommandSpec spec = CommandSpec.create();
        final List<JkBeanDescription.BeanField> beanFields;
        if (fieldArgs == null) {
            beanFields = beanDesc.beanFields;
        } else {
            beanFields = BeanUtils.enhanceWithMultiValues(beanDesc.beanFields, fieldArgs);
        }
        beanFields.forEach(beanField -> spec.addOption(optionSpec(beanField, beanDesc.includeDefaultValues)));
        beanDesc.beanMethods.forEach(beanMethod -> {
            spec.addSubcommand(beanMethod.name, fromKBeanMethod(beanMethod));
        });
        return spec;
    }

    /**
     * The options of the fields only, to inject the property values in a KBean: the methods, that the command line
     * may invoke, are not needed there.
     */
    static CommandSpec optionsOfKBeanDesc(JkBeanDescription beanDesc, List<String> fieldArgs) {
        CommandSpec spec = CommandSpec.create();
        BeanUtils.enhanceWithMultiValues(beanDesc.beanFields, fieldArgs)
                .forEach(beanField -> spec.addOption(optionSpec(beanField, beanDesc.includeDefaultValues)));
        return spec;
    }

    private static OptionSpec optionSpec(JkBeanDescription.BeanField beanField, boolean includeDefaultValues) {

        // No 'Default: _NULL_' line for a field without default: its description tells what applies, if any
        Visibility showDefault = includeDefaultValues && beanField.defaultValue != null ?
                Visibility.ALWAYS : Visibility.NEVER;

        String defaultValue = beanField.defaultValue == null  ? CommandLine.Option.NULL_VALUE
                : Objects.toString(beanField.defaultValue);

        // Default values are only included for display (--doc): hide secrets, as --inspect does
        if (includeDefaultValues && beanField.defaultValue != null
                && JkProperties.SENSITIVE_KEY_PATTERN.test(beanField.name)) {
            defaultValue = "***";
        }

        String customDefaultDesc = "";
        if (beanField.injectedPropertyName != null ) {
            showDefault = Visibility.NEVER;
            String initialDefaultValue = defaultValue;
            defaultValue ="${" + beanField.injectedPropertyName + ":-" + defaultValue + "}";
            String fallback = beanField.defaultValue == null ? "" : ":-" + initialDefaultValue;
            customDefaultDesc = "\n  Default: {" + beanField.injectedPropertyName + fallback + "}";
        }

        String acceptedValues = beanField.type.isEnum() ?
                " [${COMPLETION-CANDIDATES}]" : "";
        String[] descriptions = (description(beanField) + acceptedValues + customDefaultDesc).split("\n");
        return OptionSpec.builder(beanField.name)
                .description(descriptions)
                .type(beanField.type)
                .showDefaultValue(showDefault)
                .hideParamSyntax(false)
                .defaultValue(defaultValue)
                .paramLabel("<" + beanField.type.getSimpleName() + ">")
                .build();
    }

    // The description of the field, ending with a dot
    private static String description(JkBeanDescription.BeanField beanField) {
        String description = beanField.description == null ?
                "No description." : escapeVariables(beanField.description);
        description = description.trim();
        return description.endsWith(".") ? description : description + ".";
    }

    private static CommandSpec fromKBeanMethod(JkBeanDescription.BeanMethod beanMethod) {
        CommandSpec spec = CommandSpec.create();
        spec.subcommandsRepeatable(true);
        String description = beanMethod.description == null ? "No Description"
                : escapeVariables(beanMethod.description);
        description = description.endsWith(".") ? description : description + ".";
        spec.usageMessage().header(description);
        return spec;
    }

    // Picocli interpolates '${...}' in texts: unknown variables would be displayed as 'null'
    static String escapeVariables(String text) {
        return text == null ? null : text.replace("${", "$${");
    }

}
