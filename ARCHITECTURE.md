# Architecture and decisions

## Current scan path

```text
Scanner → external MQTT broker → mosquitto_sub → MqttBarcodeListener
                                                    ↓
                                            BarcodeProcessor
                                                    ↓
                                      JDBC → SQLite or PostgreSQL
```

The current presentation service reads SQLite independently. Java does not launch Datasette. The listener subscribes to all topics and extracts the barcode from compact JSON. One processor holds one selected container in memory. A restart clears that selection.

## Decisions in use

| Decision | Reason and trade-off |
| --- | --- |
| Keep parsing in the listener | Scanner-specific formats stay outside the assignment rules. The current string extractor is sensitive to whitespace. |
| Use parameterized JDBC statements | The schema has one table. Both engines support the existing upsert. An item barcode identifies one current assignment. Previous assignments are overwritten. |
| Use one connection per running application | The current listener processes scans sequentially. Concurrent inputs will require explicit ordering and connection ownership. |
| Choose the driver through the JDBC URL | The same JAR runs on both engines. Maven Shade must merge JDBC service registrations. SQLite remains the garage deployment until the presentation layer is ready. |
| Read settings from the process environment | IntelliJ and deployment tooling can supply different values. Java does not load dotenv files. The current Mosquitto subprocess receives a password argument. |

## Verification and deployment

GitHub Actions uses ephemeral databases to exercise the same scanner rules on both engines. CI needs no production credentials or network access to a deployment. The hosting environment owns rollout, backups, log retention and rollback. See the [deployment guide](DEPLOYMENT.md).

## Boundaries to revisit

A second scanner needs its own selection before sharing the processor. A proposed scan event carries station ID, barcode and receipt time. MQTT, serial and HTTP adapters could produce that event. An embedded broker would restart with the application, so verify scanner reconnection before retiring the external broker.

Startup only creates a missing table. Future schema changes, including audit history, need an explicit migration. PostgreSQL enforces the declared 50-character barcode limit. Check existing SQLite values before migration.
