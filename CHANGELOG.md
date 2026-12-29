# Changelog

## 1.1.0

- Added opt-in unified YAML with named secret references, nested inputs and inline analytics. Environment-only deployments remain supported. No schema change.
- Health probes and database commands use the same configuration source as startup.

## 1.0.0

- Added multi-platform GHCR packaging, a non-root Compose deployment, health checks, persistence and migration smoke tests.

- Added an optional read-only inventory dashboard with live activity, history, filtered exports and an isolated demo.

- Added optional YAML-defined container groups and read-only analytics. No schema changes required for reporting.

- Numeric inventory searches match only SKUs. Container filtering accepts numeric shortcuts and ignores case and surrounding whitespace.

### Upgrade requirements

- Run [database preflight](MIGRATIONS.md) before startup. Added --db-status and --migrate. Existing unversioned databases now block startup.

- Replace `INVENTORY_DB` with `DB_URL`. Prefix the existing SQLite path with `jdbc:sqlite:`. See [deployment](DEPLOYMENT.md).
- Provide MQTT host, username and password through the environment. The external Mosquitto subscriber is still required.
- Serial input is opt-in through `SERIAL_PORT`. External MQTT uses a bundled Java client. Review the topic filter before using a shared broker because plain text barcodes are accepted.

### Changes

- Added transactional scan history for selections, assignments, moves, confirmations and items scanned without a selection. Existing inventory is preserved. Review the [upgrade notes](DEPLOYMENT.md#scan-history-upgrade) before deployment.

- Added authenticated HTTP scans, CR/LF-delimited serial input and separate selections across transports.

- Added optional `ITEM_PREFIX` and `CONTAINER_PREFIX` settings with backward-compatible defaults.

- Centralized barcode classification and validation in BarcodeProcessor so future inputs share the same rules.

- Added optional embedded MQTT with configurable accounts and independent client ID selections. External mode isolates selections by published topic.
- Added normalized scan events and support for NETUM JSON, JSON strings and plain text.
- Added GitHub Actions verification on pushes and pull requests with an isolated PostgreSQL service and checks for skipped database suites.

- Added PostgreSQL support alongside SQLite, with shared assignment tests.
- Added configurable console logging. Failed assignments no longer produce a success message. External MQTT attempts to reconnect after connection loss.
- Added environment validation and regression tests. Empty scans no longer interrupt processing.
- Renamed the Maven artifact to `waterfront-inventory` and removed generated artifacts from version control.
