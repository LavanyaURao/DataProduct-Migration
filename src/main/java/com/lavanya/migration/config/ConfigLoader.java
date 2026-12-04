package com.lavanya.migration.config;

import java.io.FileInputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Properties;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class ConfigLoader {

    private static final Pattern ENV_VAR_PATTERN = Pattern.compile("\\$\\{([^}:]+)(?::([^}]*))?}");
    private static final Properties properties = new Properties();

    public static void load(String configFile) {
        properties.clear();
        try (FileInputStream input = new FileInputStream(configFile)) {
            properties.load(input);
        } catch (IOException e) {
            throw new RuntimeException("Unable to load config file: " + configFile, e);
        }
    }

    public static void loadFromProperties(Properties source) {
        properties.clear();
        properties.putAll(source);
    }

    public static void reset() {
        properties.clear();
    }

    public static String getProperty(String key) {
        return getProperty(key, null);
    }

    public static String getProperty(String key, String defaultValue) {
        String raw = properties.getProperty(key);
        if (raw == null) {
            return defaultValue;
        }
        String resolved = resolvePlaceholders(raw.trim(), System::getenv);
        return resolved.isEmpty() && defaultValue != null ? defaultValue : resolved;
    }

    public static String getRequiredProperty(String key) {
        String value = getProperty(key);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("Missing required configuration property: '" + key + "'");
        }
        return value;
    }

    public static int getInt(String key, int defaultValue) {
        String value = getProperty(key);
        if (value == null || value.isBlank()) {
            return defaultValue;
        }
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(
                    "Invalid integer value for property '" + key + "': " + value, e);
        }
    }

    public static boolean getBoolean(String key, boolean defaultValue) {
        String value = getProperty(key);
        if (value == null || value.isBlank()) {
            return defaultValue;
        }
        return Boolean.parseBoolean(value.trim());
    }

    public static List<String> getList(String key) {
        String value = getProperty(key);
        if (value == null || value.isBlank()) {
            return Collections.emptyList();
        }
        return Arrays.stream(value.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toList();
    }

    /**
     * Resolves ${ENV_VAR} and ${ENV_VAR:default} placeholders using the supplied lookup function.
     */
    public static String resolvePlaceholders(String input, Function<String, String> envLookup) {
        if (input == null || !input.contains("${")) {
            return input;
        }
        Matcher matcher = ENV_VAR_PATTERN.matcher(input);
        StringBuilder result = new StringBuilder();
        while (matcher.find()) {
            String varName = matcher.group(1);
            String fallback = matcher.group(2);
            String envValue = envLookup.apply(varName);
            String replacement;
            if (envValue != null) {
                replacement = envValue;
            } else if (fallback != null) {
                replacement = fallback;
            } else {
                replacement = "";
            }
            matcher.appendReplacement(result, Matcher.quoteReplacement(replacement));
        }
        matcher.appendTail(result);
        return result.toString();
    }
}