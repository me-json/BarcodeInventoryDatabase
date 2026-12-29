# Waterfront Inventory

Waterfront Inventory records which container holds each item. The Java app accepts scans over MQTT, HTTP and serial and stores the latest assignment in SQLite or PostgreSQL.

[Roadmap](ROADMAP.md) · [Architecture and decisions](ARCHITECTURE.md) · [Development and tests](CONTRIBUTING.md) · [Deployment](DEPLOYMENT.md) · [Changelog](CHANGELOG.md)

## Docker quick start

For a new, empty installation with Docker Compose 2.30+ run from this checkout

```sh
docker compose --env-file /dev/null up -d --wait
```

Open [Inventory](http://127.0.0.1:8099). Scanners start disabled. The container stores SQLite in a persistent named volume. To enable inputs, copy runtime.env.example to runtime.env and follow the [deployment handoff](DEPLOYMENT.md#container-deployment). Existing installations must run database preflight before startup. Use a separate Compose project for experimentation.

## One application file

Set `WATERFRONT_CONFIG=/config/waterfront.yaml` in runtime.env to use [unified YAML](waterfront.example.yaml). Supply only named secrets alongside it. The [deployment guide](DEPLOYMENT.md#unified-application-configuration) covers inputs, analytics and upgrades. Leave the selector unset to use the environment-only examples below. No scanner IDs belong in either configuration.

## Build

Use JDK 17 and Maven 3.8 or newer. From the repository root, run

```sh
mvn clean package
```

Maven compiles the Java files directly under `src/` and bundles the dependencies into `target/waterfront-inventory-1.0-SNAPSHOT.jar`. The Shade plugin sets the entry point to `Main`.

## Try the dashboard

With a JDK installed, run these commands from the repository root.

```sh
mvn package
sh demo/run.sh 8099
```

Open [the local demo](http://127.0.0.1:8099/). Digits alone search SKU substrings. Text such as c021 searches both columns. The container field accepts 21, 021 or c021 for C021 and narrows the SKU results. Search for 93, open I000093 and compare the move with the confirmation. Try CSOLD or filter scan history by action. Export downloads every matching row. The demo creates a fresh temporary SQLite file, starts with 1,250 synthetic items and simulates one scan every seven seconds. It ignores production configuration. Stop with Ctrl+C. An optional second argument supplies a local JPEG or PNG logo.

For the regular service, set DASHBOARD_PORT to enable the read-only interface. DASHBOARD_BIND defaults to 127.0.0.1. DASHBOARD_LOGO optionally points to a JPEG or PNG. See [deployment guidance](DEPLOYMENT.md#dashboard) before exposing the port.

## Optional analytics

Open Analytics in the demo for a snapshot of occupancy, inventory age, scan volume, transitions and time to each configured outcome. Click Refresh to recalculate. The sample uses storage, sales, returns and disposal. Copy [analytics.example.yaml](analytics.example.yaml), edit groups and point ANALYTICS_FILE at your copy to enable reports on a regular dashboard. See [metric definitions](ARCHITECTURE.md#optional-analytics) and [deployment](DEPLOYMENT.md#analytics-configuration).

## Tests

[Inventory tests](.github/workflows/test.yml) runs Maven verification on pushes and pull requests using Java 17, SQLite and a temporary PostgreSQL 17 service. CI does not deploy the application.

Run `mvn test` to check scan handling, SQLite schema initialization and configuration validation. Tests use isolated temporary databases. Tests use synthetic settings and require no broker or `.env` file.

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

Startup initializes empty storage only. Before upgrading, follow the [database lifecycle guide](MIGRATIONS.md). Unversioned databases require manual review. Switching URLs does **not** transfer records. The current Datasette deployment reads the SQLite file directly. Keep production on SQLite until the data and lookup page can move together.

## Run locally

The sample starts an embedded broker on loopback port 18883. No external broker or Mosquitto executable is needed. These are development credentials.

Copy `.env.example` to `.env` once. In IntelliJ, run `Main` with the repository root as the working directory and select `.env` in the environment variables field. Java reads the process environment directly. For a shell run with the supplied development values, use

```sh
set -a
. ./.env
set +a
java -jar target/waterfront-inventory-1.0-SNAPSHOT.jar
```

## MQTT modes

| MQTT_MODE | Scanner selection key | Settings |
| --- | --- | --- |
| embedded | Publisher client ID | `MQTT_BIND` defaults to loopback. Use stable, unique client IDs. |
| external | Exact published topic | Set `MQTT_HOST` and the subscriber login. Each scanner needs its own topic for independent selection. |
| disabled | None | Run other configured inputs. With no inputs or dashboard, initialize the database and exit. |

Without a mode, an existing `MQTT_HOST` selects external mode for compatibility. Otherwise MQTT stays disabled. The port defaults to 1883. Set `MQTT_TOPIC` to a dedicated scan topic or filter. The compatibility default is `#`, which accepts every matching scan-like message on the broker.

Use `MQTT_USERNAME` and `MQTT_PASSWORD` for a single account. Embedded mode also supports one pair per device. Suffixes pair configuration values and do not identify devices. For example, supply these through the deployment environment in place of the sample account.

```dotenv
MQTT_USERNAME_GARAGE=garage
MQTT_PASSWORD_GARAGE=replace-with-garage-secret
MQTT_USERNAME_OFFICE=office
MQTT_PASSWORD_OFFICE=replace-with-office-secret
```

**Embedded accounts load once at startup.** Adding or removing an account or rotating a password requires restarting Waterfront with the updated environment. This disconnects scanners and clears container selections. To manage scanner accounts while Waterfront stays running, choose an external broker that supports live account changes.

No client IDs need to be registered. Prefer separate logins for revocation. Devices sharing a login still need distinct client IDs. External mode can subscribe to `inventory/+` once for publishers using `inventory/garage` and `inventory/office`. See [deployment](DEPLOYMENT.md) for permissions and networking.

Press Ctrl+C to stop.

## Optional HTTP and serial inputs

Enable either or both alongside MQTT. Set `MQTT_MODE=disabled` for standalone use. Omit `HTTP_PORT` and `SERIAL_PORT` to leave both off.

### HTTP

Set `HTTP_PORT=8080` and supply a unique, high-entropy `HTTP_TOKEN_<station>` for each scanner. The suffix identifies the station. The server listens on loopback by default. Use HTTPS through a reverse proxy for network clients. Send scans in order, waiting for each response before sending the next.

With the same test token available in the client shell, these requests select a container and assign an item.

```sh
curl -H "Authorization: Bearer $HTTP_TOKEN_PACKING" -H 'Content-Type: text/plain' --data 'C001' http://127.0.0.1:8080/api/scans
curl -H "Authorization: Bearer $HTTP_TOKEN_PACKING" -H 'Content-Type: application/json' --data '{"barcode":"I001"}' http://127.0.0.1:8080/api/scans
```

A successful POST returns 200 with `{"result":"SELECTED"}` or `{"result":"ASSIGNED"}`. Send UTF-8 text or a JSON object containing only a barcode string. Errors include malformed input (400), invalid credentials (401), no selection (409), body over 4096 bytes (413), unsupported media type (415), invalid barcode (422) and failed write (500).

### Serial

Set `SERIAL_PORT` to one device per process, such as `COM3` or `/dev/ttyUSB0`. The default is 9600 baud, 8N1, no flow control. Override speed with `SERIAL_BAUD`. Configure the scanner for serial output with CR, LF or CRLF termination. Keyboard-only USB scanners need a separate adapter. After a disconnect, reconnect the scanner and restart the app.

## Logging

Set `LOG_LEVEL` to `TRACE`, `DEBUG`, `INFO` (default), `WARN`, `ERROR` or `OFF`. Timestamped application logs go to stdout. INFO includes container and item identifiers. Use WARN to suppress routine scans. The listener omits raw MQTT messages. Subscriber diagnostics and uncaught exceptions go to stderr independently of the log level.

A failed assignment is logged and scanning continues. Configure retention and forwarding outside Java.

## Barcode prefixes

`ITEM_PREFIX` defaults to `I` and `CONTAINER_PREFIX` to `C`. Matching is case-sensitive. For example, set them to `SKU` and `BIN` to assign `SKU005` to `BIN001`. Full codes are stored unchanged. Neither prefix can be blank or start with the other. Existing labels such as `CSOLD` require a matching prefix.

## Scan an item

1. Scan a container, for example `C001`.
2. Scan one or more items, for example `I042`. Each item goes into the selected container.
3. To move an item, scan another container and then scan the item again.

Each scanner keeps its selection until another container is selected or Java restarts. Reconnecting with the same identity retains the selection. Select a container again when replacing a scanner. Items scanned before selection are ignored.

Publish non-retained messages. Accepted formats include NETUM JSON such as `{"msg": "C001"}`, JSON strings such as `"C001"`, and plain text such as `C001`. The shared barcode processor accepts codes with the configured prefixes up to 50 characters.

To check the result with the SQLite CLI, run

```sh
sqlite3 "${DB_URL#jdbc:sqlite:}" 'SELECT item_barcode, container_barcode, last_updated FROM inventory;'
```

Each item has one row. Moving it updates its container and timestamp in place.

## Investigate an item

Run this read-only query in SQLite or PostgreSQL to see an item’s recorded scans, newest first.

```sql
SELECT event_id, scanned_at, scanner_id, transport, action,
       previous_container, new_container
FROM scan_history
WHERE barcode = 'I000154'
ORDER BY event_id DESC;
```

| Action | Meaning |
| --- | --- |
| SELECTED | A scanner selected a container. Search by container barcode to see selections. |
| ASSIGNED | An item received its first known assignment or previously had no container. |
| CONFIRMED | An item was scanned again into its current container. |
| MOVED | The item changed containers. |
| NO_CONTAINER | An item was scanned before selecting a container. Inventory stayed unchanged. |

To see only transfers, add `AND action = 'MOVED'` before `ORDER BY`. For all scans involving a box, use `WHERE barcode = 'C001' OR previous_container = 'C001' OR new_container = 'C001'`. Repeated assignments refresh `last_updated`. History starts when this version begins processing scans.

## Source guide

- `Dashboard.java` serves the read-only API and the browser files in `resources/web`.

- `Config.java` validates environment settings.
- `Main.java` manages the connection lifetime and starts the MQTT listener.
- `Database.java` connects through JDBC.
- `Schema.java` checks compatibility and applies numbered SQL files from `resources/db`.
- `ScanHistory.java` commits inventory changes and scan outcomes together.
- `InputConfig.java` configures optional HTTP and serial inputs.
- `ScanHttpServer.java` authenticates scan requests.
- `SerialScanner.java` assembles delimited serial scans.
- `InventoryBroker.java` hosts embedded MQTT and authenticates clients.
- `MqttBarcodeListener.java` subscribes externally and normalizes both modes into `ScanEvent.java`.
- `BarcodeProcessor.java` tracks the selected container and handles scans.
- `InventoryQueries.java` defines inventory and history queries.
