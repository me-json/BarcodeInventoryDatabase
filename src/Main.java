public class Main {
    public static void main(String[] args) throws Exception {
        Settings settings;
        try {
            settings = Settings.load(System.getenv(), args.length > 0);
        } catch (IllegalArgumentException e) {
            System.err.println(e.getMessage());
            System.exit(1);
            return;
        }
        var env = settings.values();
        if (args.length > 0) {
            System.exit(Schema.command(args, env));
            return;
        }
        // Set SimpleLogger options before JDBC or application code obtains a logger.
        System.setProperty("org.slf4j.simpleLogger.defaultLogLevel", Config.logLevel(env));
        System.setProperty("org.slf4j.simpleLogger.logFile", "System.out");
        System.setProperty("org.slf4j.simpleLogger.showDateTime", "true");
        System.setProperty("org.slf4j.simpleLogger.dateTimeFormat", "yyyy-MM-dd'T'HH:mm:ss.SSSXXX");
        var log = org.slf4j.LoggerFactory.getLogger(Main.class);
        Config config = Config.fromEnvironment(env);
        var inputs = InputConfig.fromEnvironment(env);
        try (var conn = Database.connect(config)) {
            Database.initialize(conn);
            BarcodeProcessor processor = new BarcodeProcessor(conn, config.prefixes());
            String dashboard = env.get("DASHBOARD_PORT");
            if (dashboard == null && config.mode() == Config.Mode.DISABLED && inputs.httpPort() == null && inputs.serialPort() == null) {
                log.info("MQTT disabled. No other inputs configured");
                return;
            }
            var listener = new MqttBarcodeListener(processor);
            try (var web = dashboard == null ? null : new Dashboard(config,
                         env.getOrDefault("DASHBOARD_BIND", "127.0.0.1"),
                         Integer.parseInt(dashboard), env.get("DASHBOARD_LOGO"),
                         settings.analytics());
                 AutoCloseable mqtt = switch (config.mode()) {
                    case EMBEDDED -> new InventoryBroker(config, listener);
                    case EXTERNAL -> listener.subscribe(config);
                    case DISABLED -> null;
                 };
                 var http = inputs.httpPort() == null ? null : new ScanHttpServer(inputs, processor);
                 var serial = inputs.serialPort() == null ? null : new SerialScanner(inputs, processor)) {
                if (web != null) log.info("Dashboard listening on port {}", web.port());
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
