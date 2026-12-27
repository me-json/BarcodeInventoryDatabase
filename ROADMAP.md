# Waterfront Inventory roadmap

The garage workflow is the baseline. Select a container, scan items, then find them through the existing Datasette lookup. Keep those steps stable through deployment changes.

| Phase | Scope | Status |
| --- | --- | --- |
| 1–3 | Repository cleanup, environment configuration and regression tests | Complete |
| 4 | SQLite and PostgreSQL in one JAR | Complete |
| 5 | Configurable log levels and stdout logging | Complete |
| 5.5 | GitHub Actions verification for both databases | Configured |
| 6 | Scanner registry, credential bindings and independent container selections | Next |
| 7 | Optional embedded or external MQTT and payload parsing | Planned |
| 8 | Serial and HTTP scan inputs | Planned |
| 8.5 | Transactional SQL movement history on SQLite and PostgreSQL | Planned |
| 9 | Unified dashboard with search, movement history, exports and live activity | Planned |
| 10 | Versioned Docker images and GHCR publication | Planned |
| 11 | Ansible deployment and rollback | Planned |

Keep Datasette until the unified dashboard passes lookup and export checks. Before phase 9, decide the retention policy and migration for [movement history](ARCHITECTURE.md#investigation-and-history). Keeping every scan forever is optional.

## Acceptance criteria

- **Garage compatibility** — use the existing NETUM settings. Scan a container, scan several items, select another container and rescan one item. Search by partial SKU at the existing URL and confirm the new location. Verify CSOLD, CSV and JSON exports. No new operator login or extra scan should be required.
- **Registry** — reject unknown scanner references and ambiguous bindings. Unauthorized HTTP requests and unregistered MQTT publishers must not change any selection or inventory. Test the same scenario with interleaved scans at a second station.

- **Logging** — distinguish failed writes from successful assignments. Keep credentials out of logs. Leave collection and retention to the host.
- **Multiple locations** — add a station through configuration. Interleave scans from two stations and prove their container selections stay independent.
- **MQTT** — test the real NETUM scanner, authentication, reconnects and message ordering. Accept objects with a string `msg`, JSON strings and plain text. Reject malformed payloads without stopping the listener.
- **Other inputs** — feed serial and HTTP scans through the same processor. Confirm whether each USB scanner uses a serial port or emulates a keyboard.
- **Shared PostgreSQL** — run two Java instances with distinct scanner streams. Verify independent selections and consistent results when both move the same item. Ensure each scan is handled once during normal routing.
- **Identity** — register scanners through configuration, rotate credentials without changing scanner IDs, and verify topic permissions. Leave human login and identity provider integration for later.
- **Optional inputs** — test serial-only and HTTP-only startup with no MQTT credentials. Test embedded and external MQTT separately.
- **Movement history** — verify initial placement, repeats, transfers, rollback and concurrent updates. Decide which unsuccessful attempts to retain.
- **Dashboard** — preserve partial search, lookup links and exports. Check live scans from separate stations, distinguish repeated scans from moves and compare the results against Datasette.
- **Release** — build a versioned image, test it with a database copy and the existing Datasette metadata and static assets, and rehearse rollback before cutover.

## PostgreSQL migration

Production migration can be scheduled separately. Rehearse the import, check barcode lengths and timestamp interpretation, compare every item assignment, and validate the existing lookup URL. Pause writes for the final copy and define how to reconcile new scans if rolling back. Evaluate HA and connection pooling against the actual workload.
