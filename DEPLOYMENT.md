# Deploying Waterfront Inventory

## Current JAR

Build this checkout with JDK 17 or newer and Maven using `mvn clean package`. The [test guide](CONTRIBUTING.md) covers PostgreSQL verification. The runtime needs Java 17 or newer and `mosquitto_sub` on PATH. It connects outbound to an existing MQTT broker. This version opens no HTTP or MQTT listening ports.

Supply the following settings through the process environment. See [.env.example](.env.example) for local test values. A service manager must load them before startup.

| Setting | Deployment requirement |
| --- | --- |
| DB_URL | Required. Use an absolute SQLite path such as `jdbc:sqlite:/data/inventory.db` or a JDBC PostgreSQL URL. |
| DB_USERNAME, DB_PASSWORD | Supply separately for PostgreSQL when required. |
| MQTT_HOST, MQTT_USERNAME, MQTT_PASSWORD | Required for the subscriber. Use a dedicated broker or isolate scanner topics with permissions because the subscriber requests all topics. |
| MQTT_PORT | Defaults to 1883. |
| LOG_LEVEL | Defaults to INFO, which includes scan identifiers. Collect stdout and stderr. |

Give the runtime account write access to the SQLite directory and file, including journal files. For PostgreSQL, provision a database and schema with permissions to initialize and update inventory. Keep secrets outside Git and images. The current subscriber passes its password as a process argument.

Run `java -jar target/waterfront-inventory-1.0-SNAPSHOT.jar` from the build directory. For upgrades from the old SQLite launcher, replace `INVENTORY_DB` with `DB_URL` pointing to the same file. Verify it exists before startup. An incorrect path can create an empty database. Switching database engines requires a separate data migration.

## Proposed container release and Ansible workflow

This checkout has no published image workflow, Compose stack or HTTP health endpoint yet. The following is the deployment plan.

1. Confirm the [CI workflow](.github/workflows/test.yml) passed for the revision. It tests and packages the JAR without publishing or deploying it.
2. On a release tag, verify that revision before publishing a versioned image. Include all runtime dependencies. Keep site configuration and live data outside the image.
3. In the deployment repository, pin the image version or digest. Provision registry access if private. Define the persistent mount, runtime ownership and environment using the site's secret manager. With a pull-if-missing policy, use a new tag or digest for each release.
4. Have Ansible verify mounts, create writable directories, copy Compose files, render a restricted environment file and reconcile the stack. Explicitly pass settings to the service using Compose `env_file` or `environment`.
5. Run the playbook again without changes. Verify the same image remains running, settings persist and inventory is intact. No interactive setup inside a container should be needed.

## Cutover and rollback

- Rehearse on an isolated broker and database copy. Back up the database and preserve the previous release, settings and lookup assets.
- Pause scans and stop the old writer before taking the final consistent backup. Start one writer. Check broker connectivity, a known assignment and the existing lookup page. A running process alone does not prove scans are reaching storage.
- Confirm a designated test scan appears in the lookup. Reselect the working container after restarting. The selection is held in memory.
- If verification fails, pause writes, preserve any new records, restore the previous version and matching configuration, and verify the lookup again. Reconcile post-cutover changes before restoring older data. Never overwrite live data with a stale backup.
