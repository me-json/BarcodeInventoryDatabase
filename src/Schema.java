import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.*;
import java.util.*;

final class Schema {
    enum Operation { STATUS, START, MIGRATE }
    enum State {
        CURRENT(0), EMPTY(10), OUTDATED(11), UNVERSIONED(12), NEWER(13), INVALID(14);
        final int exit;
        State(int exit) { this.exit = exit; }
    }
    record Status(State state, int version) {}
    private static final List<String> FILES = List.of("V1__inventory.sql", "V2__scan_history.sql");
    private static final String TRACKING = """
            CREATE TABLE schema_migrations (
              version INTEGER PRIMARY KEY,
              filename TEXT NOT NULL,
              checksum TEXT NOT NULL,
              applied_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
            )
            """;

    static int command(String[] args, Map<String,String> env) {
        if (args.length != 1 || !(args[0].equals("--db-status") || args[0].equals("--migrate"))) {
            System.err.println("Usage: java -jar <jar> [--db-status | --migrate]");
            return 2;
        }
        Operation op = args[0].equals("--db-status") ? Operation.STATUS : Operation.MIGRATE;
        try (var db = Database.connect(Config.databaseUrl(env), env.get("DB_USERNAME"),
                env.get("DB_PASSWORD"), op == Operation.STATUS)) {
            Status result = run(db, op);
            System.out.printf("{\"state\":\"%s\",\"version\":%d,\"required\":%d}%n",
                    result.state(), result.version(), FILES.size());
            return result.state().exit;
        } catch (Exception e) {
            System.err.println("Database command failed (" + e.getClass().getSimpleName()
                    + "). Check database path, credentials, locks and schema. See MIGRATIONS.md.");
            return 1;
        }
    }

    private static String sql(int version) throws SQLException {
        String file = "/db/" + FILES.get(version - 1);
        try (var stream = Schema.class.getResourceAsStream(file)) {
            if (stream == null) throw new SQLException("Missing migration " + file);
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8).replace("\r\n", "\n");
        } catch (IOException e) {
            throw new SQLException("Cannot read " + file, e);
        }
    }

    private static String checksum(String text) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    static Status run(Connection db, Operation op) throws SQLException {
        boolean pg = Database.postgres(db);
        if (!db.getAutoCommit()) throw new SQLException("Schema check requires a dedicated connection");
        boolean statusOnly = op == Operation.STATUS;
        // Hold one database transaction across inspection, DDL and ledger updates.
        try (var stmt = db.createStatement()) {
            if (statusOnly) {
                stmt.execute(pg ? "BEGIN ISOLATION LEVEL REPEATABLE READ READ ONLY" : "BEGIN");
            } else {
                stmt.execute(pg ? "BEGIN" : "BEGIN IMMEDIATE");
            }
            try {
                if (pg && !statusOnly) {
                    stmt.execute("SET LOCAL lock_timeout = '10s'");
                    stmt.execute("SELECT pg_advisory_xact_lock(781569432)");
                }
                Status status = inspect(db, pg);
                if (!statusOnly && (status.state() == State.EMPTY ||
                        (status.state() == State.OUTDATED && op == Operation.MIGRATE))) {
                    if (status.state() == State.EMPTY) stmt.execute(TRACKING);
                    for (int i = status.version() + 1; i <= FILES.size(); i++) apply(db, pg, i);
                    status = inspect(db, pg);
                    if (status.state() != State.CURRENT) throw new SQLException("Schema verification failed");
                }
                stmt.execute("COMMIT");
                return status;
            } catch (SQLException | RuntimeException failure) {
                try { stmt.execute("ROLLBACK"); }
                catch (SQLException rollback) { failure.addSuppressed(rollback); }
                throw failure;
            }
        }
    }

    private static void apply(Connection db, boolean pg, int version) throws SQLException {
        String script = sql(version);
        String identity = pg ? "BIGINT GENERATED ALWAYS AS IDENTITY" : "INTEGER";
        try (var ddl = db.createStatement()) {
            for (String statement : script.replace("${identity}", identity).split(";")) {
                if (!statement.isBlank()) ddl.execute(statement);
            }
        }
        try (var insert = db.prepareStatement(
                "INSERT INTO schema_migrations(version,filename,checksum) VALUES (?,?,?)")) {
            insert.setInt(1, version);
            insert.setString(2, FILES.get(version - 1));
            insert.setString(3, checksum(script));
            insert.executeUpdate();
        }
    }

    private static Status inspect(Connection db, boolean pg) throws SQLException {
        Set<String> tables = new HashSet<>();
        String query = pg
                ? "SELECT relname FROM pg_class WHERE relnamespace=current_schema()::regnamespace AND relkind IN ('r','p','v','m','f','S')"
                : "SELECT name FROM sqlite_schema WHERE type IN ('table','view') AND name NOT GLOB 'sqlite_*'";
        try (var stmt = db.createStatement(); var rows = stmt.executeQuery(query)) {
            while (rows.next()) tables.add(rows.getString(1));
        }
        if (tables.isEmpty()) return new Status(State.EMPTY, 0);
        if (!tables.contains("schema_migrations")) return new Status(State.UNVERSIONED, 0);
        if (!matches(db, pg, "schema_migrations", "version,filename,checksum,applied_at"))
            return new Status(State.INVALID, 0);
        int version = 0;
        try (var stmt = db.createStatement();
             var rows = stmt.executeQuery("SELECT version,filename,checksum FROM schema_migrations ORDER BY version")) {
            while (rows.next()) {
                int next = rows.getInt(1);
                if (next > FILES.size()) return new Status(State.NEWER, next);
                if (next != version + 1 || !FILES.get(next - 1).equals(rows.getString(2))
                        || !checksum(sql(next)).equals(rows.getString(3))) return new Status(State.INVALID, version);
                version = next;
            }
        }
        if (version == 0 || !tables.contains("inventory") || tables.contains("scan_history") != (version >= 2))
            return new Status(State.INVALID, version);
        if (!matches(db, pg, "inventory", "item_barcode,container_barcode,last_updated") ||
                (version >= 2 && !matches(db, pg, "scan_history",
                        "event_id,scanned_at,scanner_id,transport,principal,barcode,action,previous_container,new_container")))
            return new Status(State.INVALID, version);
        if (version >= 2) {
            Set<String> indexes = new HashSet<>();
            try (var rows = db.getMetaData().getIndexInfo(null, pg ? db.getSchema() : null,
                    "scan_history", false, false)) {
                while (rows.next()) indexes.add(rows.getString("INDEX_NAME"));
            }
            if (!indexes.containsAll(List.of("scan_history_barcode", "scan_history_station")))
                return new Status(State.INVALID, version);
        }
        return new Status(version == FILES.size() ? State.CURRENT : State.OUTDATED, version);
    }

    private static boolean matches(Connection db, boolean pg, String table, String columns) throws SQLException {
        String schema = pg ? db.getSchema() : null;
        try (var stmt = db.createStatement(); var rows = stmt.executeQuery("SELECT * FROM " + table + " WHERE 1=0")) {
            var meta = rows.getMetaData();
            var names = new StringJoiner(",");
            for (int i = 1; i <= meta.getColumnCount(); i++) names.add(meta.getColumnName(i));
            if (!names.toString().equals(columns)) return false;
        }
        try (var keys = db.getMetaData().getPrimaryKeys(null, schema, table)) {
            return keys.next() && columns.startsWith(keys.getString("COLUMN_NAME") + ",") && !keys.next();
        }
    }
}
