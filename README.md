# Waterfront Inventory

Waterfront Inventory records which container holds each item. The Java app reads barcode scans from MQTT and stores the latest assignment in SQLite.

## Build

Use JDK 17 and Maven 3.8 or newer. From the repository root, run

```sh
mvn clean package
```

Maven compiles the Java files directly under `src/` and bundles the dependencies into `target/waterfront-inventory-1.0-SNAPSHOT.jar`. The Shade plugin sets the entry point to `Main`.

## Tests

Run `mvn test` to check scan handling, SQLite schema initialization and configuration validation. Each scan test uses a fresh in-memory SQLite database. Tests use synthetic settings and require no broker or `.env` file.

## Run locally

Install the Mosquitto client tools and put `mosquitto_sub` on your PATH. Start a separate development broker on loopback port 18883 with the sample credentials, or adjust the local settings to match your test broker. The app subscribes to `#` and prints incoming messages.

Copy `.env.example` to `.env` once. In IntelliJ, run `Main` with the repository root as the working directory and select `.env` in the environment variables field. Java reads the process environment directly. For a shell run with the supplied development values, use

```sh
set -a
. ./.env
set +a
java -jar target/waterfront-inventory-1.0-SNAPSHOT.jar
```

Startup requires `INVENTORY_DB` (a writable SQLite path), `MQTT_HOST`, `MQTT_USERNAME` and `MQTT_PASSWORD`. The optional `MQTT_PORT` defaults to 1883. Configuration is validated before opening SQLite.

Keep production credentials outside Git. The current subscriber still receives the password as a command-line argument. A deployment previously setting only `INVENTORY_DB` must also supply the broker settings before upgrading.

Startup creates the inventory table if needed. Press Ctrl+C to stop.

## Scan an item

1. Scan a container, for example `C001`.
2. Scan one or more items, for example `I042`. Each item goes into the selected container.
3. To move an item, scan another container and then scan the item again.

The selection lasts until another container is scanned or the app restarts. All topics share one selection. An item scanned before a container is selected is ignored.

The MQTT listener looks for the literal text `"msg":"`. Example payloads are `{"msg":"C001"}` followed by `{"msg":"I042"}`. Spaces around the colon prevent a match.

To check the result with the SQLite CLI, run

```sh
sqlite3 "$INVENTORY_DB" 'SELECT item_barcode, container_barcode, last_updated FROM inventory;'
```

Each item has one row. Moving it updates its container and timestamp in place.

## Source guide

- `Config.java` validates environment settings.
- `Main.java` opens SQLite and starts the MQTT listener.
- `MqttBarcodeListener.java` reads messages from the Mosquitto subprocess.
- `BarcodeProcessor.java` tracks the selected container and handles scans.
- `InventoryQueries.java` defines the schema and SQL statements.
