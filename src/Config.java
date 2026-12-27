import java.util.Map;

public record Config(String dbUrl, String dbUsername, String dbPassword,
                     String mqttHost, int mqttPort,
                     String mqttUsername, String mqttPassword) {
    public static Config fromEnvironment() {
        return fromEnvironment(System.getenv());
    }

    static Config fromEnvironment(Map<String, String> env) {
        String url = required(env, "DB_URL");
        if (!url.matches("jdbc:(sqlite|postgresql):\\S.*")) {
            throw new IllegalArgumentException("DB_URL must specify a SQLite or PostgreSQL JDBC database");
        }
        return new Config(
                url, env.get("DB_USERNAME"), env.get("DB_PASSWORD"),
                required(env, "MQTT_HOST"),
                port(env.get("MQTT_PORT")),
                required(env, "MQTT_USERNAME"),
                required(env, "MQTT_PASSWORD")
        );
    }

    static String logLevel(Map<String, String> env) {
        String level = env.getOrDefault("LOG_LEVEL", "INFO").trim().toUpperCase(java.util.Locale.ROOT);
        return switch (level) {
            case "TRACE", "DEBUG", "INFO", "WARN", "ERROR", "OFF" -> level;
            default -> throw new IllegalArgumentException("Invalid LOG_LEVEL");
        };
    }

    private static String required(Map<String, String> env, String name) {
        String value = env.get(name);
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("Missing required environment variable " + name);
        }
        return value;
    }

    private static int port(String value) {
        if (value == null) return 1883;
        try {
            int port = Integer.parseInt(value);
            if (port >= 1 && port <= 65535) return port;
        } catch (NumberFormatException ignored) {
            // Report the same configuration error for malformed and out-of-range ports.
        }
        throw new IllegalArgumentException("MQTT_PORT must be an integer from 1 to 65535");
    }

    @Override
    public String toString() {
        return "Config[redacted]";
    }
}
