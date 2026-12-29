# Deploying Waterfront Inventory

## Unified application configuration

For v1.1.0 and later, copy [waterfront.example.yaml](waterfront.example.yaml) to config/waterfront.yaml in the deployment directory. The reference stack mounts config read-only. Set WATERFRONT_CONFIG=/config/waterfront.yaml in runtime.env alongside only the referenced secret variables. Supply their actual values from your secret manager. Do not copy a development .env into production.

- Without WATERFRONT_CONFIG the v1.0.0 environment settings and ANALYTICS_FILE still work. With it, YAML is authoritative. Legacy settings including DB_URL and Compose dashboard defaults are ignored. A missing file, malformed YAML, unknown top-level key or missing required credential stops startup. Use a single UTF-8 YAML document and quote string values that YAML could parse as numbers or booleans.
- database.url is mandatory. PostgreSQL also accepts username and password_env. Keep passwords out of URLs. Example JDBC URL `jdbc:postgresql://db:5432/inventory`.
- mqtt.mode accepts disabled, embedded or external. Embedded users are login names mapped to password_env references. No device registration is needed. Publishers can share credentials and a topic with distinct stable MQTT client IDs. The app tracks each selection in memory until the Java process stops. External MQTT uses the published topic as station identity. Replace the entire mqtt block for an external subscriber, for example

```yaml
mqtt:
  mode: external
  host: broker
  port: 1883
  topic: "inventory/+"
  username: subscriber
  password_env: BROKER_PASSWORD
```

- http.tokens maps station names to token_env references. Each enabled station needs a distinct token. serial.port identifies a single local device. Only enabled inputs resolve their secret references. Omitted services are disabled. Configure the dashboard explicitly if the service needs to stay running without scanner inputs.
- In the reference stack keep dashboard.bind at 0.0.0.0 and dashboard.port at 8099. For a custom logo mount a readable JPEG or PNG and set dashboard.logo to its container path. Verify /logo and the header. Publish MQTT or HTTP ports separately in Compose. Use non-overlapping ports.
- Use barcode.item_prefix, barcode.container_prefix and logging.level as in the example. For reports put the entire analytics mapping in the same document. Invalid group definitions disable reports without disabling scanning. Invalid YAML syntax prevents parsing the whole document.
- For changes, pause scans, replace the configuration, and recreate the service. The running process does not hot reload. A new health probe reads the file again. Verify schema status with the same settings, then health, lookup, analytics and a controlled scan. Select a container again after restart.
- To upgrade from v1.0.0, preserve the old environment and image digest. Confirm that database.url resolves to the same mount and run preflight before startup. Both releases use schema V2. To revert configuration, restore the old environment and unset WATERFRONT_CONFIG before recreating the previous image. Older binaries ignore the YAML selector.

The environment variable reference below applies to environment-only operation.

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

## Container deployment

Use Compose v2.30+ and Linux amd64 or arm64. Release v1.1.0 maps to ghcr.io/me-json/waterfront-inventory:1.1.0. For deployments pin the multi-platform digest from the successful publish job summary. If GHCR requires login, provision read-only package access through the deployment credential store. Verify the pull before stopping writers.

Keep compose.yaml, a config directory, runtime.env (0600) and a non-secret deploy.env in a stable project directory. Render runtime.env from Ansible Vault using runtime.env.example as a starting point. Raw env_file values must be unquoted single lines. Do not print resolved Compose environments. Environment variables are visible to Docker administrators. Keep config files readable by UID 10001. Recreate the container after configuration changes.

Example deploy.env (substitute the actual digest)

```dotenv
WATERFRONT_IMAGE=ghcr.io/me-json/waterfront-inventory@sha256:<digest>
DASHBOARD_ADDRESS=127.0.0.1
DASHBOARD_HOST_PORT=8099
```

Use the same project name, file set and env file for all operations. The service is inventory. New installs use the persistent inventory-data volume by default. Never run down -v on a deployed project. For a migrated SQLite database, mount the entire local database directory, including sidecars. Use an override such as site.yaml and include it on every command. Provision the directory and database for UID/GID 10001 before startup. Verify the expected filesystem is actually mounted.

```yaml
services:
  inventory:
    volumes:
      - type: bind
        source: /srv/waterfront/data
        target: /data
        bind:
          create_host_path: false
    # Only for embedded MQTT. Replace the host address with the scanner-facing IP.
    ports:
      - "192.0.2.10:1883:1883"
```

For YAML use the corresponding keys above. For environment-only deployments set DB_URL=jdbc:sqlite:/data/inventory.db. For embedded MQTT set MQTT_MODE=embedded, MQTT_BIND=0.0.0.0, MQTT_PORT=1883 and the actual topic and accounts in runtime.env. For external mode omit the inbound port and configure the existing broker hostname and subscription instead. For HTTP add a distinct port mapping and set HTTP_BIND=0.0.0.0, HTTP_PORT and tokens. For serial map the device under devices, add its numeric group under group_add and set SERIAL_PORT to the container path. For PostgreSQL use a reachable JDBC URL and credentials. Never share SQLite across machines.

### Deployment sequence for automation

```sh
dc() { docker compose -p waterfront --env-file deploy.env -f compose.yaml -f site.yaml "$@"; }
dc config --quiet
dc pull inventory
dc run --rm -T inventory --db-status
```

Omit -f site.yaml only when no overrides are used. For existing systems follow [migration exit codes](MIGRATIONS.md) and stop on any unexpected state. A missing SQLite file returns 1. Do not launch an existing deployment on missing storage. For explicitly fresh storage only, startup initializes the database.

1. Pause all scanning and stop writers. Save the old binary, configuration and a consistent database backup. Verify SQLite integrity on the copy. For the original inventory-only SQLite database, obtain the external baseline_legacy_inventory.sql from the operator. Run sqlite3 /path/to/working-copy.db < baseline_legacy_inventory.sql on the copy once. Require OUTDATED version 1 on the mounted working copy. No baseline is needed for versioned databases.
2. Only for approved OUTDATED upgrades, run `dc run --rm -T inventory --migrate`. Require status CURRENT version 2 and compare every item, container and timestamp with the backup. Keep migration separate from routine Ansible convergence.
3. Run `dc up -d --wait --wait-timeout 120`. Require healthy, confirm the pinned digest and verify /api/inventory?limit=1 through the intended route. Check /api/analytics if configured. Verify partial SKU, container and export results. Re-run reconciliation without changing the project name or recreating unchanged services.
4. Route scanner traffic and dashboard DNS only at approved cutover. Test a controlled container selection, assignment and move with the physical scanner. Verify scanner identity and history. Resume normal use after checks pass.
5. To roll back, pause inputs, stop the new writer and preserve its data. Reconcile any new writes before restoring the matching backup and previous configuration and binary. Never downgrade by editing the ledger. Keep prior image digests.

The image health probe runs read-only schema status and checks the dashboard API plus configured embedded MQTT and HTTP listening sockets. It does not verify external broker connectivity, hardware, credentials or end-to-end delivery. Docker marks failures unhealthy. A restart policy alone does not repair unhealthy processes. Collect stdout and stderr through the host log driver. The writable executable tmpfs is needed for native JDBC and serial libraries.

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
