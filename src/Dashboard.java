import com.google.gson.*;
import com.sun.net.httpserver.*;
import java.io.*;
import java.net.*;
import java.nio.file.*;
import java.sql.*;
import java.util.*;
import java.util.concurrent.*;
import static java.nio.charset.StandardCharsets.UTF_8;

final class Dashboard implements AutoCloseable {
    private static final Gson JSON = new GsonBuilder().serializeNulls().create();
    private final HttpServer server;
    private final ExecutorService workers = Executors.newFixedThreadPool(4);
    private final Config config;
    private final byte[] logo;
    private final Analytics analytics;

    Dashboard(Config config, String bind, int port, String logoPath) throws IOException {
        this(config,bind,port,logoPath,null);
    }

    Dashboard(Config config, String bind, int port, String logoPath, Analytics analytics) throws IOException {
        this.analytics = analytics;
        this.config = config;
        logo = logoPath == null ? null : Files.readAllBytes(Path.of(logoPath));
        if (logo != null && logo.length == 0) throw new IOException("Empty dashboard logo");
        server = HttpServer.create(new InetSocketAddress(bind, port), 32);
        server.createContext("/", this::handle);
        server.setExecutor(workers);
        server.start();
    }

    int port() { return server.getAddress().getPort(); }
    public void close() {
        server.stop(0);
        workers.shutdownNow();
    }

    private static void send(HttpExchange x, String type, byte[] data) throws IOException {
        x.getResponseHeaders().set("Content-Type", type);
        x.sendResponseHeaders(200, data.length);
        x.getResponseBody().write(data);
    }

    private void handle(HttpExchange x) throws IOException {
        try (x) {
            var headers = x.getResponseHeaders();
            headers.set("Cache-Control", "no-store");
            headers.set("X-Content-Type-Options", "nosniff");
            headers.set("Content-Security-Policy", "default-src 'self'; frame-ancestors 'none'; base-uri 'none'");
            if (!x.getRequestMethod().equals("GET")) {
                headers.set("Allow", "GET");
                x.sendResponseHeaders(405, -1);
                return;
            }
            String path = x.getRequestURI().getPath();
            switch (path) {
                case "/", "/inventory", "/inventory/" -> asset(x, "index.html", "text/html");
                case "/app.js" -> asset(x, "app.js", "text/javascript");
                case "/reports.js" -> asset(x, "reports.js", "text/javascript");
                case "/style.css" -> asset(x, "style.css", "text/css");
                case "/logo" -> {
                    if (logo == null) x.sendResponseHeaders(404, -1);
                    else send(x, logo[0] == (byte)137 ? "image/png" : "image/jpeg", logo);
                }
                case "/api/analytics" -> {
                    if (analytics == null) x.sendResponseHeaders(404, -1);
                    else query(x,"analytics");
                }
                case "/api/inventory", "/api/history" -> query(x, path.substring(5));
                default -> x.sendResponseHeaders(404, -1);
            }
        }
    }

    private void asset(HttpExchange x, String name, String type) throws IOException {
        try (var stream = Dashboard.class.getResourceAsStream("/web/" + name)) {
            send(x, type + "; charset=utf-8", stream.readAllBytes());
        }
    }

    private void query(HttpExchange x, String view) throws IOException {
        var params = new HashMap<String,String>();
        try {
            String raw = x.getRequestURI().getRawQuery();
            if (raw != null) for (String pair : raw.split("&")) {
                String[] parts = pair.split("=", 2);
                if (parts.length == 2) params.put(parts[0], URLDecoder.decode(parts[1], UTF_8));
            }
            String format = params.getOrDefault("format", "page");
            if (!Set.of("page","csv","json").contains(format)) throw new IllegalArgumentException();
            try (var db = Database.connect(config.dbUrl(), config.dbUsername(), config.dbPassword(), true)) {
                if (Database.postgres(db)) {
                    db.setReadOnly(true);
                    db.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);
                }
                db.setAutoCommit(false);
                if (view.equals("analytics")) {
                    var report = analytics.report(db,java.time.Instant.now());
                    db.commit();
                    send(x,"application/json",JSON.toJson(report).getBytes(UTF_8));
                } else read(db, view, params, format, x, logo != null);
            }
        } catch (IllegalArgumentException e) {
            x.sendResponseHeaders(400, -1);
        } catch (SQLException e) {
            org.slf4j.LoggerFactory.getLogger(Dashboard.class).warn("Dashboard query failed", e);
            if (x.getResponseCode() < 0) x.sendResponseHeaders(503, -1);
        }
    }

    record Filter(String where, List<String> values) {
        PreparedStatement prepare(Connection db, String sql) throws SQLException {
            var statement = db.prepareStatement(sql);
            for (int i = 0; i < values.size(); i++) statement.setString(i+1, values.get(i));
            return statement;
        }
    }

    private Filter filter(boolean history, Map<String,String> params) {
        var conditions = new ArrayList<String>();
        var values = new ArrayList<String>();
        String q = params.getOrDefault("q","").strip();
        if (!q.isEmpty()) {
            String pattern = "%" + q.replace("!","!!").replace("%","!%").replace("_","!_") + "%";
            var fields = history ? List.of("barcode","previous_container","new_container","scanner_id")
                                 : q.matches("[0-9]+") ? List.of("item_barcode")
                                 : List.of("item_barcode","container_barcode");
            var matches = new ArrayList<String>();
            for (String field : fields) {
                matches.add("lower(" + field + ") LIKE lower(?) ESCAPE '!'");
                values.add(pattern);
            }
            conditions.add("(" + String.join(" OR ", matches) + ")");
        }
        for (String key : history ? List.of("barcode","action") : List.of("container_barcode")) {
            String value = params.getOrDefault(key,"");
            if (!history) value = value.strip();
            if (!history && value.matches("[0-9]+")) {
                // Only strip padding after the configured prefix. Keep full barcode lookups exact.
                conditions.add("""
                        (container_barcode = ? OR (
                            lower(substr(container_barcode, 1, length(?))) = lower(?)
                            AND length(container_barcode) > length(?)
                            AND ltrim(substr(container_barcode, length(?) + 1), '0') = ltrim(?, '0')))
                        """);
                values.add(value);
                values.addAll(Collections.nCopies(4, config.prefixes().container()));
                values.add(value);
            } else if (!value.isEmpty()) {
                conditions.add(history ? key + " = ?" : "lower(container_barcode) = lower(?)");
                values.add(value);
            }
        }
        return new Filter(conditions.isEmpty() ? "" : " WHERE " + String.join(" AND ",conditions), values);
    }

    private void read(Connection db, String view, Map<String,String> params, String format,
                             HttpExchange x, boolean branded) throws SQLException, IOException {
        boolean history = view.equals("history");
        Filter filter = filter(history, params);
        String from = " FROM " + (history ? "scan_history" : "inventory") + filter.where();
        String fields = history ? "event_id,scanned_at,scanner_id,transport,barcode,action,previous_container,new_container"
                                : "item_barcode,container_barcode,last_updated AS updated";
        String sort = history ? " ORDER BY event_id DESC" : " ORDER BY item_barcode";
        boolean page = format.equals("page");
        long count = 0;
        String limit = "";
        if (page) {
            int offset = Integer.parseInt(params.getOrDefault("offset","0"));
            int size = Integer.parseInt(params.getOrDefault("limit","15"));
            if (offset < 0 || size < 1 || size > 100) throw new IllegalArgumentException();
            limit = " LIMIT " + size + " OFFSET " + offset;
            try (var stmt = filter.prepare(db,"SELECT count(*)" + from); var rs = stmt.executeQuery()) {
                rs.next();
                count = rs.getLong(1);
            }
        }
        try (var stmt = filter.prepare(db,"SELECT " + fields + from + sort + limit)) {
            if (Database.postgres(db)) stmt.setFetchSize(256);
            try (var rs = stmt.executeQuery()) {
                boolean csv = format.equals("csv");
                var headers = x.getResponseHeaders();
                if (!page) headers.set("Content-Disposition","attachment; filename=" + view + "." + format);
                headers.set("Content-Type", csv ? "text/csv; charset=utf-8" : "application/json");
                x.sendResponseHeaders(200,0);
                try (var out = new BufferedWriter(new OutputStreamWriter(x.getResponseBody(), UTF_8))) {
                    if (page) out.write("{\"total\":" + count + ",\"logo\":" + branded + ",\"analytics\":" + (analytics != null) + ",\"rows\":");
                    out.write(csv ? fields.replace("last_updated AS updated","updated") + "\r\n" : "[");
                    int columns = rs.getMetaData().getColumnCount();
                    boolean first = true;
                    while (rs.next()) {
                        var row = new LinkedHashMap<String,String>();
                        for (int i=1; i<=columns; i++) row.put(rs.getMetaData().getColumnLabel(i),rs.getString(i));
                        if (csv) {
                            out.write(String.join(",",row.values().stream().map(Dashboard::csvCell).toList()) + "\r\n");
                        } else {
                            if (!first) out.write(",");
                            out.write(JSON.toJson(row));
                        }
                        first = false;
                    }
                    if (!csv) out.write(page ? "]}" : "]");
                }
            }
        }
    }

    static String csvCell(String value) {
        if (value == null) return "";
        String trimmed = value.stripLeading();
        if (!trimmed.isEmpty() && "=+-@".indexOf(trimmed.charAt(0)) >= 0) value = "'" + value;
        return "\"" + value.replace("\"", "\"\"") + "\"";
    }
}
