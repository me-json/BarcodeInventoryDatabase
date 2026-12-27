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

    public static void initialize(Connection connection) throws SQLException {
        try (var statement = connection.createStatement()) {
            statement.execute(InventoryQueries.CREATE_TABLE);
        }
    }
}
