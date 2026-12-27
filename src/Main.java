import java.io.IOException;
import java.sql.Connection;
import java.sql.SQLException;

public class Main {
    public static void main(String[] args) throws SQLException, IOException, InterruptedException {
        // Set SimpleLogger options before JDBC or application code obtains a logger.
        System.setProperty("org.slf4j.simpleLogger.defaultLogLevel", Config.logLevel(System.getenv()));
        System.setProperty("org.slf4j.simpleLogger.logFile", "System.out");
        System.setProperty("org.slf4j.simpleLogger.showDateTime", "true");
        System.setProperty("org.slf4j.simpleLogger.dateTimeFormat", "yyyy-MM-dd'T'HH:mm:ss.SSSXXX");
        var log = org.slf4j.LoggerFactory.getLogger(Main.class);
        Config config = Config.fromEnvironment();
        try (Connection conn = Database.connect(config)) {
            Database.initialize(conn);
            BarcodeProcessor processor = new BarcodeProcessor(conn);
            log.info("Starting MQTT listener");
            new MqttBarcodeListener(processor, config.mqttHost(), config.mqttPort(),
                    config.mqttUsername(), config.mqttPassword()).start();
        }
    }
}
