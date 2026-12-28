import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.Properties;

public final class Database {
    private Database() {}

    public static Connection connect(Config config) throws SQLException {
        Properties credentials = new Properties();
        if (config.dbUrl().startsWith("jdbc:postgresql:")) {
            if (config.dbUsername() != null) credentials.setProperty("user", config.dbUsername());
            if (config.dbPassword() != null) credentials.setProperty("password", config.dbPassword());
        }
        return DriverManager.getConnection(config.dbUrl(), credentials);
    }

    static boolean postgres(Connection connection) throws SQLException {
        return connection.getMetaData().getDatabaseProductName().equals("PostgreSQL");
    }

    public static void initialize(Connection connection) throws SQLException {
        try (var statement = connection.createStatement()) {
            statement.execute(InventoryQueries.CREATE_TABLE);
            String id = postgres(connection) ? "BIGINT GENERATED ALWAYS AS IDENTITY" : "INTEGER";
            statement.execute(InventoryQueries.CREATE_HISTORY.formatted(id));
            statement.execute("CREATE INDEX IF NOT EXISTS scan_history_barcode ON scan_history(barcode, event_id)");
            statement.execute("CREATE INDEX IF NOT EXISTS scan_history_station ON scan_history(transport, scanner_id, event_id)");
        }
    }
}
