import org.junit.jupiter.api.*;
import java.sql.*;
import java.util.HashMap;
import java.util.List;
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
            stmt.execute("ALTER TABLE scan_history RENAME TO hidden_history");
        }
        for (String code : new String[]{"I001", "I002", "C003"}) {
            assertEquals(BarcodeProcessor.Result.WRITE_FAILED,
                    scanner.process(new ScanEvent("garage", code, java.time.Instant.now())));
        }
        assertInventory(Map.of("I001", "C001"));
        try (var stmt = db.createStatement()) {
            stmt.execute("ALTER TABLE hidden_history RENAME TO scan_history");
        }
        Database.initialize(db);
        scan("I001");
        assertInventory(Map.of("I001", "C002"));
        try (var stmt = db.createStatement(); var row = stmt.executeQuery("SELECT * FROM scan_history WHERE action='MOVED'")) {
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
            stmt.execute("DELETE FROM schema_migrations WHERE version=2");
            stmt.execute("DROP TABLE inventory");
            // Freeze the pre-history schema from cfc068b independently of current DDL.
            stmt.execute("""
                    CREATE TABLE inventory (
                        item_barcode VARCHAR(50) PRIMARY KEY,
                        container_barcode VARCHAR(50),
                        last_updated TIMESTAMP DEFAULT CURRENT_TIMESTAMP)
                    """);
            stmt.executeUpdate("INSERT INTO inventory VALUES ('I001','C001','2025-01-01 12:00:00')");
            assertEquals(Schema.State.OUTDATED, Schema.run(db, Schema.Operation.STATUS).state());
            org.junit.jupiter.api.Assertions.assertThrows(SQLException.class, () -> Database.initialize(db));
            assertEquals(Schema.State.CURRENT, Schema.run(db, Schema.Operation.MIGRATE).state());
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

    @Test
    void refusesUnversionedAndFutureDatabases() throws SQLException {
        try (var stmt = db.createStatement()) {
            stmt.execute("INSERT INTO schema_migrations(version,filename,checksum) VALUES(3,'future','unknown')");
            assertEquals(Schema.State.NEWER, Schema.run(db, Schema.Operation.MIGRATE).state());
            org.junit.jupiter.api.Assertions.assertThrows(SQLException.class, () -> Database.initialize(db));
            stmt.execute("DROP TABLE schema_migrations");
            assertEquals(Schema.State.UNVERSIONED, Schema.run(db, Schema.Operation.MIGRATE).state());
            org.junit.jupiter.api.Assertions.assertThrows(SQLException.class, () -> Database.initialize(db));
        }
    }

    @Test
    void rejectsDamagedLedgerAndSchemaDrift() throws SQLException {
        try (var stmt = db.createStatement()) {
            stmt.execute("ALTER TABLE inventory ADD COLUMN unexpected INTEGER");
            assertEquals(Schema.State.INVALID, Schema.run(db, Schema.Operation.STATUS).state());
            stmt.execute("UPDATE schema_migrations SET checksum='changed' WHERE version=1");
            assertEquals(0, Schema.run(db, Schema.Operation.MIGRATE).version());
        }
    }

    @Test
    void migrationFailureRollsBackDdlAndCanBeRetried() throws SQLException {
        try (var stmt = db.createStatement()) {
            stmt.execute("DROP TABLE scan_history");
            stmt.execute("DELETE FROM schema_migrations WHERE version=2");
            stmt.execute("CREATE INDEX scan_history_station ON inventory(container_barcode)");
            org.junit.jupiter.api.Assertions.assertThrows(SQLException.class,
                    () -> Schema.run(db, Schema.Operation.MIGRATE));
            assertEquals(Schema.State.OUTDATED, Schema.run(db, Schema.Operation.STATUS).state());
            stmt.execute("DROP INDEX scan_history_station");
            assertEquals(Schema.State.CURRENT, Schema.run(db, Schema.Operation.MIGRATE).state());
            assertEquals(Schema.State.CURRENT, Schema.run(db, Schema.Operation.MIGRATE).state());
        }
    }

    @Test
    void simultaneousMigratorsApplyEachVersionOnce() throws Exception {
        try (var stmt = db.createStatement(); var other = Database.connect(databaseConfig())) {
            stmt.execute("DROP TABLE scan_history");
            stmt.execute("DELETE FROM schema_migrations WHERE version=2");
            if (schema != null) {
                try (var setup = other.createStatement()) {
                    setup.execute("SET search_path TO " + schema);
                }
            }
            var barrier = new java.util.concurrent.CyclicBarrier(2);
            var pool = java.util.concurrent.Executors.newFixedThreadPool(2);
            try {
                var first = pool.submit(() -> {
                    barrier.await();
                    return Schema.run(db, Schema.Operation.MIGRATE);
                });
                var second = pool.submit(() -> {
                    barrier.await();
                    return Schema.run(other, Schema.Operation.MIGRATE);
                });
                assertEquals(Schema.State.CURRENT, first.get(15, java.util.concurrent.TimeUnit.SECONDS).state());
                assertEquals(Schema.State.CURRENT, second.get(15, java.util.concurrent.TimeUnit.SECONDS).state());
            } finally {
                pool.shutdownNow();
            }
            stmt.execute("DROP INDEX scan_history_station");
            assertEquals(Schema.State.INVALID, Schema.run(db, Schema.Operation.STATUS).state());
        }
    }
    @Test
    void dashboardReadsCommittedScansAndRejectsWrites() throws Exception {
        var cfg = databaseConfig();
        if (schema != null) {
            String url = cfg.dbUrl() + (cfg.dbUrl().contains("?") ? "&" : "?") + "currentSchema=" + schema;
            cfg = new Config(url, cfg.dbUsername(), cfg.dbPassword(), null, 0, null, null,
                    Config.Mode.DISABLED, null, Map.of(), Config.Prefixes.DEFAULT);
        }
        try (var web = new Dashboard(cfg,"127.0.0.1",0,null)) {
            var http = java.net.http.HttpClient.newHttpClient();
            String base = "http://127.0.0.1:" + web.port();
            class Client {
                java.net.http.HttpResponse<String> get(String path) throws Exception {
                    return http.send(java.net.http.HttpRequest.newBuilder(java.net.URI.create(base+path)).build(),
                            java.net.http.HttpResponse.BodyHandlers.ofString());
                }
                com.google.gson.JsonObject page(String path) throws Exception {
                    var response = get(path);
                    assertEquals(200,response.statusCode());
                    return com.google.gson.JsonParser.parseString(response.body()).getAsJsonObject();
                }
            }
            var client = new Client();
            assertEquals(200,client.get("/inventory?sku=93").statusCode());
            assertEquals(200,client.get("/reports.js").statusCode());
            assertEquals(0,client.page("/api/inventory").get("total").getAsInt());
            scan("C001"); scan("I093"); scan("I193"); scan("C002"); scan("I093"); scan("I093");
            var page = client.page("/api/inventory?q=93&limit=1&offset=1");
            assertEquals(2,page.get("total").getAsInt());
            assertEquals("I193",page.getAsJsonArray("rows").get(0).getAsJsonObject().get("item_barcode").getAsString());
            assertEquals(0,client.page("/api/inventory?q=%25").get("total").getAsInt());
            assertEquals(1,client.page("/api/history?barcode=I093&action=MOVED").get("total").getAsInt());
            assertEquals(3,com.google.gson.JsonParser.parseString(client.get("/api/history?barcode=I093&format=json").body()).getAsJsonArray().size());
            assertEquals(2,client.get("/api/inventory?container_barcode=C002&format=csv").body().lines().count());
            scan("C021"); scan("I000001"); scan("C022"); scan("I000021");
            var matches = client.page("/api/inventory?q=21");
            assertEquals(1,matches.get("total").getAsInt());
            assertEquals("I000021",matches.getAsJsonArray("rows").get(0).getAsJsonObject().get("item_barcode").getAsString());
            assertEquals(1,client.page("/api/inventory?container_barcode=%20c021%20").get("total").getAsInt());
            assertEquals(1,client.page("/api/inventory?q=c021").get("total").getAsInt());
            assertEquals(0,client.page("/api/inventory?q=21&container_barcode=c021").get("total").getAsInt());
            assertEquals(2,client.get("/api/inventory?q=21&format=csv").body().lines().count());
            scan("C121"); scan("I000002"); scan("C210"); scan("I000003");
            for (String query : List.of("21","021","c021","C021")) {
                String path = "/api/inventory?container_barcode=" + query;
                assertEquals(1,client.page(path).get("total").getAsInt());
                Assertions.assertTrue(client.get(path+"&format=csv").body().contains("\"I000001\",\"C021\""));
            }
            assertEquals(0,client.page("/api/inventory?q=21&container_barcode=21").get("total").getAsInt());
            assertEquals(400,client.get("/api/history?limit=-1").statusCode());
            assertEquals(404,client.get("/api/analytics").statusCode());
            assertEquals(404,client.get("/api/scans").statusCode());
            assertEquals(405,http.send(java.net.http.HttpRequest.newBuilder(java.net.URI.create(base+"/api/inventory"))
                    .POST(java.net.http.HttpRequest.BodyPublishers.noBody()).build(),
                    java.net.http.HttpResponse.BodyHandlers.discarding()).statusCode());
            assertEquals("\"'=1\"",Dashboard.csvCell("=1"));
        }
    }

    @Test
    void analyticsSeparatesFirstOutcomesFromRepeatMoves() throws Exception {
        var config = Analytics.parse(new java.io.StringReader("""
                analytics:
                  enabled: true
                  container_groups:
                    - name: Done
                      containers: [C9, C10]
                      outcome: true
                """));
        var start = java.time.Instant.parse("2026-01-01T00:00:00Z");
        String[] codes = {"C1","I1","C9","I1","I1","C10","I1","C2","I1","C9","I1","C3","I2"};
        for (int i=0;i<codes.length;i++)
            scanner.process(new ScanEvent("desk", codes[i], start.plusSeconds(i*86400L)));
        var result = config.report(db,start.plusSeconds(20*86400L));
        var done = result.outcomes().get(0);
        assertEquals(1,done.entries());
        assertEquals(1,done.timed());
        assertEquals(2.0,done.summary().get(2));
        assertEquals(2,result.transitions().get(0).get("count"));
        assertEquals(1,result.occupancy().get("Ungrouped"));
        assertEquals(1,result.age().get("0–29 days"));
        assertEquals(codes.length,result.scans().get("MQTT"));
    }

    @Test
    void invalidAnalyticsDoesNotDisableScanning() throws Exception {
        var file = directory.resolve("invalid.yaml");
        java.nio.file.Files.writeString(file,"""
                analytics:
                  enabled: true
                  container_groups:
                    - {name: One, containers: [C1]}
                    - {name: Two, containers: [C1]}
                """);
        Assertions.assertNull(Analytics.load(file.toString()));
        Assertions.assertNull(Analytics.load(null));
        Assertions.assertNull(Analytics.parse(new java.io.StringReader("analytics: {enabled: false}")));
        scan("C1"); scan("I1");
        assertInventory(Map.of("I1","C1"));
    }
}
