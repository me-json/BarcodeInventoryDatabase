# Deploying Waterfront Inventory

## Current JAR

Build this checkout with JDK 17 or newer and Maven using `mvn clean package`. The [test guide](CONTRIBUTING.md) covers PostgreSQL verification. The runtime needs Java 17 or newer. Embedded mode hosts MQTT inside Java. External mode connects outbound. HTTP and serial are opt-in.

Supply the following settings through the process environment. See [.env.example](.env.example) for local test values. A service manager must load them before startup.

| Setting | Deployment requirement |
| --- | --- |
| DB_URL | Required. Use an absolute SQLite path such as `jdbc:sqlite:/data/inventory.db` or a JDBC PostgreSQL URL. |
| DB_USERNAME, DB_PASSWORD | Supply separately for PostgreSQL when required. |
| MQTT_MODE | Set explicitly to `embedded`, `external` or `disabled`. |
| MQTT_HOST / MQTT_BIND | External broker host or embedded listening address. The embedded default is loopback. |
| MQTT_USERNAME, MQTT_PASSWORD | External subscriber login or embedded account. See the [README](README.md) for additional embedded logins. |
| MQTT_TOPIC | Scan filter. Prefer a dedicated topic or narrow wildcard. |
| MQTT_PORT | Defaults to 1883. |
| ITEM_PREFIX, CONTAINER_PREFIX | Optional. Defaults are I and C. Keep these consistent across nodes. Changes do not relabel stored inventory. |
| HTTP_PORT, HTTP_BIND | Setting a port enables plain HTTP. Default bind is loopback. Restrict direct access and terminate TLS at the reverse proxy. |
| HTTP_TOKEN_<station> | One secret per HTTP scanner. Render from the deployment secret store. Restart after rotation. |
| SERIAL_PORT, SERIAL_BAUD | Pass through a single serial device and grant the runtime user access. Default speed is 9600. |
| LOG_LEVEL | Defaults to INFO, which includes scan identifiers. Collect stdout and stderr. |

Give the runtime account write access to the SQLite directory and file, including journal files. For PostgreSQL, provision a database and schema with permissions to initialize and update inventory. Keep secrets outside Git and images. Restart with the updated environment to apply changes.

### Managing scanner accounts

Embedded mode reads accounts once. Editing a file alone has no effect. Add or remove the username and password pair together, or replace its password. Schedule the restart between scan sessions. Recreate containers when their environment changes. After reconnecting, scan the container again before scanning items.

External mode delegates scanner accounts to the broker. Choose a broker with live credential management if uninterrupted account changes matter. Check whether revocation disconnects existing clients or only blocks their next login. Changing Waterfront’s own subscriber credentials still requires restarting Waterfront with the updated environment.

Embedded MQTT uses plain TCP. Bind to a trusted interface and restrict network access. In a container, set `MQTT_BIND=0.0.0.0` and publish only the required host interface and port. Embedded users share broker access. In external mode restrict publish permissions on the broker to each scanner’s own topic. Verify the actual scanner topic and client ID behavior before switching. Configure non-retained scans. The external client uses QoS 0 and attempts to reconnect. Scans during downtime can be lost.

Run `java -jar target/waterfront-inventory-1.0-SNAPSHOT.jar` from the build directory. For upgrades from the old SQLite launcher, replace `INVENTORY_DB` with `DB_URL` pointing to the same file. Verify it exists before startup. An incorrect path can create an empty database. Switching database engines requires a separate data migration.

## Proposed container release and Ansible workflow

This checkout has no published image workflow, Compose stack or HTTP health endpoint yet. The following is the deployment plan.

1. Confirm the [CI workflow](.github/workflows/test.yml) passed for the revision. It tests and packages the JAR without publishing or deploying it.
2. On a release tag, verify that revision before publishing a versioned image. Include all runtime dependencies. Keep site configuration and live data outside the image.
3. In the deployment repository, pin the image version or digest. Provision registry access if private. Define the persistent mount, runtime ownership and environment using the site's secret manager. With a pull-if-missing policy, use a new tag or digest for each release.
4. Have Ansible verify mounts, create writable directories, copy Compose files, render a restricted environment file and reconcile the stack. Explicitly pass settings to the service using Compose `env_file` or `environment`.
5. Run the playbook again without changes. Verify the same image remains running, settings persist and inventory is intact. No interactive setup inside a container should be needed.

## Database compatibility across releases

| Writer | Database | Expected behavior |
| --- | --- | --- |
| Pre-history release | Original inventory table | Updates current assignments only |
| History-aware release | Original inventory table | Adds history on startup and preserves existing assignments |
| History-aware release | Upgraded database | Records recognized scans transactionally |
| Pre-history release | Upgraded database | Can silently bypass history. Keep this combination offline. |

The application has no schema-version gate. `CREATE TABLE IF NOT EXISTS` does not validate an existing table's columns or upgrade them. This matrix only covers the initial history change. It makes no compatibility promise for later schemas.

Stop **all** writers, including replicas that may automatically restart. Save the database backup, application revision and configuration together. Upgrade one writer first while scans remain paused. Check the existing lookup and a controlled test assignment in both tables. Bring up the remaining writers on the same revision before resuming scans.

If rollback is needed, pause again. Before any new writes, a matching pre-upgrade snapshot and binary can restore the original service. After new writes, preserve the upgraded database and reconcile them first. Reverting the binary alone leaves an audit gap. Rolling a database back independently may discard assignments.

## Scan history upgrade

Back up the database before upgrading. Startup adds `scan_history` and two indexes without rewriting existing assignments. Allow schema creation and ensure the writer can insert history and use the generated ID sequence. Upgrade all writers together to avoid history gaps. After rollback, older writers will not append scans.

Include history in backups and database transfers. Preserve IDs and reset the destination sequence after importing explicit IDs. Review read access to the new table, especially through Datasette, because it includes scanner identifiers and account names. Plan retention and disk monitoring. No automatic deletion is configured.

## Cutover and rollback

- Rehearse on an isolated broker and database copy. Back up the database and preserve the previous release, settings and lookup assets.
- Pause scans and stop the old writer before taking the final consistent backup. Start one writer. Check broker connectivity, a known assignment and the existing lookup page. A running process alone does not prove scans are reaching storage.
- Confirm a designated test scan appears in the lookup. Reselect the working container after restarting. The selection is held in memory.
- If verification fails, pause writes, preserve any new records, restore the previous version and matching configuration, and verify the lookup again. Reconcile post-cutover changes before restoring older data. Never overwrite live data with a stale backup.
