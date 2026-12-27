import java.util.Map;

public record Config(String databasePath, String mqttHost, int mqttPort,
                     String mqttUsername, String mqttPassword) {
    public static Config fromEnvironment() {
        return fromEnvironment(System.getenv());
    }

    static Config fromEnvironment(Map<String, String> env) {
        return new Config(
                required(env, "INVENTORY_DB"),
                required(env, "MQTT_HOST"),
                port(env.get("MQTT_PORT")),
                required(env, "MQTT_USERNAME"),
                required(env, "MQTT_PASSWORD")
        );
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
