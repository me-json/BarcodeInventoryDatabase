import org.junit.jupiter.api.*;
import java.sql.*;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class BarcodeProcessorTest {
    private Connection db;
    private BarcodeProcessor scanner;

    @BeforeEach
    void start() throws SQLException {
        db = DriverManager.getConnection("jdbc:sqlite::memory:");
        initialize();
        scanner = new BarcodeProcessor(db);
    }

    private void initialize() throws SQLException {
        try (Statement statement = db.createStatement()) {
            statement.execute(InventoryQueries.CREATE_TABLE);
        }
    }

    @AfterEach
    void close() throws SQLException {
        db.close();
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
        scanner.processInput("I001");
        assertInventory(Map.of());
    }

    @Test
    void containerStaysSelectedForMultipleItems() throws SQLException {
        scanner.processInput("C001");
        assertInventory(Map.of());
        scanner.processInput("I001");
        scanner.processInput("I002");
        assertInventory(Map.of("I001", "C001", "I002", "C001"));
    }

    @Test
    void repeatedScanDoesNotDuplicateItem() throws SQLException {
        scanner.processInput("C001");
        scanner.processInput("I001");
        scanner.processInput("I001");
        assertInventory(Map.of("I001", "C001"));
    }

    @Test
    void reassignmentMovesOnlyTheRescannedItem() throws SQLException {
        scanner.processInput("C001");
        scanner.processInput("I001");
        scanner.processInput("I002");
        scanner.processInput("C002");
        scanner.processInput("I001");
        assertInventory(Map.of("I001", "C002", "I002", "C001"));
    }

    @Test
    void invalidScansPreserveSelection() throws SQLException {
        scanner.processInput("C001");
        scanner.processInput("X001");
        scanner.processInput("");
        scanner.processInput(null);
        scanner.processInput("  ");
        assertInventory(Map.of());
        scanner.processInput("I001");
        assertInventory(Map.of("I001", "C001"));
    }

    @Test
    void repeatingSchemaInitializationPreservesInventory() throws SQLException {
        scanner.processInput("C001");
        scanner.processInput("I001");
        initialize();
        assertInventory(Map.of("I001", "C001"));
    }
}
