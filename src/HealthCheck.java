import java.net.*;
import java.util.Map;

/** Separate Docker probe. Never initializes storage or publishes scanner events. */
public final class HealthCheck {
    public static void main(String[] args) {
        try {
            var env = Settings.load(System.getenv(),false).values();
            if (Schema.command(new String[]{"--db-status"},env) != 0) System.exit(1);
            if (env.containsKey("DASHBOARD_PORT")) {
                String bind = local(env.getOrDefault("DASHBOARD_BIND","127.0.0.1"));
                var url = new URI("http",null,bind,Integer.parseInt(env.get("DASHBOARD_PORT")),
                        "/api/inventory","limit=1",null).toURL();
                var http = (HttpURLConnection) url.openConnection(Proxy.NO_PROXY);
                http.setConnectTimeout(2000);
                http.setReadTimeout(3000);
                http.setInstanceFollowRedirects(false);
                try {
                    if (http.getResponseCode()!=200) throw new java.io.IOException();
                } finally {
                    http.disconnect();
                }
            }
            if (env.containsKey("HTTP_PORT")) checkSocket(env,"HTTP",8080);
            if ("embedded".equalsIgnoreCase(env.getOrDefault("MQTT_MODE","").strip()))
                checkSocket(env,"MQTT",1883);
        } catch (Exception e) {
            System.err.println("Listener health check failed");
            System.exit(1);
        }
    }

    private static String local(String bind) {
        return switch (bind) {
            case "0.0.0.0" -> "127.0.0.1";
            case "::" -> "::1";
            default -> bind;
        };
    }

    private static void checkSocket(Map<String,String> env, String name, int fallback) throws Exception {
        String host = local(env.getOrDefault(name+"_BIND","127.0.0.1"));
        int port = Integer.parseInt(env.getOrDefault(name+"_PORT",Integer.toString(fallback)));
        try (var socket = new Socket()) {
            socket.connect(new InetSocketAddress(host,port),2000);
        }
    }
}
