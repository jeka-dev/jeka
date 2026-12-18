/*
 * Copyright 2014-2025  the original author or authors.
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

package dev.jeka.core.tool.builtins.setup;

import dev.jeka.core.api.file.JkPathFile;
import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.internal.system.Prompt;
import dev.jeka.core.internal.utils.PathUtils;
import dev.jeka.core.internal.utils.StringUtils;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.StringReader;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.LinkedList;
import java.util.List;
import java.util.Properties;

/**
 * Edits a properties file in place, preserving its comments and layout.
 */
class PropFile {

    final Path path;

    PropFile(Path path) {
        this.path = path;
    }



    private void insertBeforeFirst(String prefix, String lineToInsert) {
        List<String> lines = new LinkedList<>(PathUtils.readAllLines(path));
        int lastMatchingIndex = -1;
        int i=0;
        for (String line : lines) {
            if (line.startsWith(prefix)) {
                lastMatchingIndex = i;
            }
            i++;
        }

        // No such prefix found
        if (lastMatchingIndex == -1) {
            lines.add(""); // cleaner
            lines.add(lineToInsert);

        } else {

            // track line-breaks (\)
            for (int index=lastMatchingIndex; index < lines.size(); index++) {
                String line = lines.get(index);
                if (line.trim().endsWith("\\")) {
                    lastMatchingIndex++;
                } else {
                    break;
                }
            }
            if (lastMatchingIndex + 1 > lines.size() ) {
                lines.add(lineToInsert);
            } else {
                lines.add(lastMatchingIndex + 1, lineToInsert);
            }
        }
        JkPathFile.of(path).write(String.join( "\n",lines));
    }

    void insertProp(String propKey, String propValue) {
        Properties properties = PathUtils.readPropertyFile(path);
        boolean update = false;
        if (properties.containsKey(propKey)) {
            update = true;
            String existingValue = properties.getProperty(propKey);
            JkLog.warn("Property %s=%s already exists in %s.", propKey, existingValue, path.getFileName());
            String answer =
                    Prompt.ask("Do you want to update ? [y/N]");
            if (!"y".equalsIgnoreCase(answer)) {
                JkLog.info("Property %s not updated.", propKey);
                return;
            }
        }
        String line = propKey + "=" + propValue;
        if (update) {
            replaceProp(propKey, propValue);
        } else if (propKey.contains(".")) {
            String prefix = StringUtils.substringBeforeLast(propKey, ".");
            insertBeforeFirst(prefix, line);
        } else {
            JkPathFile.of(path).write("\n" + line, StandardOpenOption.APPEND);
        }
        JkLog.info("Property %s=%s %s.", propKey, propValue, update ? "updated" : "added");
    }

    void replaceProp(String propKey, String propRawValue) {
        String content = JkPathFile.of(path).readAsString();
        String newContent = updateProperty(content, propKey, propRawValue);
        JkPathFile.of(path).write(newContent, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING);
    }

    // non-private for testing
    static String updateProperty(String propertiesContent, String key, String newValue) {
        List<String> lines = new ArrayList<>();
        boolean propertyUpdated = false;
        boolean isMultiline = false;
        StringBuilder multilineProperty = new StringBuilder();
        String multilineKey = null;

        try (BufferedReader reader = new BufferedReader(new StringReader(propertiesContent))) {
            String line;

            while ((line = reader.readLine()) != null) {
                String trimmedLine = line.trim();

                // Handle multiline declarations
                if (isMultiline) {
                    multilineProperty.append(trimmedLine);
                    if (!trimmedLine.endsWith("\\")) {
                        isMultiline = false;
                        propertyUpdated |= addProperty(lines, multilineKey, multilineProperty.toString(), key,
                                newValue, propertyUpdated);
                        multilineProperty.setLength(0); // Clear buffer
                    }
                    continue;
                } else if (trimmedLine.endsWith("\\")) {
                    isMultiline = true;
                    multilineProperty.setLength(0); // Start a new multiline property
                    multilineProperty.append(line);
                    multilineKey = trimmedLine.split("=", 2)[0].trim();
                    continue;
                }

                // Handle single-line properties
                // Only the first declaration gets the new value: the others are removed.
                if (trimmedLine.startsWith(key + "=")) {
                    if (!propertyUpdated) {
                        lines.add(key + "=" + newValue);
                    }
                    propertyUpdated = true;
                } else {
                    lines.add(line);
                }
            }
        } catch (IOException e) {
            throw new RuntimeException(e);
        }

        // If the property wasn't found, add it at the end
        if (!propertyUpdated) {
            lines.add(key + "=" + newValue);
        }

        // Rebuild the content with preserved formatting and order
        return String.join("\n", lines) + "\n";
    }

    // Adds the property, replaced by the new value if it has the specified key, or dropped if that key was already
    // replaced. Returns true if it has the key.
    private static boolean addProperty(List<String> lines, String propertyKey, String property, String key,
                                       String newValue, boolean alreadyReplaced) {
        if (propertyKey.equals(key)) {
            if (!alreadyReplaced) {
                lines.add(key + "=" + newValue);
            }
            return true;
        }
        lines.add(property);
        return false;
    }

    @Override
    public String toString() {
        return path.toString();
    }
}
