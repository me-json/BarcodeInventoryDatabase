# Changelog

## Unreleased

### Upgrade requirements

- Replace `INVENTORY_DB` with `DB_URL`. Prefix the existing SQLite path with `jdbc:sqlite:`. See [deployment](DEPLOYMENT.md).
- Provide MQTT host, username and password through the environment. The external Mosquitto subscriber is still required.
- Direct serial input is no longer included. The current input is MQTT.

### Changes

- Added GitHub Actions verification on pushes and pull requests with an isolated PostgreSQL service and checks for skipped database suites.

- Added PostgreSQL support alongside SQLite, with shared assignment tests.
- Added configurable console logging. Failed assignments no longer produce a success message. Subscriber failures now propagate to the Java process.
- Added environment validation and regression tests. Empty scans no longer interrupt processing.
- Renamed the Maven artifact to `waterfront-inventory` and removed generated artifacts from version control.
