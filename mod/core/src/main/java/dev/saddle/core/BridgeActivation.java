package dev.saddle.core;

import java.util.Map;
import java.util.Objects;
import java.util.Properties;

/**
 * Opt-in activation guard so Saddle stays disabled by default on production servers.
 * Requires -Dsaddle.enabled=true or SADDLE_ENABLED=true.
 */
public final class BridgeActivation {
    public static final String PROPERTY_KEY = "saddle.enabled";
    public static final String ENV_KEY = "SADDLE_ENABLED";

    private BridgeActivation() {
    }

    public static boolean isEnabled() {
        return isEnabled(System.getProperties(), System.getenv());
    }

    public static boolean isEnabled(Properties properties, Map<String, String> environment) {
        Objects.requireNonNull(properties, "properties");
        Objects.requireNonNull(environment, "environment");
        return isTrueFlag(properties.getProperty(PROPERTY_KEY))
            || isTrueFlag(environment.get(ENV_KEY));
    }

    private static boolean isTrueFlag(String value) {
        return value != null && "true".equalsIgnoreCase(value.trim());
    }
}
