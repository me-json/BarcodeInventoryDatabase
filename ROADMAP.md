# Waterfront Inventory roadmap

The garage workflow is the baseline. Select a container, scan items, then find them through the existing Datasette lookup. Keep those steps stable through deployment changes.

| Phase | Scope | Status |
| --- | --- | --- |
| 1–3 | Repository cleanup, environment configuration and regression tests | Complete |
| 4 | SQLite and PostgreSQL in one JAR | Complete |
| 5 | Configurable log levels and stdout logging | Complete |
| 5.5 | GitHub Actions verification for both databases | Configured |
| 6 | Automatic scanner identity and independent selections | Implemented for MQTT |
| 7 | Embedded and external MQTT with JSON and plain text | Tested locally, physical scanner verification pending |
| 8 | Serial and HTTP scan inputs | Implemented locally, virtual serial port tested |
| 8.5 | Transactional scan history on SQLite and PostgreSQL | Tested locally |
| 8.75 | Version checks and explicit migrations | Tested locally on both engines |
| 9 | Unified dashboard with search, movement history, exports and live activity | Implemented locally, production parity pending |
| 9.5 | Optional YAML container groups and outcome analytics | Local implementation, business validation pending |
| 10 | Versioned Docker images and GHCR publication | Implemented, verify release workflow before deployment |
| 10.5 | Unified YAML, named secrets and legacy configuration compatibility | Implemented |
| 11 | Ansible deployment and rollback | Next |

Keep Datasette until the unified dashboard passes lookup and export checks. Use [scan history](ARCHITECTURE.md#investigation-and-history) to distinguish confirmations from moves.

## Future administrative operations

Phase 9 stays read-only. A future deployment could explicitly enable an administrative interface for authenticated administrators. Everyday scanning would stay unchanged.

- Allow manual item moves, bulk moves and corrections. Apply the same inventory rules as scanner moves and record each affected item, previous and new container, administrator, time and source in the audit history.
- Allow administrators to rename a container's display label while preserving its physical barcode. Record label changes separately from item moves.
- Preserve original scan records when correcting mistakes. Keep history deletion out of the web interface.

## Future barcode support

BarcodeProcessor now owns the configurable prefix rule with C/I defaults, including CSOLD and rejection of unknown prefixes. HTTP, serial and MQTT all use this rule.

A registry of container codes remains a future option. In registry mode, define how unregistered codes, typos and products sharing a UPC should be handled before enabling writes.

## Acceptance criteria

- **Garage compatibility** — use the existing NETUM settings. Scan a container, scan several items, select another container and rescan one item. Search by partial SKU at the existing URL and confirm the new location. Verify CSOLD, CSV and JSON exports. No new operator login or extra scan should be required.
- **Identity** — verify stable and distinct embedded client IDs. In external mode verify separate topics and publish permissions. Scanner metadata and operator accounts remain optional future work.
- **MQTT** — test the real NETUM scanner, authentication, reconnects and message ordering. Accept objects with a string `msg`, JSON strings and plain text. Reject malformed payloads without stopping the listener.
- **Other inputs** — feed serial and HTTP scans through the same processor. Confirm whether each USB scanner uses a serial port or emulates a keyboard.
- **Shared PostgreSQL** — run two Java instances with distinct scanner streams. Verify independent selections and consistent results when both move the same item. Ensure each scan is handled once during normal routing.
- **Optional inputs** — test serial-only and HTTP-only startup with no MQTT credentials. Test embedded and external MQTT separately.
- **Movement history** — verify initial placement, repeats, transfers, rollback and concurrent updates. Retain NO_CONTAINER in SQL and route invalid inputs to operational logs.
- **Dashboard** — preserve partial search, lookup links and exports. Check live scans from separate stations, distinguish repeated scans from moves and compare the results against Datasette.
- **Release** — build a versioned image, test it with a database copy and the existing Datasette metadata and static assets, and rehearse rollback before cutover.

## Deployment safeguards

Follow the [migration contract](MIGRATIONS.md) during release rehearsals and Ansible upgrades. Test rollback with a database copy.

## Optional scanner identity

Evaluate opt-in external MQTT identity from a payload id for shared topics. Treat it as self-reported. External mode currently uses the topic.

## PostgreSQL migration

Production migration can be scheduled separately. Rehearse the import, check barcode lengths and timestamp interpretation, compare every item assignment, and validate the existing lookup URL. Pause writes for the final copy and define how to reconcile new scans if rolling back. Evaluate HA and connection pooling against the actual workload.
