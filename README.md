# Waterfront Inventory

Waterfront Inventory records which container holds each item. The Java app reads barcode scans from MQTT and stores the latest assignment in SQLite.

## Build

Use JDK 17 and Maven 3.8 or newer. From the repository root, run

```sh
mvn clean package
```

Maven compiles the Java files directly under `src/` and bundles the dependencies into `target/waterfront-inventory-1.0-SNAPSHOT.jar`. The Shade plugin sets the entry point to `Main`.

## Run locally

Install the Mosquitto client tools and make sure `mosquitto_sub` is on your PATH. Review the broker settings in `src/Main.java` before starting. The listener connects immediately, subscribes to `#`, and prints incoming messages.

**Before deployment**, rotate the broker credentials committed in the source and move them out of the code. The current listener also passes the password as a command-line argument.

Set `INVENTORY_DB` to a writable SQLite file in an existing directory. Without this variable, the app can create a file named `null`. The app reads the process environment directly and does not load a dotenv file.

```sh
export INVENTORY_DB="$PWD/inventory.db"
java -jar target/waterfront-inventory-1.0-SNAPSHOT.jar
```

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

- `Main.java` opens SQLite and starts the MQTT listener.
- `MqttBarcodeListener.java` reads messages from the Mosquitto subprocess.
- `BarcodeProcessor.java` tracks the selected container and handles scans.
- `InventoryQueries.java` defines the schema and SQL statements.
