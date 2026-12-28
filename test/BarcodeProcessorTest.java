import org.junit.jupiter.api.*;
import java.sql.*;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class BarcodeProcessorTest {
    private Connection db;
    private String schema;
    @org.junit.jupiter.api.io.TempDir java.nio.file.Path directory;
    private BarcodeProcessor scanner;

    @BeforeEach
    void start() throws SQLException {
        db = Database.connect(databaseConfig());
        if (db.getMetaData().getDatabaseProductName().equals("PostgreSQL")) {

            try (var statement = db.createStatement()) {
                String name = "test_" + java.util.UUID.randomUUID().toString().replace("-", "");
                statement.execute("CREATE SCHEMA " + name);
                schema = name;
                statement.execute("SET search_path TO " + schema);
            }
        }
        Database.initialize(db);
        scanner = new BarcodeProcessor(db, Config.Prefixes.DEFAULT);
    }

    Config databaseConfig() {
        return new Config("jdbc:sqlite:" + directory.resolve("inventory.db"), null, null, "localhost", 1883, "test", "test", Config.Mode.EXTERNAL, "#", java.util.Map.of(), Config.Prefixes.DEFAULT);
    }

    @AfterEach
    void close() throws SQLException {
        if (db == null) return;
        try (Connection connection = db) {
            if (schema != null) {
                try (var statement = connection.createStatement()) {
                    statement.execute("DROP SCHEMA " + schema + " CASCADE");
                }
            }
        }
    }

    private void assertInventory(Map<String, String> expected) throws SQLException {
        try (Statement statement = db.createStatement();
             ResultSet rows = statement.executeQuery("SELECT item_barcode, container_barcode FROM inventory")) {
            Map<String, String> actual = new HashMap<>();
            int count = 0;
            while (rows.next()) {
                actual.put(rows.getString(1), rows.getString(2));
                count++;
            }
            assertEquals(expected.size(), count);
            assertEquals(expected, actual);
        }
    }

    @Test
    void itemBeforeContainerIsIgnored() throws SQLException {
        scan("I001");
        assertInventory(Map.of());
    }

    @Test
    void containerStaysSelectedForMultipleItems() throws SQLException {
        scan("C001");
        assertInventory(Map.of());
        scan("I001");
        scan("I002");
        assertInventory(Map.of("I001", "C001", "I002", "C001"));
    }

    @Test
    void repeatedScanDoesNotDuplicateItem() throws SQLException {
        scan("C001");
        scan("I001");
        scan("I001");
        assertInventory(Map.of("I001", "C001"));
    }

    @Test
    void reassignmentMovesOnlyTheRescannedItem() throws SQLException {
        scan("C001");
        scan("I001");
        scan("I002");
        scan("C002");
        scan("I001");
        assertInventory(Map.of("I001", "C002", "I002", "C001"));
    }

    @Test
    void invalidScansPreserveSelection() throws SQLException {
        scan("C001");
        scan("X001");
        scan("12345");
        scan("C" + "0".repeat(50));
        scan("I" + "0".repeat(50));
        scan("C0\n01");
        scan("I0\t01");
        scan("");
        scan(null);
        scan("  ");
        assertInventory(Map.of());
        scan("I001");
        assertInventory(Map.of("I001", "C001"));
    }

    @Test
    void repeatingSchemaInitializationPreservesInventory() throws SQLException {
        scan("C001");
        scan("I001");
        Database.initialize(db);
        assertInventory(Map.of("I001", "C001"));
    }

    @Test
    void mqttUsesSharedClassificationForSoldContainer() throws SQLException {
        var listener = new MqttBarcodeListener(scanner);
        listener.receive("garage", "CSOLD");
        listener.receive("garage", "12345");
        String item = "I" + "0".repeat(49);
        listener.receive("garage", item);
        assertInventory(Map.of(item, "CSOLD"));
    }

    @Test
    void configuredPrefixesReplaceDefaultsAndPreserveFullCodes() throws SQLException {
        var config = Config.fromEnvironment(Map.of("DB_URL", "jdbc:sqlite::memory:",
                "ITEM_PREFIX", "SKU", "CONTAINER_PREFIX", "BIN"));
        var listener = new MqttBarcodeListener(new BarcodeProcessor(db, config.prefixes()));
        listener.receive("station", "BIN001");
        listener.receive("station", "C002");
        listener.receive("station", "I003");
        listener.receive("station", "sku004");
        listener.receive("station", "{\"msg\":\"SKU005\"}");
        assertInventory(Map.of("SKU005", "BIN001"));
    }

    private void scan(String barcode) {
        scan("garage", barcode);
    }

    private void scan(String id, String barcode) {
        scanner.process(new ScanEvent(id, barcode, java.time.Instant.now()));
    }

    @Test
    void independentSelectionsSurviveInterleavedScans() throws SQLException {
        scan("garage", "C001");
        scan("office", "I000");
        scan("office", "C002");
        scan("garage", "I001");
        scan("office", "I002");
        assertInventory(Map.of("I001", "C001", "I002", "C002"));
    }
    @Test
    void recordsRecognizedScansOnly() throws Exception {
        scan("X001");
        scan("I001");
        scan("C001");
        scan("I001");
        scan("I001");
        scan("CSOLD");
        scan("I001");
        Database.initialize(db);
        try (var stmt = db.createStatement();
             var rows = stmt.executeQuery("SELECT * FROM scan_history ORDER BY event_id")) {
            String[][] expected = {
                    {"NO_CONTAINER", null, null}, {"SELECTED", null, "C001"},
                    {"ASSIGNED", null, "C001"}, {"CONFIRMED", "C001", "C001"},
                    {"SELECTED", null, "CSOLD"}, {"MOVED", "C001", "CSOLD"}
            };
            for (String[] row : expected) {
                org.junit.jupiter.api.Assertions.assertTrue(rows.next());
                assertEquals(row[0], rows.getString("action"));
                assertEquals(row[1], rows.getString("previous_container"));
                assertEquals(row[2], rows.getString("new_container"));
                assertEquals("garage", rows.getString("scanner_id"));
                assertEquals("MQTT", rows.getString("transport"));
                java.time.Instant.parse(rows.getString("scanned_at"));
            }
            org.junit.jupiter.api.Assertions.assertFalse(rows.next());
        }
    }

    @Test
    void historyFailureRollsBackAssignmentAndSelection() throws SQLException {
        scan("C001");
        scan("I001");
        scan("C002");
        try (var stmt = db.createStatement()) {
            stmt.execute("DROP TABLE scan_history");
        }
        for (String code : new String[]{"I001", "I002", "C003"}) {
            assertEquals(BarcodeProcessor.Result.WRITE_FAILED,
                    scanner.process(new ScanEvent("garage", code, java.time.Instant.now())));
        }
        assertInventory(Map.of("I001", "C001"));
        Database.initialize(db);
        scan("I001");
        assertInventory(Map.of("I001", "C002"));
        try (var stmt = db.createStatement(); var row = stmt.executeQuery("SELECT * FROM scan_history")) {
            org.junit.jupiter.api.Assertions.assertTrue(row.next());
            assertEquals("C001", row.getString("previous_container"));
            assertEquals("MOVED", row.getString("action"));
            org.junit.jupiter.api.Assertions.assertFalse(row.next());
        }
    }

    @Test
    void competingWritersPreserveTheChain() throws Exception {
        try (var other = Database.connect(databaseConfig())) {
            if (schema != null) {
                try (var statement = other.createStatement()) {
                    statement.execute("SET search_path TO " + schema);
                }
            }
            var second = new BarcodeProcessor(other, Config.Prefixes.DEFAULT);
            scan("C001");
            second.process(new ScanEvent("office", "C002", java.time.Instant.now()));
            var pool = java.util.concurrent.Executors.newFixedThreadPool(2);
            try {
                for (int i = 0; i < 2; i++) {
                    var barrier = new java.util.concurrent.CyclicBarrier(2);
                    var a = pool.submit(() -> {
                        barrier.await();
                        return scanner.process(new ScanEvent("garage", "I001", java.time.Instant.now()));
                    });
                    var b = pool.submit(() -> {
                        barrier.await();
                        return second.process(new ScanEvent("office", "I001", java.time.Instant.now()));
                    });
                    assertEquals(BarcodeProcessor.Result.ASSIGNED, a.get(10, java.util.concurrent.TimeUnit.SECONDS));
                    assertEquals(BarcodeProcessor.Result.ASSIGNED, b.get(10, java.util.concurrent.TimeUnit.SECONDS));
                }
            } finally {
                pool.shutdownNow();
            }
            String previous = null;
            int count = 0;
            try (var stmt = db.createStatement();
                 var rows = stmt.executeQuery("SELECT * FROM scan_history WHERE barcode='I001' ORDER BY event_id")) {
                while (rows.next()) {
                    assertEquals(previous, rows.getString("previous_container"));
                    previous = rows.getString("new_container");
                    count++;
                }
            }
            assertEquals(4, count);
            assertInventory(Map.of("I001", previous));
        }
    }

    @Test
    void upgradePreservesLegacyAssignmentsAndStartsHistoryAtFirstNewScan() throws SQLException {
        try (var stmt = db.createStatement()) {
            stmt.execute("DROP TABLE scan_history");
            stmt.execute("DROP TABLE inventory");
            // Freeze the pre-history schema from cfc068b independently of current DDL.
            stmt.execute("""
                    CREATE TABLE inventory (
                        item_barcode VARCHAR(50) PRIMARY KEY,
                        container_barcode VARCHAR(50),
                        last_updated TIMESTAMP DEFAULT CURRENT_TIMESTAMP)
                    """);
            stmt.executeUpdate("INSERT INTO inventory VALUES ('I001','C001','2025-01-01 12:00:00')");
            Database.initialize(db);
            Database.initialize(db);
            assertInventory(Map.of("I001", "C001"));
            try (var row = stmt.executeQuery("SELECT last_updated FROM inventory")) {
                org.junit.jupiter.api.Assertions.assertTrue(row.next());
                assertEquals("2025-01-01 12:00:00", row.getString(1));
            }
            try (var rows = stmt.executeQuery("SELECT COUNT(*) FROM scan_history")) {
                org.junit.jupiter.api.Assertions.assertTrue(rows.next());
                assertEquals(0, rows.getInt(1));
            }
            scan("C002");
            scan("I001");
            assertInventory(Map.of("I001", "C002"));
            try (var rows = stmt.executeQuery("SELECT * FROM scan_history WHERE barcode='I001'")) {
                org.junit.jupiter.api.Assertions.assertTrue(rows.next());
                assertEquals("MOVED", rows.getString("action"));
                assertEquals("C001", rows.getString("previous_container"));
                assertEquals("C002", rows.getString("new_container"));
                org.junit.jupiter.api.Assertions.assertFalse(rows.next());
            }
        }
    }
}
