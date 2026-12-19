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

import dev.jeka.core.tool.CommandLine.Help;
import dev.jeka.core.tool.CommandLine.Help.Ansi.Text;
import dev.jeka.core.tool.CommandLine.Help.Column;
import dev.jeka.core.tool.CommandLine.Help.TextTable;
import dev.jeka.core.tool.CommandLine.Model.CommandSpec;
import dev.jeka.core.tool.CommandLine.Model.OptionSpec;
import dev.jeka.core.tool.CommandLine.Model.PositionalParamSpec;

import java.util.List;

/**
 * Help that lists all the names of an option in a single column, so that all options start at the same position.
 * <p>
 * Picocli puts a name of 2 characters (<code>-c</code>) in a short-name column and the others in a long-name column.
 * As JeKa has short names of 3 characters (<code>-cw</code>, <code>-cp</code>...), these options were shifted to the
 * right of the others.
 */
class PicocliAlignedHelp extends Help {

    // Space taken by a short name and its separator in front of the long names: "-c, "
    private static final int SHORT_NAME_WIDTH = 4;

    private static final int MARKER_COLUMN_WIDTH = 2;

    PicocliAlignedHelp(CommandSpec commandSpec, ColorScheme colorScheme) {
        super(commandSpec, colorScheme);
    }

    static CommandLine apply(CommandLine commandLine) {
        return commandLine.setHelpFactory(PicocliAlignedHelp::new);
    }

    @Override
    public Layout createDefaultLayout(List<OptionSpec> options, List<PositionalParamSpec> positionals,
                                      ColorScheme aColorScheme) {
        IOptionRenderer optionRenderer = mergedOptionRenderer();
        IParameterRenderer parameterRenderer = mergedParameterRenderer();
        int namesColumnWidth = namesColumnWidth(options, positionals, aColorScheme, optionRenderer, parameterRenderer);
        int descriptionWidth = commandSpec().usageMessage().width() - MARKER_COLUMN_WIDTH - namesColumnWidth;
        TextTable table = TextTable.forColumns(aColorScheme,
                new Column(MARKER_COLUMN_WIDTH, 0, Column.Overflow.TRUNCATE),   // required marker
                new Column(namesColumnWidth, 0, Column.Overflow.SPAN),        // "-c, --clean"
                new Column(descriptionWidth, 1, Column.Overflow.WRAP));       // " Delete ..."
        table.setAdjustLineBreaksForWideCJKCharacters(
                commandSpec().usageMessage().adjustLineBreaksForWideCJKCharacters());
        return new Layout(aColorScheme, table, optionRenderer, parameterRenderer);
    }

    private int namesColumnWidth(List<OptionSpec> options, List<PositionalParamSpec> positionals,
                                 ColorScheme aColorScheme, IOptionRenderer optionRenderer,
                                 IParameterRenderer parameterRenderer) {

        // Longer names span over the description, which starts on the next line
        int maxWidth = commandSpec().usageMessage().longOptionsMaxWidth() + SHORT_NAME_WIDTH + 1;
        int max = 0;
        for (OptionSpec option : options) {
            if (!option.hidden()) {
                max = maxNameLength(max, maxWidth, optionRenderer.render(option, parameterLabelRenderer(), aColorScheme));
            }
        }
        for (PositionalParamSpec positional : positionals) {
            if (!positional.hidden()) {
                max = maxNameLength(max, maxWidth,
                        parameterRenderer.render(positional, parameterLabelRenderer(), aColorScheme));
            }
        }
        return max + 2;
    }

    private static int maxNameLength(int max, int maxWidth, Text[][] rows) {
        int length = rows[0][1].plainString().length();
        return length < maxWidth ? Math.max(max, length) : max;
    }

    private IOptionRenderer mergedOptionRenderer() {
        IOptionRenderer defaultRenderer = createDefaultOptionRenderer();
        return (option, labelRenderer, scheme) -> merge(defaultRenderer.render(option, labelRenderer, scheme));
    }

    private IParameterRenderer mergedParameterRenderer() {
        IParameterRenderer defaultRenderer = createDefaultParameterRenderer();
        return (param, labelRenderer, scheme) -> merge(defaultRenderer.render(param, labelRenderer, scheme));
    }

    /*
     * Turns the 5 columns of picocli (marker, short name, separator, long names, description) into 3:
     * marker, all the names, description.
     */
    private static Text[][] merge(Text[][] rows) {
        Text[][] result = new Text[rows.length][];
        for (int i = 0; i < rows.length; i++) {
            Text[] row = rows[i];
            Text names = row[1].concat(row[2]);
            if (",".equals(row[2].plainString())) {
                names = names.concat(" ");
            }
            result[i] = new Text[] {row[0], names.concat(row[3]), row[4]};
        }
        return result;
    }

}
