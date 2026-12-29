public class InventoryQueries {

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
