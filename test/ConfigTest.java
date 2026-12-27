import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ConfigTest {
    private final Map<String, String> env = new HashMap<>(Map.of(
            "INVENTORY_DB", ":memory:", "MQTT_HOST", "localhost",
            "MQTT_USERNAME", "test", "MQTT_PASSWORD", "test-only"));

    @ParameterizedTest
    @ValueSource(strings = {"INVENTORY_DB", "MQTT_HOST", "MQTT_USERNAME", "MQTT_PASSWORD"})
    void rejectsMissingOrBlankSettings(String key) {
        env.remove(key);
        assertTrue(assertThrows(IllegalArgumentException.class,
                () -> Config.fromEnvironment(env)).getMessage().contains(key));
        env.put(key, "  ");
        assertThrows(IllegalArgumentException.class, () -> Config.fromEnvironment(env));
    }

    @Test
    void portDefaultsTo1883AndCanBeOverridden() {
        assertEquals(1883, Config.fromEnvironment(env).mqttPort());
        env.put("MQTT_PORT", "18883");
        assertEquals(18883, Config.fromEnvironment(env).mqttPort());
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "65536", "invalid", ""})
    void rejectsInvalidPort(String port) {
        env.put("MQTT_PORT", port);
        assertThrows(IllegalArgumentException.class, () -> Config.fromEnvironment(env));
    }
}
