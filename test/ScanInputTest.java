import org.junit.jupiter.api.Test;
import java.net.URI;
import java.net.http.*;
import java.sql.DriverManager;
import java.time.Instant;
import java.util.*;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.*;

class ScanInputTest {
    @Test
    void inputsAreOptionalAndValidateOnlyWhenEnabled() {
        var disabled = InputConfig.fromEnvironment(Map.of("SERIAL_BAUD", "bad"));
        assertNull(disabled.httpPort());
        assertNull(disabled.serialPort());
        assertEquals(9600, InputConfig.fromEnvironment(Map.of("SERIAL_PORT", "COM1")).baud());
        assertThrows(IllegalArgumentException.class, () -> InputConfig.fromEnvironment(Map.of("HTTP_PORT", "8080")));
        assertThrows(IllegalArgumentException.class, () -> InputConfig.fromEnvironment(
                Map.of("HTTP_PORT", "8080", "HTTP_TOKEN_A", "same", "HTTP_TOKEN_B", "same")));
        assertThrows(IllegalArgumentException.class, () -> InputConfig.fromEnvironment(
                Map.of("SERIAL_PORT", "COM1", "SERIAL_BAUD", "0")));
    }

    @Test
    void serialHandlesPartialCombinedAndOversizedFrames() {
        List<String> scans = new ArrayList<>();
        var lines = new SerialScanner.Lines(scans::add);
        lines.accept("C00".getBytes(UTF_8));
        lines.accept("1\r\nI002\nI003\r".getBytes(UTF_8));
        lines.accept(("X".repeat(300) + "I004\nI005\n").getBytes(UTF_8));
        assertEquals(List.of("C001", "I002", "I003", "I005"), scans);
    }

    private final HttpClient client = HttpClient.newHttpClient();
    private URI uri;

    private int post(String token, String mime, String body) throws Exception {
        var request = HttpRequest.newBuilder(uri).header("Content-Type", mime);
        if (token != null) request.header("Authorization", "Bearer " + token);
        return client.send(request.POST(HttpRequest.BodyPublishers.ofString(body)).build(),
                HttpResponse.BodyHandlers.ofString()).statusCode();
    }

    @Test
    void authenticatedScansCannotCrossStationsOrTransports() throws Exception {
        var config = new InputConfig(0, "127.0.0.1", Map.of("A","alpha","B","beta"), null, 9600);
        try (var db = DriverManager.getConnection("jdbc:sqlite::memory:")) {
            Database.initialize(db);
            var processor = new BarcodeProcessor(db, Config.Prefixes.DEFAULT);
            try (var server = new ScanHttpServer(config, processor)) {
                uri = URI.create("http://127.0.0.1:" + server.port() + "/api/scans");
                processor.process(new ScanEvent("A", "C001", Instant.now()));
                processor.process(new ScanEvent("A", "C002", Instant.now(), ScanEvent.Source.SERIAL));
                assertEquals(401, post(null, "text/plain", "C001"));
                assertEquals(401, post("wrong", "text/plain", "C001"));
                assertEquals(409, post("alpha", "text/plain", "I001"));
                assertEquals(400, post("alpha", "application/json", "{\"barcode\":\"C001\",\"scannerId\":\"B\"}"));
                assertEquals(200, post("alpha", "application/json", "{\"barcode\":\"C003\"}"));
                assertEquals(409, post("beta", "text/plain", "I001"));
                assertEquals(422, post("alpha", "text/plain", "xyz"));
                assertEquals(413, post("alpha", "text/plain", "C".repeat(4097)));
                assertEquals(200, post("alpha", "text/plain", "I003"));
                processor.process(new ScanEvent("A", "I001", Instant.now()));
                processor.process(new ScanEvent("A", "I002", Instant.now(), ScanEvent.Source.SERIAL));
                try (var stmt = db.createStatement();
                     var rows = stmt.executeQuery("SELECT item_barcode,container_barcode FROM inventory ORDER BY 1")) {
                    for (int i = 1; i <= 3; i++) {
                        assertTrue(rows.next());
                        assertEquals("I00"+i, rows.getString(1));
                        assertEquals("C00"+i, rows.getString(2));
                    }
                    assertFalse(rows.next());
                }
            }
        }
    }
}
