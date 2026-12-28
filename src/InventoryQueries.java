public class InventoryQueries {

    // Startup
    public static final String CREATE_TABLE =
            "CREATE TABLE IF NOT EXISTS inventory (" +
                    "item_barcode VARCHAR(50) PRIMARY KEY, " +
                    "container_barcode VARCHAR(50), " +
                    "last_updated TIMESTAMP DEFAULT CURRENT_TIMESTAMP)";

    public static final String CREATE_HISTORY = """
            CREATE TABLE IF NOT EXISTS scan_history (
                event_id %s PRIMARY KEY,
                scanned_at VARCHAR(30) NOT NULL,
                scanner_id TEXT NOT NULL,
                transport VARCHAR(16) NOT NULL,
                principal TEXT,
                barcode VARCHAR(50) NOT NULL,
                action VARCHAR(20) NOT NULL,
                previous_container VARCHAR(50),
                new_container VARCHAR(50)
            )
            """;

    public static final String INSERT_ITEM = """
            INSERT INTO inventory (item_barcode, container_barcode, last_updated)
            VALUES (?, ?, CURRENT_TIMESTAMP) ON CONFLICT(item_barcode) DO NOTHING
            """;
    public static final String FIND_CONTAINER =
            "SELECT container_barcode FROM inventory WHERE item_barcode = ?";
    public static final String UPDATE_ITEM = """
            UPDATE inventory SET container_barcode = ?, last_updated = CURRENT_TIMESTAMP
            WHERE item_barcode = ?
            """;
    public static final String RECORD_SCAN = """
            INSERT INTO scan_history
                (scanned_at, scanner_id, transport, principal, barcode, action, previous_container, new_container)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?)
            """;
}
