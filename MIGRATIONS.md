# Database lifecycle

In file mode supply the same WATERFRONT_CONFIG mount and database secret as the service. Both database commands read database.url from that file, ignore legacy DB_URL and skip scanner credentials. They do not validate the complete service configuration.

In environment mode use the target release JAR with the same DB_URL, DB_USERNAME and DB_PASSWORD as the service. Both commands exit without starting scanner inputs. Use a dedicated PostgreSQL schema or SQLite file.

```sh
jar=target/waterfront-inventory-1.0-SNAPSHOT.jar
java -jar "$jar" --db-status
```

Status is read-only. Parse stdout as one JSON object, for example `{"state":"CURRENT","version":2,"required":2}`. Check the process exit code as well. Version numbers refer to the database schema, independent of release tags.

| Exit | State | Deployment action |
| --- | --- | --- |
| 0 | CURRENT | Start only if version and required match the planned target. |
| 10 | EMPTY | Initialize only for an explicitly provisioned new installation. |
| 11 | OUTDATED | Require a verified backup and approved upgrade from the reported version. |
| 12 | UNVERSIONED | Stop for manual review. Preserve the original. |
| 13 | NEWER | Stop and locate the matching release. |
| 14 | INVALID | Stop and investigate the ledger or schema. |
| 1 | Operational failure | Check configuration, connectivity, locks, permissions and file existence. |
| 2 | Usage error | Correct the command. |

On errors 1 and 2 JSON may be absent. Fail closed on missing or unexpected output, inconsistent status or unexpected exit codes. A missing SQLite file fails inspection. Normal startup and migration can create it.

## Ansible deployment sequence

1. Pause scanning and stop all writers, including auto-restarting replicas. Older binaries can bypass the gate. Verify the mounted absolute SQLite path or PostgreSQL database and schema against deployment inventory. For existing deployments abort on missing or empty storage.
2. Back up the database, configuration and release together. Test restoration on a separate target. Run status with the candidate JAR. Record the prior version. Skip migration for CURRENT.
3. For an approved OUTDATED upgrade or intentional new installation only, run `java -jar "$jar" --migrate` once. Require exit 0 and CURRENT. The command returns the resulting state, skips applied versions and refuses incompatible databases. Never retry a failure by deleting the database.
4. Repeat status and require CURRENT at the target version. Compare assignments and history with the backup. Start one writer, verify lookup and a controlled scan, then deploy the identical release to remaining writers. Resume scanning.
5. On failure keep writers stopped. Preserve the failed database and reconcile any new writes before restoring a matching backup, configuration and binary. There is no automatic downgrade.

Normal startup initializes empty storage and otherwise requires CURRENT before opening inputs. It never upgrades existing versioned data automatically. Startup failures use ordinary application errors, separate from the command exit codes above.

## Legacy databases

An unversioned database needs an operator-reviewed conversion on a backup copy. For an exact original SQLite inventory-only schema, an external one-time baseline can register V1 after integrity and schema checks. Verify OUTDATED at version 1, migrate the copy and compare every item, container and timestamp before cutover. V2 starts history at upgrade time. Never label an unknown database or an existing unversioned history database as V1. Keep ledger edits out of deployment automation.

## Maintenance

V1 creates inventory. V2 adds scan history and indexes. Each schema_migrations row records version, filename, SHA-256 of the UTF-8 SQL template with CRLF normalized to LF, and applied_at. Applied files are immutable. Checks cover ledger continuity, known checksums and selected schema features including columns, primary keys and history index names. They cannot establish full constraint equivalence or data integrity.

Pending DDL and ledger inserts commit together under SQLite BEGIN IMMEDIATE or a PostgreSQL transaction advisory lock. These serialize cooperating migrators. They cannot stop older writers. Recheck status after any failure. Switching engines requires a separate data transfer.
