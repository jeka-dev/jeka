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

package dev.jeka.core.api.system;

import dev.jeka.core.api.text.JkColumnText;
import dev.jeka.core.api.utils.JkUtilsIterable;
import dev.jeka.core.api.utils.JkUtilsPath;
import dev.jeka.core.api.utils.JkUtilsString;
import dev.jeka.core.api.utils.JkUtilsSystem;

import java.io.*;
import java.net.MalformedURLException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.*;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * A set of name-value pairs. Names and values are typed as <code>String</code>.<p>
 *
 * This object provides interpolation and fallback features.
 * <p>
 *     Part of the value can be expressed by referencing the name of another property. For example, if we have
 *     <pre>
 *         foo=bar
 *         foo2=${foo}${foo}
 *     </pre>
 *     then <code>foo2=barbar</code>
 *
 * <p>
 *     <code>JkProperties</code> objects can be combined to form a chain of resolution using a fallback mechanism.
 */
public final class JkProperties {

    /**
     * A predicate used to determine if a given string is a sensitive key.
     * A sensitive key is determined by its ending, which could be "password", "secret", "token", "pwd",
     * "passphrase", "secret-key", "private-key", "signing-key" or "sign-key".
     * The comparison ignores case and the '-', '_' and '.' separators.
     */
    public static final Predicate<String> SENSITIVE_KEY_PATTERN = key -> {
        String normalized = key.toLowerCase().replace("-", "").replace("_", "").replace(".", "");
        return normalized.endsWith("password")
                || normalized.endsWith("secret")
                || normalized.endsWith("token")
                || normalized.endsWith("pwd")
                || normalized.endsWith("passphrase")
                || normalized.endsWith("secretkey")
                || normalized.endsWith("privatekey")
                || normalized.endsWith("signingkey")
                || normalized.endsWith("signkey");
    };

    /**
     * Environment variables exposed as JkProperties.<p>
     * Each environment variable is exposed with 2 names : <ul>
     *     <li>Its original name as it is known by the OS (e.g MY_ENV_VAR)</li>
     *     <li>Its dot-lowercase name counterpart (e.g. my.env.var)</li>
     * </ul>
     */
    public static final JkProperties ENVIRONMENT_VARIABLES = ofEnvironmentVariables();

    private static final String ENV_VARS_NAME = "Environment Variables";

    private static final String SYS_PROPS_NAME = "System Properties";

    public static final JkProperties EMPTY = JkProperties.ofMap("", Collections.emptyMap());

    private final String source;

    private final Map<String, String> props;

    private final JkProperties fallback;

    private JkProperties(String source, Map<String, String> props, JkProperties fallback) {
        this.source = source;
        this.props = props;
        this.fallback = fallback;
    }

    public static JkProperties ofMap(String sourceName, Map<String, String> props) {
        return new JkProperties(sourceName, Collections.unmodifiableMap(new HashMap<>(props)), null);
    }

    public static JkProperties ofProperties(Properties properties) {
        Map<String, String> map = new HashMap<>();
        properties.forEach((key, value) ->
                map.put(key.toString(), value.toString())
        );
        return JkProperties.ofMap(map);
    }

    public static JkProperties load(Supplier<InputStream> inputStreamSupplier) {
        try (InputStream is = inputStreamSupplier.get()) {
            return load(is);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public static JkProperties load(InputStream inputStream) {
        Properties properties = new Properties();
        try {
            properties.load(inputStream);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return ofProperties(properties);
    }

    public static JkProperties loadFromUrl(String url) {
        try (InputStream is = new URL(url).openStream()){
            return load(is);
        } catch (MalformedURLException e) {
            throw new IllegalArgumentException("Invalid URL: " + url, e);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public static JkProperties ofMap(Map<String, String> props) {
        return ofMap("map", props);
    }

    public static JkProperties ofSysPropsThenEnv() {
        return ofSystemProperties().withFallback(ENVIRONMENT_VARIABLES);
    }

    /**
     * Returns an instance of JkProperties from system properties and environment variables,
     * with fallback to global.properties if they exist.
     */
    public static JkProperties ofStandardProperties() {
        Path globalPropsFile = JkLocator.getGlobalPropertiesFile();
        if (Files.exists(globalPropsFile)) {
            return ofSysPropsThenEnv().withFallback(ofFile(globalPropsFile));
        }
        return ofSysPropsThenEnv();
    }

    /**
     * Returns an instance of JkProperties by loading properties from the specified file.
     */
    public static JkProperties ofFile(Path propertyFile) {
        Properties properties = new Properties();
        try (InputStream is = new FileInputStream(propertyFile.toFile())) {
            properties.load(is);
            Path workingDir = Paths.get("").toAbsolutePath();
            String source = propertyFile.toString();
            if (propertyFile.isAbsolute() && propertyFile.startsWith(workingDir)) {
                source = workingDir.relativize(propertyFile).toString();
            }
            return ofMap(source, JkUtilsIterable.propertiesToMap(properties));
        } catch (FileNotFoundException e) {
            throw new IllegalArgumentException(propertyFile + " not found");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Returns a JkProperties instance from this one plus the specified fallback.
     */
    public JkProperties withFallback(JkProperties fallback) {
        if (fallback == null || fallback == EMPTY) {
            return this;
        }
        if (this.fallback == null) {
            return new JkProperties(this.source, this.props, fallback);
        }
        return new JkProperties(this.source, this.props, this.fallback.withFallback(fallback));
    }

    /**
     * Creates a new {@code JkProperties} instance containing only the properties
     * with keys that start with the specified prefix. The prefix is removed
     * from the keys in the resulting properties.
     *
     * @param prefix the prefix to filter the properties by; only properties
     *               with keys starting with this prefix will be included
     * @return a new {@code JkProperties} instance with filtered properties
     *         based on the specified prefix
     */
    public JkProperties sub(String prefix) {
        Map<String, String> subProps = this.getAllStartingWith(prefix, false);
        return new JkProperties(this.source, subProps, null);

    }

    /**
     * Returns the value associated with the specified property name or <code>null</code> if no value has been
     * specified for this name.
     * <p>
     * See <a href="https://google.github.io/styleguide/shellguide.html#s7.3-constants-and-environment-variable-names">Environment variable conventions</a>
     */
    public String get(String propertyName) {
        return get(propertyName, new LinkedHashSet<>());
    }

    // 'resolving' contains the properties being interpolated, to detect cycles
    private String get(String propertyName, Set<String> resolving) {
        String rawValue = getRawValue(propertyName);
        if (rawValue == null) {
            return null;
        }
        if (!resolving.add(propertyName)) {
            throw new IllegalArgumentException(String.format("Property '%s' references itself: %s.", propertyName,
                    String.join(" -> ", resolving) + " -> " + propertyName));
        }
        String result = interpolate(propertyName, rawValue, resolving);
        resolving.remove(propertyName);
        return result;
    }

    /**
     * Retrieves the value associated with the specified property name, returning the value
     * if non-blank, or null if the value is blank or not specified.
     *
     * @param propertyName the name of the property to retrieve
     * @return the value associated with the specified property name if non-blank, or null otherwise
     */
    public String getNonBlank(String propertyName) {
        String value  = get(propertyName);
        return JkUtilsString.isBlank(value) ? null : value;
    }

    /**
     * Retrieves the value associated with the specified property name, trims it, and
     * returns it if non-blank. If the value is blank or not specified, returns null.
     *
     * @param propertyName the name of the property to retrieve
     * @return the trimmed property value if it is non-blank, or null otherwise
     */
    public String getTrimmedNonBlank(String propertyName) {
        String value = get(propertyName);
        return JkUtilsString.isBlank(value) ? null : value;
    }

    /**
     * Returns the value associated with the specified property name or the defaultValue if no value has been
     * specified for this name.
     */
    public String get(String propertyName, String defaultValue) {
        return Optional.ofNullable(get(propertyName)).orElse(defaultValue);
    }

    /**
     * Checks if the given property name exists in the properties.
     */
    public boolean containsKey(String propName) {
        if (this == ENVIRONMENT_VARIABLES) {
            String envValue = System.getenv(propNameToEnvVarName(propName));
            if (envValue != null) {
                return true;
            }
        }
        boolean result = props.containsKey(propName);
        if (result) {
            return result;
        }
        if (fallback != null) {
            return fallback.containsKey(propName);
        }
        return false;
    }



    private String getRawValue(String propName) {
        if (this == ENVIRONMENT_VARIABLES) {
            String envValue = System.getenv(propNameToEnvVarName(propName));
            if (envValue != null) {
                return envValue;
            }
        }
        String result =  props.get(propName);
        if (result != null) {
            return result;
        }
        if (fallback != null) {
            return fallback.getRawValue(propName);
        }
        return null;
    }

    private static JkProperties ofEnvironmentVariables() {
        // On Windows, env var names are case-insensitive: 'PATH' must find 'Path'. withFallback() copies this
        // instance, so the System.getenv() lookups guarded by 'this == ENVIRONMENT_VARIABLES' can't be relied on.
        Map<String, String> props = JkUtilsSystem.IS_WINDOWS
                ? new TreeMap<>(String.CASE_INSENSITIVE_ORDER)
                : new HashMap<>();
        for (String varName : System.getenv().keySet() ) {
            String value = System.getenv(varName);
            props.put(varName, value);
            props.put(envVarNameToPropName(varName), value);
        }
        return new JkProperties(ENV_VARS_NAME, Collections.unmodifiableMap(props), null);
    }

    // The system properties are likely to change during the run, so we cannot cache it.
    private static JkProperties ofSystemProperties() {
        Map<String, String> props = new HashMap<>();
        for (String propName : System.getProperties().stringPropertyNames() ) {
            props.put(propName, System.getProperty(propName));
        }
        return new JkProperties(SYS_PROPS_NAME, Collections.unmodifiableMap(props), null);
    }

    private String interpolate(String propertyName, String string, Set<String> resolving) {
        return JkUtilsString.interpolate(string, token -> {
            String value = get(token, resolving);
            if (value == null) {
                throw new IllegalArgumentException(String.format(
                        "Property '%s' references '${%s}' which is not defined.", propertyName, token));
            }
            return value;
        });
    }

    private static String envVarNameToPropName(String value) {
        return value.toLowerCase().replace('_', '.');
    }

    private static String propNameToEnvVarName(String propName) {
        return propName.toUpperCase().replace('.', '_').replace('-', '_');
    }

    public Map<String,String> getAll() {
        return getAllStartingWith("", true);
    }

    public Map<String,String> getAllStartingWith(String prefix, boolean keepPrefix) {
        Map<String, String> result = new HashMap<>();
        for (String key : find(prefix)) {
            String resultKey = keepPrefix ? key : JkUtilsString.substringAfterFirst(key, prefix);
            result.put(resultKey, get(key));
        }
        return result;
    }

    /**
     * Returns all keys with the specified prefix. If prefix is <code>null</code> or empty,
     * then returns all keys.
     */
    public Set<String> find(String prefix) {
        Set<String> result = new HashSet<>();
        if (prefix == null || prefix.isEmpty()) {
            result = new LinkedHashSet<>(props.keySet());
        } else {
            result.addAll(props.keySet().stream()
                    .filter(name -> name.startsWith(prefix))
                    .collect(Collectors.toSet())
            );
        }
        if (fallback != null) {
            result.addAll(fallback.find(prefix));
        }
        return result;
    }

    /**
     * Returns the source of the properties, it can be a file, system-properties or a simple map
     */
    public String getSource() {
        return source;
    }

    @Override
    public String toString() {
        StringBuilder result = new StringBuilder();
        result.append("== ").append(source).append(" ==").append("\n");
        props.forEach( (key, val) -> result.append("  ").append(key).append("=").append(val).append("\n"));
        if (fallback != null) {
            result.append(fallback);
        }
        return result.toString();
    }

    /**
     * Converts the properties to a formatted column text representation.
     *
     * @param keyMaxLength The maximum length of the key column.
     * @param valueMaxLength The maximum length of the value column.
     * @param canTruncate Flag indicating whether the values can be truncated if they exceed the maximum length.
     */
    public JkColumnText toColumnText(int keyMaxLength, int valueMaxLength, boolean canTruncate) {
        Set<String> keys = find("");
        JkProperties systemLess = systemLess();
        if (systemLess == null) {
            return JkColumnText.ofSingle(valueMaxLength, valueMaxLength);
        }
        JkColumnText columnsText = JkColumnText
                .ofSingle(1, keyMaxLength)
                .addColumn(1, valueMaxLength)
                .addColumn(5, 60);
        for (String key : keys) {
            if (systemLess.get(key) == null) {
                continue;
            }
            String value = get(key);
            if (SENSITIVE_KEY_PATTERN.test(key)) {
                value = "***";
            }
            String source = getSourceDefining(key).source;
            if (source.endsWith("global.properties")) {
                source = "global.properties";
            } else {
                Path sourcePath = Paths.get(source);
                if (sourcePath.isAbsolute()) {
                    Path relPath = JkUtilsPath.relativizeIfPossible(Paths.get(".").toAbsolutePath(), sourcePath);
                    source = relPath.toString();
                }

            }
            if (canTruncate && value != null && value.length() > valueMaxLength) {
                value = JkUtilsString.ellipse(value, valueMaxLength-3);
            }
            if (canTruncate && key.length() > keyMaxLength) {
                key = JkUtilsString.ellipse(key, keyMaxLength-3);
            }
            columnsText.add(key, value, source);
        }
        return columnsText;
    }

    private JkProperties getSourceDefining(String key) {
        if (this.props.containsKey(key)) {
            return this;
        }
        if (this.fallback != null) {
            return fallback.getSourceDefining(key);
        }
        return null;
    }

    private JkProperties systemLess() {
        if (this.isSystem()) {
            return fallback == null ? null : fallback.systemLess();
        }
        return fallback == null ? this : new JkProperties(source, props, fallback.systemLess());
    }

    private boolean isSystem() {
        return SYS_PROPS_NAME == source || ENV_VARS_NAME == source;  // source is set using constant
    }
}
