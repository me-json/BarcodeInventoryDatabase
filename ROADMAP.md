# Waterfront Inventory roadmap

The garage workflow is the baseline. Select a container, scan items, then find them through the existing Datasette lookup. Keep those steps stable through deployment changes.

| Phase | Scope | Status |
| --- | --- | --- |
| 1–3 | Repository cleanup, environment configuration and regression tests | Complete |
| 4 | SQLite and PostgreSQL in one JAR | Complete |
| 5 | Configurable log levels and stdout logging | Complete |
| 5.5 | GitHub Actions verification for both databases | Configured |
| 6 | Scanner registration and independent container selections | Next |
| 7 | Embedded MQTT broker and payload parsing | Planned |
| 8 | Serial and HTTP scan inputs | Planned |
| 9 | Embedded inventory lookup with search and exports | Proposed |
| 10 | Versioned Docker images and GHCR publication | Planned |
| 11 | Ansible deployment and rollback | Planned |

Scan history and a live scan view are backlog ideas. Keep Datasette available until an alternative reproduces the existing lookup and export behavior.

## Acceptance criteria

- **Logging** — distinguish failed writes from successful assignments. Keep credentials out of logs. Leave collection and retention to the host.
- **Multiple locations** — add a station through configuration. Interleave scans from two stations and prove their container selections stay independent.
- **MQTT** — test the real NETUM scanner, authentication, reconnects and message ordering. Accept objects with a string `msg`, JSON strings and plain text. Reject malformed payloads without stopping the listener.
- **Other inputs** — feed serial and HTTP scans through the same processor. Confirm whether each USB scanner uses a serial port or emulates a keyboard.
- **History and live view (backlog)** — record station, time, barcode and outcome. Show confirmed assignments only after the database write succeeds. Decide how long to keep events.
- **Release** — build a versioned image, test it with a database copy and the existing Datasette metadata and static assets, and rehearse rollback before cutover.

## PostgreSQL migration

Production migration can be scheduled separately. Rehearse the import, check barcode lengths and timestamp interpretation, compare every item assignment, and validate the existing lookup URL. Pause writes for the final copy and define how to reconcile new scans if rolling back. Evaluate HA and connection pooling against the actual workload.
