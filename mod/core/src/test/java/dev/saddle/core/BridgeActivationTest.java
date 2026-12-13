package dev.saddle.core;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;
import java.util.Properties;
import org.junit.jupiter.api.Test;

final class BridgeActivationTest {
    @Test
    void disabledByDefault() {
        assertFalse(BridgeActivation.isEnabled(new Properties(), Map.of()));
    }

    @Test
    void enabledBySystemProperty() {
        Properties props = new Properties();
        props.setProperty(BridgeActivation.PROPERTY_KEY, "true");
        assertTrue(BridgeActivation.isEnabled(props, Map.of()));
    }

    @Test
    void enabledByEnvironmentVariable() {
        assertTrue(BridgeActivation.isEnabled(new Properties(), Map.of(BridgeActivation.ENV_KEY, "TRUE")));
    }

    @Test
    void ignoresNonTrueValues() {
        Properties props = new Properties();
        props.setProperty(BridgeActivation.PROPERTY_KEY, "1");
        assertFalse(BridgeActivation.isEnabled(props, Map.of(BridgeActivation.ENV_KEY, "false")));
    }
}
