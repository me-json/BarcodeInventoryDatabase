import org.eclipse.paho.client.mqttv3.*;
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class MqttTest {
    @Test
    void parsesScannerFormats() {
        assertEquals("I001", MqttBarcodeListener.barcode("{\"msg\": \"I001\"}"));
        assertEquals("I001", MqttBarcodeListener.barcode("\"I001\""));
        assertEquals("I001", MqttBarcodeListener.barcode(" I001\r\n"));
    }

    @Test
    void decodesWithoutClassifying() {
        assertEquals("12345", MqttBarcodeListener.barcode("12345"));
        assertEquals("X001", MqttBarcodeListener.barcode("{\"msg\":\"X001\"}"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "{", "{}", "{\"msg\":5}", "{\"msg\":null}", "[1]", "  "})
    void ignoresBadPayloads(String payload) {
        assertNull(MqttBarcodeListener.barcode(payload));
    }

    @Test
    void noMqttSettingsMeansNoListener() {
        assertEquals(Config.Mode.DISABLED, Config.fromEnvironment(Map.of("DB_URL", "jdbc:sqlite::memory:")).mode());
    }

    private MqttClient client(int port, String id, String username, String password) throws MqttException {
        var client = new MqttClient("tcp://127.0.0.1:" + port, id, new MemoryPersistence());
        var options = new MqttConnectOptions();
        options.setConnectionTimeout(4);
        options.setUserName(username);
        options.setPassword(password.toCharArray());
        try {
            client.connect(options);
            return client;
        } catch (MqttException e) {
            client.close(true);
            throw e;
        }
    }

    @Test
    void brokerUsesActualPublisherIds() throws Exception {
        var users = Config.fromEnvironment(Map.of("DB_URL", "jdbc:sqlite::memory:", "MQTT_MODE", "embedded",
                "MQTT_USERNAME_A", "first", "MQTT_PASSWORD_A", "one",
                "MQTT_USERNAME_B", "second", "MQTT_PASSWORD_B", "two")).brokerUsers();
        var config = new Config("jdbc:sqlite::memory:", null, null, "127.0.0.1", 0,
                null, null, Config.Mode.EMBEDDED, "scan", users, Config.Prefixes.DEFAULT);
        var events = new LinkedBlockingQueue<ScanEvent>();
        try (var db = Database.connect(config)) {
            Database.initialize(db);
            var processor = new BarcodeProcessor(db, config.prefixes()) {
                @Override public Result process(ScanEvent event) {
                    Result result = super.process(event);
                    events.add(event);
                    return result;
                }
            };
            try (var broker = new InventoryBroker(config, new MqttBarcodeListener(processor))) {
                assertThrows(MqttException.class, () -> client(broker.port(), "bad", "first", "wrong"));
                String[][] scans = {{"a","first","one","C01"}, {"b","first","one","C02"},
                        {"a","first","one","I01"}, {"b","first","one","I02"}, {"c","second","two","C03"}};
                for (String[] scan : scans) {
                    try (var publisher = client(broker.port(), scan[0], scan[1], scan[2])) {
                        try {
                            publisher.publish("scan", scan[3].getBytes(StandardCharsets.UTF_8), 1, false);
                            ScanEvent event = events.poll(5, TimeUnit.SECONDS);
                            assertNotNull(event);
                            assertEquals(scan[0], event.scannerId());
                        } finally {
                            publisher.disconnect();
                        }
                    }
                }
                try (var stmt = db.createStatement();
                     var rs = stmt.executeQuery("SELECT container_barcode FROM inventory ORDER BY item_barcode")) {
                    assertTrue(rs.next());
                    assertEquals("C01", rs.getString(1));
                    assertTrue(rs.next());
                    assertEquals("C02", rs.getString(1));
                }
            }
        }
    }
}
