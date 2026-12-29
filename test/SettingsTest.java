import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class SettingsTest {
    @TempDir Path dir;
    private Map<String,String> fixture(String yaml) throws Exception {
        var path = dir.resolve("waterfront.yaml");
        Files.writeString(path,"database: {url: 'jdbc:sqlite:/data/test.db'}\n"+yaml);
        return Map.of("WATERFRONT_CONFIG",path.toString(),"KEY","example-only",
                "DB_URL","jdbc:sqlite:wrong.db","HTTP_PORT","1234","MQTT_USERNAME","stale");
    }

    @Test void publishedExample() {
        var settings = Settings.load(Map.of("WATERFRONT_CONFIG","waterfront.example.yaml",
                "MQTT_SCANNER_PASSWORD","example-only"),false);
        var config = Config.fromEnvironment(settings.values());
        assertEquals(Config.Mode.EMBEDDED,config.mode());
        assertEquals(Map.of("scanner","example-only"),config.brokerUsers());
        assertEquals("WFSCAN",config.topic());
        assertNotNull(settings.analytics());
        assertNull(InputConfig.fromEnvironment(settings.values()).httpPort());
        assertFalse(settings.toString().contains("example-only"));
    }

    @Test void accountsAndInputs() throws Exception {
        var settings = Settings.load(fixture("""
                mqtt:
                  mode: embedded
                  users:
                    garage: {password_env: KEY}
                    office: {password_env: KEY}
                http:
                  enabled: true
                  tokens:
                    packing: {token_env: KEY}
                serial: {enabled: true, port: COM2, baud: 115200}
                barcode: {item_prefix: SKU, container_prefix: BOX}
                dashboard: {enabled: true, logo: /config/logo.jpg}
                logging: {level: DEBUG}
                """),false);
        var env = settings.values();
        var cfg = Config.fromEnvironment(env);
        assertEquals(Set.of("garage","office"),cfg.brokerUsers().keySet());
        assertEquals("BOX",cfg.prefixes().container());
        assertEquals("DEBUG",Config.logLevel(env));
        assertEquals("/config/logo.jpg",env.get("DASHBOARD_LOGO"));
        var inputs = InputConfig.fromEnvironment(env);
        assertEquals(8080,inputs.httpPort());
        assertEquals("example-only",inputs.tokens().get("packing"));
        assertEquals("COM2",inputs.serialPort());
        assertEquals(115200,inputs.baud());
    }

    @Test void databaseOnlySkipsScannerSecrets() throws Exception {
        var env = fixture("mqtt: {mode: embedded, users: {user: {password_env: MISSING}}}");
        assertEquals(Map.of("DB_URL","jdbc:sqlite:/data/test.db"), Settings.load(env,true).values());
        assertThrows(IllegalArgumentException.class,()->Settings.load(env,false));
    }

    @Test void externalSubscriberAndPostgres() throws Exception {
        var env = fixture("");
        Files.writeString(Path.of(env.get("WATERFRONT_CONFIG")),"""
                database: {url: 'jdbc:postgresql://db/inventory', username: inventory, password_env: KEY}
                mqtt: {mode: external, host: broker, username: client, password_env: KEY, topic: 'scan/+'}
                """);
        var cfg = Config.fromEnvironment(Settings.load(env,false).values());
        assertEquals("inventory",cfg.dbUsername());
        assertEquals("example-only",cfg.dbPassword());
        assertEquals("broker",cfg.mqttHost());
        assertEquals("client",cfg.mqttUsername());
        assertEquals("scan/+",cfg.topic());
    }

    @Test void rejectInvalidSettingsWithoutLeakingValues() throws Exception {
        for (String bad : List.of("mqtt: {mode: invalid}", "dashboard: {enabled: true, port: 65536}",
                "mqtt: {mode: disabled, mode: embedded}", "mqtt: {mode: embedded, users: {}}",
                "scanners: {}", "mqtt: {mode: embedded, users: {x: {password: plain-secret}}}",
                "http: {enabled: true, tokens: []}", "mqtt: [plain-secret")) {
            var env = fixture(bad);
            var error = assertThrows(IllegalArgumentException.class,()->Settings.load(env,false),bad);
            assertFalse(error.toString().contains("plain-secret"));
        }
        assertThrows(IllegalArgumentException.class,()->Settings.load(Map.of("WATERFRONT_CONFIG","missing.yaml"),true));
    }

    @Test void explicitFileIsAuthoritativeAndAnalyticsIsOptional() throws Exception {
        var settings = Settings.load(fixture("analytics: {enabled: true, container_groups: invalid}"),false);
        assertNull(settings.analytics());
        assertEquals(Config.Mode.DISABLED,Config.fromEnvironment(settings.values()).mode());
        assertNull(InputConfig.fromEnvironment(settings.values()).httpPort());
        var old = Map.of("DB_URL","jdbc:sqlite:legacy.db");
        assertEquals(old,Settings.load(old,false).values());
    }
}
