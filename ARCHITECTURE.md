# Architecture and decisions

## Current scan path

```text
Embedded Moquette → publisher client ID ─┐
HTTP bearer token → station suffix ──────┤
Serial            → port name ───────────┤
External Paho     → exact topic ─────────┴→ ScanEvent → BarcodeProcessor → JDBC
```

Datasette currently reads the SQLite file independently.

## Decisions in use

| Decision | Reason and trade-off |
| --- | --- |
| Normalize payloads in the listener | Gson reads JSON objects and strings. Plain barcodes follow the same validation. Each ScanEvent carries scanner ID, barcode and receipt time. |
| Use parameterized JDBC statements | Keep the current assignment in inventory and append each recognized scan to scan_history within the same transaction. |
| Serialize scan processing per instance | A synchronized processor protects the shared JDBC connection and per-scanner selections. Embedded interception uses a single worker. Different processes still coordinate through the database. |
| Choose the driver through the JDBC URL | The same JAR runs on both engines. Maven Shade must merge JDBC service registrations. SQLite remains the garage deployment until the presentation layer is ready. |
| Read settings from the process environment | IntelliJ and deployment tooling can supply different values. Java does not load dotenv files. Restart after changing credentials. |

## Verification and deployment

GitHub Actions uses ephemeral databases to exercise the same scanner rules on both engines. CI needs no production credentials or network access to a deployment. The hosting environment owns rollout, backups, log retention and rollback. See the [deployment guide](DEPLOYMENT.md).

## Scanner identity and future extensions

### Stations and identity

The implemented MQTT selection key is the publisher client ID in embedded mode and the concrete topic in external mode. Identity is discovered from the transport. No registry, IP address or location is required. Credentials authorize access. Client IDs are self-reported, so a scan cannot establish who operated the device. Duplicate client IDs may disconnect one another and reuse the same selection. Unique logins help revoke access but do not bind a device to an ID.

An optional future registry could add friendly names and locations. Leave operator identity separate for future identity provider integration.

HTTP and serial are implemented. Selection keys include the transport so matching station names stay independent. For network clients, use a TLS proxy and send a per-scanner bearer token over HTTPS to `POST /api/scans`. Resolve the station from the credential before accepting a scan. Reject missing or invalid tokens and conflicting identity claims without changing selection or inventory. Keep tokens out of URLs, logs and dashboard JavaScript. A serial input uses a configured device-to-scanner binding. Enable only configured listeners.

### Concurrent stations

Process each scanner's events in order with its own selected container. Assign each scanner to one active consumer so two subscribers cannot process the same stream independently. Selections survive reconnects in the same process. Require a fresh selection after restart or handoff to another instance.

### Investigation and history

The scanner processor owns the JDBC transaction. An insert with conflict handling arbitrates concurrent first placements. SQLite takes its write lock on this first write. PostgreSQL locks an existing item with `SELECT ... FOR UPDATE` before reading its previous container. Both engines update the item and append the outcome together. A failed history write rolls back the assignment. Container selection changes in memory only after commit.

Each row contains a generated event ID, application receipt time in UTC, transport, scanner ID, barcode, outcome and applicable container values. The nullable principal identifies an embedded MQTT login or HTTP token alias. Serial and external MQTT have no verified publisher principal. No operator identity is inferred. Use unique scanner names across deployments for attribution.

Event IDs order changes to the same item. Concurrent transactions for different items can commit out of sequence. A repeat is recorded as CONFIRMED and could be a retry. Scans alone cannot prove physical placement. Only scans received and committed by this application are covered. Direct database edits, downtime and earlier movements are outside the history. Invalid inputs, authentication failures and failed writes belong in operational logs. The application appends history without automatic expiry. Database administrators can still modify it.

### Unified inventory dashboard

The intended replacement for Datasette combines partial item and container search, current assignments, CSV/JSON export, item history and live station activity. Preserve the existing lookup URL and familiar search-first workflow. Read committed changes from all nodes so the dashboard works regardless of which node handled a scan. If live activity uses only local events, label its scope. Grafana remains for operations. Keep Datasette until lookup parity is verified.

### Extension points

Adapters decode the payload. BarcodeProcessor.classifyBarcode validates length and control characters and classifies the code once as container, item or invalid. A future registry could replace that rule without changing the adapters. Config validates non-overlapping, case-sensitive prefixes at startup. Defaults preserve I/C and CSOLD. Consider alternate identification rules or a parent-container relationship only when needed. Startup only creates a missing table. Future changes require a tested migration. PostgreSQL enforces the 50-character barcode limit.
