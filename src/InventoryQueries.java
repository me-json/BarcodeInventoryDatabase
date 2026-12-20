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

    public static final String REMOVE_ITEM_FROM_CONTAINER =
            "UPDATE inventory SET container_barcode = NULL WHERE item_barcode = ?";

    public static final String DELETE_CONTAINER =
            "UPDATE inventory SET container_barcode = NULL WHERE container_barcode = ?";

    public static final String DELETE_ITEM =
            "DELETE FROM inventory WHERE item_barcode = ?";

    // Queries
    public static final String GET_ITEM_CONTAINER =
            "SELECT container_barcode FROM inventory WHERE item_barcode = ?";

    public static final String GET_ITEMS_IN_CONTAINER =
            "SELECT item_barcode FROM inventory WHERE container_barcode = ?";

    public static final String GET_ALL_CONTAINERS =
            "SELECT container_barcode, COUNT(*) as item_count " +
                    "FROM inventory WHERE container_barcode IS NOT NULL " +
                    "GROUP BY container_barcode";

    public static final String GET_ORPHANED_ITEMS =
            "SELECT item_barcode FROM inventory WHERE container_barcode IS NULL";
}
