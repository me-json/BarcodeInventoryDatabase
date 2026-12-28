public class Main {
    public static void main(String[] args) throws Exception {
        // Set SimpleLogger options before JDBC or application code obtains a logger.
        System.setProperty("org.slf4j.simpleLogger.defaultLogLevel", Config.logLevel(System.getenv()));
        System.setProperty("org.slf4j.simpleLogger.logFile", "System.out");
        System.setProperty("org.slf4j.simpleLogger.showDateTime", "true");
        System.setProperty("org.slf4j.simpleLogger.dateTimeFormat", "yyyy-MM-dd'T'HH:mm:ss.SSSXXX");
        var log = org.slf4j.LoggerFactory.getLogger(Main.class);
        Config config = Config.fromEnvironment();
        var inputs = InputConfig.fromEnvironment(System.getenv());
        try (var conn = Database.connect(config)) {
            Database.initialize(conn);
            BarcodeProcessor processor = new BarcodeProcessor(conn, config.prefixes());
            if (config.mode() == Config.Mode.DISABLED && inputs.httpPort() == null && inputs.serialPort() == null) {
                log.info("MQTT disabled. No other inputs configured");
                return;
            }
            var listener = new MqttBarcodeListener(processor);
            try (AutoCloseable mqtt = switch (config.mode()) {
                    case EMBEDDED -> new InventoryBroker(config, listener);
                    case EXTERNAL -> listener.subscribe(config);
                    case DISABLED -> null;
                 };
                 var http = inputs.httpPort() == null ? null : new ScanHttpServer(inputs, processor);
                 var serial = inputs.serialPort() == null ? null : new SerialScanner(inputs, processor)) {
                log.info("Inputs ready: MQTT={}, HTTP port={}, serial={}", config.mode(),
                        inputs.httpPort(), inputs.serialPort());
                var stop = new java.util.concurrent.CountDownLatch(1);
                Thread main = Thread.currentThread();
                Runtime.getRuntime().addShutdownHook(new Thread(() -> {
                    stop.countDown();
                    try {
                        main.join(10000);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                }));
                stop.await();
            }
        }
    }
}
