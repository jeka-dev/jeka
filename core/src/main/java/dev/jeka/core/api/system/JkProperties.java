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
import dev.jeka.core.internal.utils.IterableUtils;
import dev.jeka.core.internal.utils.PathUtils;
import dev.jeka.core.internal.utils.StringUtils;
import dev.jeka.core.internal.utils.SystemUtils;

import java.io.*;
import java.net.MalformedURLException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.*;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * A set of name-value pairs. Names and values are typed as <code>String</code>.<p>
 *
 * This object provides interpolation and fallback features.
 * <p>
 *     Part of a value can reference another property by its name. For example, with
 *     <pre>
 *         foo=bar
 *         foo2=${foo}${foo}
 *     </pre>
 *     then <code>foo2=barbar</code>
 *
 * <p>
 *     A reference can hold a default value, used when the property is not defined: <code>${foo:none}</code>, or
 *     <code>${foo:}</code> for an empty one.
 *
 * <p>
 *     <code>JkProperties</code> objects can be chained: a property not found in one is looked up in its fallback.
 */
public final class JkProperties {

    /**
     * Tells if a property name is sensitive, so that its value must not be displayed.
     * A name is sensitive if it ends with "password", "secret", "token", "pwd",
     * "passphrase", "secret-key", "private-key", "signing-key", "sign-key" or "authorization".
     * The comparison ignores case and the '-', '_' and '.' separators.
     * The HTTP headers of repositories (<code>jeka.repos.[name].headers.[header]</code>) are sensitive too, as
     * they usually carry credentials.
     */
    public static final Predicate<String> SENSITIVE_KEY_PATTERN = key -> {
        if (isRepoHeaderKey(key.toLowerCase())) {
            return true;
        }
        String normalized = key.toLowerCase().replace("-", "").replace("_", "").replace(".", "");
        return normalized.endsWith("password")
                || normalized.endsWith("secret")
                || normalized.endsWith("token")
                || normalized.endsWith("pwd")
                || normalized.endsWith("passphrase")
                || normalized.endsWith("secretkey")
                || normalized.endsWith("privatekey")
                || normalized.endsWith("signingkey")
                || normalized.endsWith("signkey")
                || normalized.endsWith("authorization");
    };

    // jeka.repos.[name].headers.[header], with a non-empty name and header
    private static boolean isRepoHeaderKey(String key) {
        String prefix = "jeka.repos.";
        String headers = ".headers.";
        if (!key.startsWith(prefix)) {
            return false;
        }
        int index = key.indexOf(headers, prefix.length() + 1);
        return index >= 0 && index + headers.length() < key.length();
    }

    private static final JkProperties ENVIRONMENT_VARIABLES = loadEnvironmentVariables();

    private static final String ENV_VARS_NAME = "Environment Variables";

    private static final String SYS_PROPS_NAME = "System Properties";

    private static final JkProperties EMPTY = JkProperties.ofMap("", Collections.emptyMap());

    /**
     * Returns properties holding no value.
     */
    public static JkProperties of() {
        return EMPTY;
    }

    /**
     * Returns the environment variables exposed as JkProperties.<p>
     * Each environment variable is exposed with 2 names: <ul>
     *     <li>its original name, as known by the OS (e.g. MY_ENV_VAR)</li>
     *     <li>its lower-case, dot-separated counterpart (e.g. my.env.var)</li>
     * </ul>
     */
    public static JkProperties ofEnvironmentVariables() {
        return ENVIRONMENT_VARIABLES;
    }

    private final String source;

    private final Map<String, String> props;

    private final JkProperties fallback;

    private JkProperties(String source, Map<String, String> props, JkProperties fallback) {
        this.source = source;
        this.props = props;
        this.fallback = fallback;
    }

    /**
     * Creates properties from the specified map.
     *
     * @param sourceName the name of the source of the properties, as displayed to the user.
     */
    public static JkProperties ofMap(String sourceName, Map<String, String> props) {
        return new JkProperties(sourceName, Collections.unmodifiableMap(new HashMap<>(props)), null);
    }

    /**
     * Creates properties from the specified {@link Properties}.
     */
    public static JkProperties ofProperties(Properties properties) {
        Map<String, String> map = new HashMap<>();
        properties.forEach((key, value) ->
                map.put(key.toString(), value.toString())
        );
        return JkProperties.ofMap(map);
    }

    /**
     * Loads properties, in the {@link Properties} format, from the stream given by the specified supplier.
     * The stream is closed afterward.
     */
    public static JkProperties ofInputStream(Supplier<InputStream> inputStreamSupplier) {
        try (InputStream is = inputStreamSupplier.get()) {
            return ofInputStream(is);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Loads properties, in the {@link Properties} format, from the specified stream. The stream is not closed.
     */
    public static JkProperties ofInputStream(InputStream inputStream) {
        Properties properties = new Properties();
        try {
            properties.load(inputStream);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return ofProperties(properties);
    }

    /**
     * Loads properties, in the {@link Properties} format, from the specified URL.
     *
     * @throws IllegalArgumentException if the URL is malformed.
     */
    public static JkProperties ofUrl(String url) {
        try (InputStream is = new URL(url).openStream()){
            return ofInputStream(is);
        } catch (MalformedURLException e) {
            throw new IllegalArgumentException("Invalid URL: " + url, e);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Creates properties from the specified map.
     */
    public static JkProperties ofMap(Map<String, String> props) {
        return ofMap("map", props);
    }

    /**
     * Returns the system properties, falling back to the environment variables.
     */
    public static JkProperties ofSysPropsThenEnv() {
        return ofSystemProperties().withFallback(ENVIRONMENT_VARIABLES);
    }

    /**
     * Returns the system properties, falling back to the environment variables, then to the
     * <i>global.properties</i> file of the JeKa user home, if it exists.
     */
    public static JkProperties ofStandardProperties() {
        Path globalPropsFile = JkLocator.getGlobalPropertiesFile();
        if (Files.exists(globalPropsFile)) {
            return ofSysPropsThenEnv().withFallback(ofFile(globalPropsFile));
        }
        return ofSysPropsThenEnv();
    }

    /**
     * Loads properties from the specified file, in the {@link Properties} format.
     *
     * @throws IllegalArgumentException if the file does not exist.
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
            return ofMap(source, IterableUtils.propertiesToMap(properties));
        } catch (FileNotFoundException e) {
            throw new IllegalArgumentException(propertyFile + " not found");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Returns a copy of these properties, with the specified properties appended at the end of the fallback
     * chain.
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
     * Returns the properties whose name starts with the specified prefix, including those of the fallbacks,
     * with the prefix removed from their name. Values are interpolated.
     */
    public JkProperties sub(String prefix) {
        Map<String, String> subProps = this.getAllStartingWith(prefix, false);
        return new JkProperties(this.source, subProps, null);

    }

    /**
     * Returns the value of the specified property, interpolated, or <code>null</code> if it is not defined.
     * For the environment variables, a property name such as <code>my.prop</code> also finds the
     * <code>MY_PROP</code> variable.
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
     * Same as {@link #get(String)}, but returns <code>null</code> if the value is blank.
     */
    public String getNonBlank(String propertyName) {
        String value  = get(propertyName);
        return StringUtils.isBlank(value) ? null : value;
    }

    /**
     * Same as {@link #getNonBlank(String)}. Despite its name, the value is not trimmed.
     */
    public String getTrimmedNonBlank(String propertyName) {
        String value = get(propertyName);
        return value == null || value.trim().isEmpty() ? null : value.trim();


    }

    /**
     * Returns the value of the specified property, interpolated, or the default value if it is not defined.
     */
    public String get(String propertyName, String defaultValue) {
        return Optional.ofNullable(get(propertyName)).orElse(defaultValue);
    }

    /**
     * Returns <code>true</code> if the specified property is defined, in these properties or their fallbacks.
     */
    public boolean containsKey(String propName) {
        if (isEnvironment()) {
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
        if (isEnvironment()) {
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

    private static JkProperties loadEnvironmentVariables() {
        // On Windows, env var names are case-insensitive: 'PATH' must find 'Path' in this map too.
        Map<String, String> props = SystemUtils.IS_WINDOWS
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
        return StringUtils.interpolate(string, token -> {
            String value = get(token, resolving);
            int separator = token.indexOf(':');
            if (value == null && separator > 0) {   // ${name:default}
                String defaultValue = token.substring(separator + 1);
                if (defaultValue.contains("${")) {
                    throw new IllegalArgumentException(String.format("Property '%s' has a reference in the default "
                            + "value of '${%s}': only a plain text is supported.", propertyName,
                            token.substring(0, separator)));
                }
                value = get(token.substring(0, separator), resolving);
                return value == null ? defaultValue : value;
            }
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

    /**
     * Returns all the properties, including those of the fallbacks, with interpolated values.
     */
    public Map<String,String> getAll() {
        return getAllStartingWith("", true);
    }

    /**
     * Returns the properties whose name starts with the specified prefix, including those of the fallbacks,
     * with interpolated values.
     *
     * @param keepPrefix whether the returned names keep the prefix.
     */
    public Map<String,String> getAllStartingWith(String prefix, boolean keepPrefix) {
        Map<String, String> result = new HashMap<>();
        for (String key : find(prefix)) {
            String resultKey = keepPrefix ? key : StringUtils.substringAfterFirst(key, prefix);
            result.put(resultKey, get(key));
        }
        return result;
    }

    /**
     * Returns the names of the properties starting with the specified prefix, including those of the fallbacks.
     * If the prefix is <code>null</code> or empty, returns all the names.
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
     * Returns the name of the source of these properties: a file path, system properties, environment
     * variables or a map.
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
     * Returns the properties, except system properties and environment variables, as a 3-column text: name,
     * value and source. Values of sensitive properties are masked.
     *
     * @param keyMaxLength The maximum length of the name column.
     * @param valueMaxLength The maximum length of the value column.
     * @param canTruncate Whether names and values longer than their maximum length are truncated.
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
            // Not get(): it would interpolate without the environment and fail on '${X}' references to it
            if (!systemLess.containsKey(key)) {
                continue;
            }
            String value;
            try {
                value = get(key);
                if (SENSITIVE_KEY_PATTERN.test(key)) {
                    value = "***";
                }
            } catch (IllegalArgumentException e) {
                // A lazy value ('global.properties') may reference an undefined property: show it, keep listing
                value = unresolvedDisplay(e.getMessage());
            }
            String definingSource = displayedSource(sourceToDisplay(key, systemLess).source);
            if (canTruncate && value != null && value.length() > valueMaxLength) {
                value = StringUtils.ellipse(value, valueMaxLength-3);
            }
            if (canTruncate && key.length() > keyMaxLength) {
                key = ellipseMiddle(key, keyMaxLength-3);
            }
            columnsText.add(key, value, definingSource);
        }
        return columnsText;
    }

    // Names the undefined reference (not a secret: a variable name), or tells the reference cycle
    static String unresolvedDisplay(String message) {
        Matcher matcher = UNDEFINED_REFERENCE.matcher(message == null ? "" : message);
        if (matcher.find()) {
            return "(undefined: " + matcher.group(1) + ")";
        }
        return "(unresolved)";
    }

    private static final Pattern UNDEFINED_REFERENCE = Pattern.compile("references '(\\$\\{[^}]*})' which is not defined");

    // Keeps the end of a long key, which tells it apart (e.g. jeka.repos.publish.headers.Authorization)
    static String ellipseMiddle(String key, int max) {
        if (key.length() <= max || max < 7) {
            return key;
        }
        int head = (max - 3) / 3;
        int tail = max - 3 - head;
        return key.substring(0, head) + "..." + key.substring(key.length() - tail);
    }

    private static String displayedSource(String source) {
        if (source.endsWith("global.properties")) {
            return "global.properties";
        }
        Path sourcePath = Paths.get(source);
        if (sourcePath.isAbsolute()) {
            return PathUtils.relativizeIfPossible(Paths.get(".").toAbsolutePath(), sourcePath).toString();
        }
        return source;
    }

    // JeKa copies some values of the files and the environment into the system properties at startup (e.g.
    // jeka.dep.updatePolicy): a system property holding the same value as the other sources comes from them
    private JkProperties sourceToDisplay(String key, JkProperties systemLess) {
        JkProperties defining = getSourceDefining(key);
        if (!defining.isSystem()) {
            return defining;
        }
        JkProperties lower = systemLess.getSourceDefining(key);
        if (lower == null) {
            return defining;
        }
        try {
            return Objects.equals(defining.getRawValue(key), systemLess.get(key)) ? lower : defining;
        } catch (IllegalArgumentException e) {
            return defining;
        }
    }

    private JkProperties getSourceDefining(String key) {
        // As getRawValue: 'MY_DASH_KEY' defines 'my-dash.key' and 'my.dash-key' too
        if (isEnvironment() && System.getenv(propNameToEnvVarName(key)) != null) {
            return this;
        }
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

    // Also true for the copies of ENVIRONMENT_VARIABLES made by withFallback()
    private boolean isEnvironment() {
        return ENV_VARS_NAME.equals(source);
    }

    private boolean isSystem() {
        return SYS_PROPS_NAME.equals(source) || ENV_VARS_NAME.equals(source);
    }
}
