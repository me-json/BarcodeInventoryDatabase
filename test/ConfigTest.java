import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ConfigTest {
    private final Map<String, String> env = new HashMap<>(Map.of(
            "DB_URL", "jdbc:sqlite::memory:", "MQTT_MODE", "external", "MQTT_HOST", "localhost",
            "MQTT_USERNAME", "test", "MQTT_PASSWORD", "test-only"));

    @ParameterizedTest
    @ValueSource(strings = {"DB_URL", "MQTT_HOST", "MQTT_USERNAME", "MQTT_PASSWORD"})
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

    @ParameterizedTest
    @ValueSource(strings = {"inventory.db", "jdbc:sqlite:", "jdbc:mysql://localhost/db", "jdbc:postgresql:"})
    void rejectsInvalidDatabaseSettings(String url) {
        env.put("DB_URL", url);
        assertThrows(IllegalArgumentException.class, () -> Config.fromEnvironment(env));
    }

    @Test
    void readsPostgresCredentialsWithoutPrintingThem() {
        env.put("DB_URL", "jdbc:postgresql://localhost/inventory");
        env.put("DB_USERNAME", "inventory");
        env.put("DB_PASSWORD", "sample-password");
        Config config = Config.fromEnvironment(env);
        assertEquals("inventory", config.dbUsername());
        assertEquals("sample-password", config.dbPassword());
        assertFalse(config.toString().contains(config.dbPassword()));
    }

    @Test
    void defaultsAndSinglePrefixOverride() {
        assertEquals(new Config.Prefixes("I", "C"), Config.fromEnvironment(env).prefixes());
        env.put("ITEM_PREFIX", "SKU");
        assertEquals(new Config.Prefixes("SKU", "C"), Config.fromEnvironment(env).prefixes());
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "  ", "C", "CA", " SKU", "S\tK"})
    void rejectsInvalidItemPrefix(String prefix) {
        env.put("ITEM_PREFIX", prefix);
        assertThrows(IllegalArgumentException.class, () -> Config.fromEnvironment(env));
    }

    @Test
    void rejectsContainerStartingWithItemPrefix() {
        env.put("CONTAINER_PREFIX", "ITEM");
        assertThrows(IllegalArgumentException.class, () -> Config.fromEnvironment(env));
    }

    @Test
    void logLevelDefaultsToInfoAndRejectsUnknownLevels() {
        assertEquals("INFO", Config.logLevel(env));
        env.put("LOG_LEVEL", "debug");
        assertEquals("DEBUG", Config.logLevel(env));
        env.put("LOG_LEVEL", "verbose");
        assertThrows(IllegalArgumentException.class, () -> Config.logLevel(env));
    }
}
