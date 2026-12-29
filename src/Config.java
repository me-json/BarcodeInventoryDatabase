import java.util.Map;

public record Config(String dbUrl, String dbUsername, String dbPassword,
                     String mqttHost, int mqttPort,
                     String mqttUsername, String mqttPassword, Mode mode, String topic,
                     Map<String, String> brokerUsers, Prefixes prefixes) {
    public record Prefixes(String item, String container) {
        public static final Prefixes DEFAULT = new Prefixes("I", "C");

        public Prefixes {
            validate("ITEM_PREFIX", item);
            validate("CONTAINER_PREFIX", container);
            if (item.startsWith(container) || container.startsWith(item)) {
                throw new IllegalArgumentException("ITEM_PREFIX and CONTAINER_PREFIX must not overlap");
            }
        }

        private static void validate(String name, String value) {
            if (value.isBlank() || !value.equals(value.strip()) || value.length() > 50
                    || value.chars().anyMatch(Character::isISOControl)) {
                throw new IllegalArgumentException("Invalid " + name);
            }
        }
    }

    public enum Mode { EMBEDDED, EXTERNAL, DISABLED }

    public static Config fromEnvironment() {
        return fromEnvironment(System.getenv());
    }

    static String databaseUrl(Map<String, String> env) {
        String url = required(env, "DB_URL");
        if (!url.matches("jdbc:(sqlite|postgresql):\\S.*")) {
            throw new IllegalArgumentException("DB_URL must specify a SQLite or PostgreSQL JDBC database");
        }
        return url;
    }

    static Config fromEnvironment(Map<String, String> env) {
        String url = databaseUrl(env);
        // Preserve existing deployments which predate MQTT_MODE.
        String fallback = env.containsKey("MQTT_HOST") ? "external" : "disabled";
        Mode mode = Mode.valueOf(env.getOrDefault("MQTT_MODE", fallback).trim().toUpperCase(java.util.Locale.ROOT));
        boolean enabled = mode != Mode.DISABLED;
        String topic = env.getOrDefault("MQTT_TOPIC", "#");
        if (enabled) org.eclipse.paho.client.mqttv3.MqttTopic.validate(topic, true);
        boolean external = mode == Mode.EXTERNAL;
        return new Config(
                url, env.get("DB_USERNAME"), env.get("DB_PASSWORD"),
                mode == Mode.EXTERNAL ? required(env, "MQTT_HOST") : env.getOrDefault("MQTT_BIND", "127.0.0.1"),
                enabled ? port(env.get("MQTT_PORT")) : 0,
                external ? required(env, "MQTT_USERNAME") : null,
                external ? required(env, "MQTT_PASSWORD") : null,
                mode, topic, mode == Mode.EMBEDDED ? users(env) : Map.of(),
                new Prefixes(env.getOrDefault("ITEM_PREFIX", Prefixes.DEFAULT.item()),
                        env.getOrDefault("CONTAINER_PREFIX", Prefixes.DEFAULT.container())));
    }

    private static Map<String, String> users(Map<String, String> env) {
        Map<String, String> users = new java.util.HashMap<>();
        for (String key : env.keySet()) {
            if (!key.equals("MQTT_USERNAME") && !key.startsWith("MQTT_USERNAME_")) continue;
            String suffix = key.substring("MQTT_USERNAME".length());
            String username = required(env, key);
            if (users.putIfAbsent(username, required(env, "MQTT_PASSWORD" + suffix)) != null) {
                throw new IllegalArgumentException("Duplicate MQTT username at " + key);
            }
        }
        if (users.isEmpty()) throw new IllegalArgumentException("Embedded MQTT requires a username and password");
        return Map.copyOf(users);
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
