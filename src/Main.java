import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;

public class Main {
    public static void main(String[] args) throws SQLException {
        String dbPath = System.getenv("INVENTORY_DB");
        System.out.println("DB path: " + dbPath);

        Connection conn = DriverManager.getConnection("jdbc:sqlite:" + dbPath);

        // Create table at startup
        Statement stmt = conn.createStatement();
        stmt.execute(InventoryQueries.CREATE_TABLE);

        BarcodeProcessor barcodeProcessor = new BarcodeProcessor(conn);
        System.out.println("Starting Listener");
        MqttBarcodeListener listener = new MqttBarcodeListener(
                barcodeProcessor, "10.182.100.44", 1883, "scanner", "banana1922"
        );
        listener.start();
    }
}
