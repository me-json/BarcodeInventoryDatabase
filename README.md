# Waterfront Inventory

Waterfront Inventory records which container holds each item. The Java app reads barcode scans from MQTT and stores the latest assignment in SQLite or PostgreSQL.

[Roadmap](ROADMAP.md) · [Architecture and decisions](ARCHITECTURE.md) · [Development and tests](CONTRIBUTING.md) · [Deployment](DEPLOYMENT.md) · [Changelog](CHANGELOG.md)

## Build

Use JDK 17 and Maven 3.8 or newer. From the repository root, run

```sh
mvn clean package
```

Maven compiles the Java files directly under `src/` and bundles the dependencies into `target/waterfront-inventory-1.0-SNAPSHOT.jar`. The Shade plugin sets the entry point to `Main`.

## Tests

[Inventory tests](.github/workflows/test.yml) runs Maven verification on pushes and pull requests using Java 17, SQLite and a temporary PostgreSQL 17 service. CI does not deploy the application.

Run `mvn test` to check scan handling, SQLite schema initialization and configuration validation. Each scan test uses a fresh in-memory SQLite database. Tests use synthetic settings and require no broker or `.env` file.

For the PostgreSQL suite, see [development and tests](CONTRIBUTING.md).

## Choose a database

**Upgrading an existing launch command** — replace `INVENTORY_DB=/path/inventory.db` with `DB_URL=jdbc:sqlite:/path/inventory.db` pointing to the same file. The old variable is no longer read. Verify the path before starting because SQLite can create an empty database at a new path.

Choose one configuration. The local default uses SQLite.

```dotenv
DB_URL=jdbc:sqlite:./inventory-dev.db
```

For PostgreSQL, provision the database first. Supply credentials separately when required by the server.

```dotenv
DB_URL=jdbc:postgresql://localhost:5432/inventory
DB_USERNAME=inventory
DB_PASSWORD=replace-with-local-password
```

The app creates the inventory table if missing. Switching URLs does **not** transfer records. The current Datasette deployment reads the SQLite file directly. Keep production on SQLite until the data and lookup page can move together.

## Run locally

Install the Mosquitto client tools and put `mosquitto_sub` on your PATH. Start a separate development broker on loopback port 18883 with the sample credentials, or adjust the local settings to match your test broker. The app subscribes to `#` and extracts barcode messages.

Copy `.env.example` to `.env` once. In IntelliJ, run `Main` with the repository root as the working directory and select `.env` in the environment variables field. Java reads the process environment directly. For a shell run with the supplied development values, use

```sh
set -a
. ./.env
set +a
java -jar target/waterfront-inventory-1.0-SNAPSHOT.jar
```

Startup requires `DB_URL`, `MQTT_HOST`, `MQTT_USERNAME` and `MQTT_PASSWORD`. The optional `MQTT_PORT` defaults to 1883. Configuration is validated before connecting.

Keep production credentials outside Git. The current subscriber still receives the password as a command-line argument. A deployment previously setting only `INVENTORY_DB` must also supply the broker settings before upgrading.

Press Ctrl+C to stop.

## Logging

Set `LOG_LEVEL` to `TRACE`, `DEBUG`, `INFO` (default), `WARN`, `ERROR` or `OFF`. Timestamped application logs go to stdout. INFO includes container and item identifiers. Use WARN to suppress routine scans. The listener omits raw MQTT messages. Subscriber diagnostics and uncaught exceptions go to stderr independently of the log level.

A failed assignment is logged and scanning continues. A nonzero subscriber exit stops the application with an error. Configure retention and forwarding outside Java.

## Scan an item

1. Scan a container, for example `C001`.
2. Scan one or more items, for example `I042`. Each item goes into the selected container.
3. To move an item, scan another container and then scan the item again.

The selection lasts until another container is scanned or the app restarts. All topics share one selection. An item scanned before a container is selected is ignored.

The MQTT listener looks for the literal text `"msg":"`. Example payloads are `{"msg":"C001"}` followed by `{"msg":"I042"}`. Spaces around the colon prevent a match.

To check the result with the SQLite CLI, run

```sh
sqlite3 "${DB_URL#jdbc:sqlite:}" 'SELECT item_barcode, container_barcode, last_updated FROM inventory;'
```

Each item has one row. Moving it updates its container and timestamp in place.

## Source guide

- `Config.java` validates environment settings.
- `Main.java` manages the connection lifetime and starts the MQTT listener.
- `Database.java` connects through JDBC and initializes the inventory table.
- `MqttBarcodeListener.java` reads messages from the Mosquitto subprocess.
- `BarcodeProcessor.java` tracks the selected container and handles scans.
- `InventoryQueries.java` defines the schema and SQL statements.
