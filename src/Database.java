import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.Properties;

public final class Database {
    private Database() {}

    public static Connection connect(Config config) throws SQLException {
        return connect(config.dbUrl(), config.dbUsername(), config.dbPassword(), false);
    }

    static Connection connect(String url, String user, String password, boolean inspect) throws SQLException {
        Properties credentials = new Properties();
        if (url.startsWith("jdbc:postgresql:")) {
            if (user != null) credentials.setProperty("user", user);
            if (password != null) credentials.setProperty("password", password);
        } else if (inspect) {
            var sqlite = new org.sqlite.SQLiteConfig();
            sqlite.setReadOnly(true);
            credentials = sqlite.toProperties();
        }
        return DriverManager.getConnection(url, credentials);
    }

    static boolean postgres(Connection connection) throws SQLException {
        return connection.getMetaData().getDatabaseProductName().equals("PostgreSQL");
    }

    public static void initialize(Connection connection) throws SQLException {
        var result = Schema.run(connection, Schema.Operation.START);
        if (result.state() != Schema.State.CURRENT) {
            throw new SQLException("Schema " + result.state() + ". Run --db-status and consult MIGRATIONS.md");
        }
    }
}
