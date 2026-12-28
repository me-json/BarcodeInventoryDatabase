import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

@EnabledIfEnvironmentVariable(named = "TEST_POSTGRES_URL", matches = ".+")
class PostgresBarcodeProcessorTest extends BarcodeProcessorTest {
    @Override
    Config databaseConfig() {
        String url = System.getenv("TEST_POSTGRES_URL");
        if (!url.startsWith("jdbc:postgresql:")) {
            throw new IllegalArgumentException("Expected a PostgreSQL test URL");
        }
        return new Config(url, System.getenv("TEST_POSTGRES_USERNAME"),
                System.getenv("TEST_POSTGRES_PASSWORD"), "localhost", 1883, "test", "test", Config.Mode.EXTERNAL, "#", java.util.Map.of(), Config.Prefixes.DEFAULT);
    }
}
