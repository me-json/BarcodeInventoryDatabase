import java.io.*;
import java.nio.file.*;
import java.util.*;
import org.yaml.snakeyaml.*;
import org.yaml.snakeyaml.constructor.SafeConstructor;

/** Translate one explicit YAML document into the existing validated settings.
 * In file mode the process environment is only a source of named secrets. */
record Settings(Map<String,String> values, Object reports) {
    @Override public String toString() { return "Settings[redacted]"; }

    static Settings load(Map<String,String> env, boolean databaseOnly) {
        if (!env.containsKey("WATERFRONT_CONFIG")) return new Settings(env,null);
        var options = new LoaderOptions();
        options.setAllowDuplicateKeys(false);
        options.setMaxAliasesForCollections(0);
        options.setCodePointLimit(262144);
        Object document;
        try (var in = Files.newBufferedReader(Path.of(env.get("WATERFRONT_CONFIG")))) {
            document = new Yaml(new SafeConstructor(options)).load(in);
        } catch (IOException | RuntimeException e) {
            // YAML diagnostics may contain source lines. Never echo them to logs.
            throw new IllegalArgumentException("Cannot read or parse WATERFRONT_CONFIG");
        }
        var root = map(document,"root","database","mqtt","http","serial","dashboard","barcode","logging","analytics");
        var out = new HashMap<String,String>();
        var db = map(root.get("database"),"database","url","username","password_env");
        out.put("DB_URL",text(db,"url"));
        Config.databaseUrl(out);
        if (db.containsKey("username")) out.put("DB_USERNAME",text(db,"username"));
        if (db.containsKey("password_env")) out.put("DB_PASSWORD",secret(env,db,"password_env"));
        if (databaseOnly) return new Settings(Map.copyOf(out),null);

        var mqtt = section(root,"mqtt","mode","port","topic","bind","users","host","username","password_env");
        String mode = mqtt.isEmpty() ? "disabled" : text(mqtt,"mode");
        out.put("MQTT_MODE",mode);
        if (!mode.equals("disabled")) {
            out.put("MQTT_PORT",number(mqtt,"port",1883,65535));
            if (mqtt.containsKey("topic")) out.put("MQTT_TOPIC",text(mqtt,"topic"));
            switch (mode) {
                case "embedded" -> {
                    map(mqtt,"mqtt","mode","port","topic","bind","users");
                    if (mqtt.containsKey("bind")) out.put("MQTT_BIND",text(mqtt,"bind"));
                    int n = 0;
                    for (var entry : accounts(mqtt,"users").entrySet()) {
                        var user = map(entry.getValue(),"mqtt.users entry","password_env");
                        out.put("MQTT_USERNAME_"+n,name(entry.getKey(),"mqtt.users"));
                        out.put("MQTT_PASSWORD_"+n++,secret(env,user,"password_env"));
                    }
                }
                case "external" -> {
                    map(mqtt,"mqtt","mode","port","topic","host","username","password_env");
                    out.put("MQTT_HOST",text(mqtt,"host"));
                    out.put("MQTT_USERNAME",text(mqtt,"username"));
                    out.put("MQTT_PASSWORD",secret(env,mqtt,"password_env"));
                }
                default -> throw new IllegalArgumentException("Invalid mqtt.mode");
            }
        }
        var http = section(root,"http","enabled","bind","port","tokens");
        if (enabled(http,"http")) {
            out.put("HTTP_PORT",number(http,"port",8080,65535));
            if (http.containsKey("bind")) out.put("HTTP_BIND",text(http,"bind"));
            for (var entry : accounts(http,"tokens").entrySet()) {
                var token = map(entry.getValue(),"http.tokens entry","token_env");
                out.put("HTTP_TOKEN_"+name(entry.getKey(),"http.tokens"),secret(env,token,"token_env"));
            }
        }
        var serial = section(root,"serial","enabled","port","baud");
        if (enabled(serial,"serial")) {
            out.put("SERIAL_PORT",text(serial,"port"));
            out.put("SERIAL_BAUD",number(serial,"baud",9600,Integer.MAX_VALUE));
        }
        var dashboard = section(root,"dashboard","enabled","port","bind","logo");
        if (enabled(dashboard,"dashboard")) {
            out.put("DASHBOARD_PORT",number(dashboard,"port",8099,65535));
            if (dashboard.containsKey("bind")) out.put("DASHBOARD_BIND",text(dashboard,"bind"));
            if (dashboard.containsKey("logo")) out.put("DASHBOARD_LOGO",text(dashboard,"logo"));
        }
        var barcode = section(root,"barcode","item_prefix","container_prefix");
        if (barcode.containsKey("item_prefix")) out.put("ITEM_PREFIX",text(barcode,"item_prefix"));
        if (barcode.containsKey("container_prefix")) out.put("CONTAINER_PREFIX",text(barcode,"container_prefix"));
        var logging = section(root,"logging","level");
        if (logging.containsKey("level")) out.put("LOG_LEVEL",text(logging,"level"));
        return new Settings(Map.copyOf(out),root.get("analytics"));
    }

    Analytics analytics() {
        if (reports == null) return Analytics.load(values.get("ANALYTICS_FILE"));
        try {
            return Analytics.fromSettings((Map<?,?>)reports);
        } catch (RuntimeException e) {
            org.slf4j.LoggerFactory.getLogger(Settings.class).warn("Analytics disabled. Check analytics in WATERFRONT_CONFIG");
            return null;
        }
    }

    private static Map<?,?> map(Object value,String section,String... allowed) {
        if (!(value instanceof Map<?,?> m) || !Set.of(allowed).containsAll(m.keySet()))
            throw new IllegalArgumentException("Invalid mapping or unsupported key in "+section);
        return m;
    }

    private static Map<?,?> section(Map<?,?> root,String key,String... allowed) {
        return root.containsKey(key) ? map(root.get(key),key,allowed) : Map.of();
    }

    private static Map<?,?> accounts(Map<?,?> section,String key) {
        if (!(section.get(key) instanceof Map<?,?> entries) || entries.isEmpty())
            throw new IllegalArgumentException("Missing or empty "+key);
        return entries;
    }

    private static String name(Object value,String key) {
        if (value instanceof String s && !s.isBlank() && s.equals(s.strip())) return s;
        throw new IllegalArgumentException("Expected nonempty text for "+key);
    }

    private static String text(Map<?,?> section,String key) { return name(section.get(key),key); }

    private static String secret(Map<String,String> env,Map<?,?> section,String key) {
        String ref = text(section,key);
        if (!ref.matches("[A-Za-z_][A-Za-z0-9_]*") || env.getOrDefault(ref,"").isBlank())
            throw new IllegalArgumentException("Missing or invalid environment reference for "+key);
        return env.get(ref);
    }

    private static boolean enabled(Map<?,?> section,String key) {
        if (section.isEmpty()) return false;
        if (section.get("enabled") instanceof Boolean b) return b;
        throw new IllegalArgumentException("Expected boolean "+key+".enabled");
    }

    private static String number(Map<?,?> section,String key,int fallback,int max) {
        if (!section.containsKey(key)) return Integer.toString(fallback);
        if (section.get(key) instanceof Integer i && i>0 && i<=max) return i.toString();
        throw new IllegalArgumentException("Invalid "+key);
    }
}
