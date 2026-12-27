import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;

public class Main {
    public static void main(String[] args) throws SQLException {
        Config config = Config.fromEnvironment();
        String dbPath = config.databasePath();
        System.out.println("DB path: " + dbPath);

        Connection conn = DriverManager.getConnection("jdbc:sqlite:" + dbPath);

        // Create table at startup
        Statement stmt = conn.createStatement();
        stmt.execute(InventoryQueries.CREATE_TABLE);

        BarcodeProcessor barcodeProcessor = new BarcodeProcessor(conn);
        System.out.println("Starting Listener");
        MqttBarcodeListener listener = new MqttBarcodeListener(
                barcodeProcessor, config.mqttHost(), config.mqttPort(),
                config.mqttUsername(), config.mqttPassword()
        );
        listener.start();
    }
}
