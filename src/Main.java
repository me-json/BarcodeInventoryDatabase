import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;

public class Main {
    public static void main(String[] args) throws SQLException {
        String dbPath = System.getenv("INVENTORY_DB");
        System.out.println("DB path: " + dbPath);
        String comPort = "/dev/cu.usbmodem_4__71";
        String mqttLOL = "mosquitto_sub -h 10.182.100.44 -p 1883 -u root -P 'banana1922' -t '#' -v";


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







        //BarcodeListener barcodeListener = new BarcodeListener(barcodeProcessor, comPort, 9600);
        //barcodeListener.start();

//
//        try {
//            Thread.sleep(10_000);
//        } catch (InterruptedException e) {
//            throw new RuntimeException(e);
//        }


//        System.out.println("Done waiting.");

    }
}
