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

## Planned architecture

### Stations and identity

Give each scanner a stable ID independent of its location, login and transport. A deployment-owned registry maps each scanner to a site, input and credential reference. Store secrets separately. A scanner can move between sites or rotate credentials without losing its history.

- Embedded MQTT can associate an authenticated login with an allowed scanner. For external MQTT, require a broker-enforced mapping such as a distinct publish topic per scanner. The current subscriber sees topic and payload. Its own login does not identify the publisher.
- Map HTTP credentials and configured serial ports to the same scanner IDs. Treat a claimed identity in a payload as unverified.
- Keep an optional operator identity separate. A device login alone cannot establish who held it. A future identity provider could supply an authenticated operator ID without changing barcode rules. No identity provider is required.

### Registration contract for phase 6

Register each scanner once with a stable ID and site. Put protocol-specific credentials under the relevant listener configuration. The following is a design example, not a supported configuration file yet.

```yaml
scanners:
  garage:
    site: home
  packing:
    site: warehouse

mqtt:
  mode: embedded
  users:
    - username: scanner
      password_env: GARAGE_SCANNER_PASSWORD
      scanner: garage

http:
  clients:
    - scanner: packing
      token_env: PACKING_SCANNER_TOKEN
```

Require a unique login per embedded MQTT scanner. Preserve the existing garage device settings and topic during cutover. Bind an accepted publish to its authenticated connection. A shared login cannot distinguish two devices. Reject duplicate credential mappings and unknown scanner references at startup.

For HTTP, send a per-scanner bearer token over HTTPS to `POST /api/scans`. Resolve the station from the credential before accepting a scan. Reject missing or invalid tokens and conflicting identity claims without changing selection or inventory. Keep tokens out of URLs, logs and dashboard JavaScript. A serial input uses a configured device-to-scanner binding. Enable only configured listeners.

### Concurrent stations

Process each scanner's events in order with its own selected container. Assign each scanner to one active consumer so two subscribers cannot process the same stream independently. On restart or handoff require a fresh container selection unless session recovery is explicitly designed.

For separate Java processes on different machines, use a shared PostgreSQL database. Keep SQLite local to a single deployment. Serialize competing assignments for the same item, including first insertion. A transaction must determine the actual previous container under that protection. Test competing writers before enabling multiple nodes.

### Investigation and history

Support the same movement history and lookup queries on SQLite and PostgreSQL. Keep the inventory row for fast current lookups. Add an append-only movement record for each initial placement and actual change, in the same transaction as the inventory update. Capture event ID, item, previous and new container, scanner ID, site at scan time, input type, server timestamp in UTC and verified operator ID when available. Preserve per-item ordering across writers. Never infer prior movements from the current timestamp.

A repeated scan into the same container confirms placement without counting as a move. For example, A → A → B is one transfer after the initial placement. Distinguish transport retries using stable source event IDs where available. A barcode alone cannot identify a retry.

Keep diagnostic scan activity separate from durable movements. A short-lived feed can show container selections, repeats and rejected scans with outcomes. Decide retention before storing every attempt. Avoid raw payloads and credentials. Show a successful move only after commit. A failed transaction must leave neither a changed assignment nor a successful movement record.

### Unified inventory dashboard

The intended replacement for Datasette combines partial item and container search, current assignments, CSV/JSON export, item history and live station activity. Preserve the existing lookup URL and familiar search-first workflow. Read committed changes from all nodes so the dashboard works regardless of which node handled a scan. If live activity uses only local events, label its scope. Grafana remains for operations. Keep Datasette until lookup parity is verified.

### Extension points

Keep barcode classification separate from transport parsing. Preserve I/C defaults and existing values such as CSOLD. Consider alternate identification rules or a parent-container relationship only when needed. Startup only creates a missing table. Future changes require a tested migration. PostgreSQL enforces the 50-character barcode limit.
