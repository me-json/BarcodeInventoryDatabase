public class InventoryQueries {

    // Startup
    public static final String CREATE_TABLE =
            "CREATE TABLE IF NOT EXISTS inventory (" +
                    "item_barcode VARCHAR(50) PRIMARY KEY, " +
                    "container_barcode VARCHAR(50), " +
                    "last_updated TIMESTAMP DEFAULT CURRENT_TIMESTAMP)";

    // Operations
    public static final String MOVE_ITEM_TO_CONTAINER =
            "INSERT INTO inventory (item_barcode, container_barcode, last_updated) " +
                    "VALUES (?, ?, CURRENT_TIMESTAMP) " +
                    "ON CONFLICT(item_barcode) " +
                    "DO UPDATE SET container_barcode = excluded.container_barcode, " +
                    "last_updated = CURRENT_TIMESTAMP";
}
