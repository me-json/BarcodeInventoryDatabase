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

Follow the [database lifecycle and Ansible sequence](MIGRATIONS.md) before launching an upgrade. Stop all writers and verify storage first. Older releases can silently bypass history.

## Scan history upgrade

V1 requires an explicit migration to V2. Unversioned storage requires manual review. Grant the migration account DDL access and the writer permission to insert history and use the generated sequence.

Include history in backups and database transfers. Preserve IDs and reset the destination sequence after importing explicit IDs. Review read access to the new table, especially through Datasette, because it includes scanner identifiers and account names. Plan retention and disk monitoring. No automatic deletion is configured.

## Cutover and rollback

- Rehearse on an isolated broker and database copy. Back up the database and preserve the previous release, settings and lookup assets.
- Pause scans and stop the old writer before taking the final consistent backup. Start one writer. Check broker connectivity, a known assignment and the existing lookup page. A running process alone does not prove scans are reaching storage.
- Confirm a designated test scan appears in the lookup. Reselect the working container after restarting. The selection is held in memory.
- If verification fails, pause writes, preserve any new records, restore the previous version and matching configuration, and verify the lookup again. Reconcile post-cutover changes before restoring older data. Never overwrite live data with a stale backup.

## Dashboard

The dashboard is disabled unless DASHBOARD_PORT is set. Use a distinct port from the HTTP scanner. DASHBOARD_BIND defaults to loopback. Set DASHBOARD_LOGO to an optional readable JPEG or PNG path. The listener has no login. Restrict network access and put TLS and any authentication at the reverse proxy. Never proxy scanner writes through this listener. The application still runs its usual schema gate even in dashboard-only mode.

Serve at the origin root. Both / and /inventory accept the legacy sku search parameter. The dashboard ignores SQL parameters. Compare bookmarks, partial matches, CSOLD, exports and time zones on a database copy before switching DNS or proxy targets. Inventory timestamps without offsets are interpreted as UTC. Use UTC for PostgreSQL writer sessions and check historical values before cutover. Keep Datasette available for rollback.

GET /api/inventory and GET /api/history return total, logo and rows. Both accept q for literal partial search, offset and limit (1–100, default 15). Inventory restricts numeric q to SKUs and accepts a case-insensitive full container_barcode or digits alone to match the numeric portion after CONTAINER_PREFIX regardless of zero padding. Both filters apply to exports. History accepts exact barcode and action. Set format to csv or json for the complete filtered result. CSV protects formula-like values with a leading apostrophe. JSON preserves original strings. Exports hold a read transaction until delivered. Monitor slow downloads on SQLite.

### Analytics configuration

Set ANALYTICS_FILE to a readable YAML file alongside DASHBOARD_PORT. Start from analytics.example.yaml and keep deployment-specific values outside the repository. For Ansible, template the file before starting the service, restart on change, and verify GET /api/analytics returns 200 if enabled. Missing configuration or enabled: false hides the tab. An unreadable or invalid file logs a warning and leaves scanning and ordinary lookup available. The analytics endpoint shares the dashboard access boundary.

Use unique group names, reserve Ungrouped and list each barcode once. Quote numeric or boolean-looking identifiers as strings. The example labels are illustrative. Changing group definitions reinterprets old scans immediately after restart. Keep the previous YAML with the release configuration for reproducible reports.
