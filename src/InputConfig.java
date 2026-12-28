import java.util.HashMap;
import java.util.Map;

record InputConfig(Integer httpPort, String bind, Map<String, String> tokens, String serialPort, int baud) {
    static InputConfig fromEnvironment(Map<String, String> env) {
        Integer port = null;
        var tokens = new HashMap<String, String>();
        if (env.containsKey("HTTP_PORT")) {
            port = number(env, "HTTP_PORT", 65535);
            env.forEach((key, value) -> {
                if (!key.startsWith("HTTP_TOKEN_")) return;
                String station = key.substring("HTTP_TOKEN_".length());
                if (station.isBlank() || !value.matches("[A-Za-z0-9._~+/-]+=*") || tokens.containsValue(value)) {
                    throw new IllegalArgumentException("Invalid or duplicate HTTP token binding: " + key);
                }
                tokens.put(station, value);
            });
            if (tokens.isEmpty()) throw new IllegalArgumentException("HTTP requires HTTP_TOKEN_<station>");
        }
        String device = env.get("SERIAL_PORT");
        if (device != null && device.isBlank()) throw new IllegalArgumentException("Empty SERIAL_PORT");
        int baud = device != null && env.containsKey("SERIAL_BAUD") ? number(env, "SERIAL_BAUD", Integer.MAX_VALUE) : 9600;
        String bind = env.getOrDefault("HTTP_BIND", "127.0.0.1");
        if (port != null && bind.isBlank()) throw new IllegalArgumentException("Empty HTTP_BIND");
        return new InputConfig(port, bind, Map.copyOf(tokens), device, baud);
    }

    private static int number(Map<String, String> env, String key, int max) {
        try {
            int value = Integer.parseInt(env.get(key));
            if (value > 0 && value <= max) return value;
        } catch (NumberFormatException ignored) {
            // Keep invalid configuration values out of logs.
        }
        throw new IllegalArgumentException("Invalid " + key);
    }

    @Override public String toString() { return "InputConfig[redacted]"; }
}
