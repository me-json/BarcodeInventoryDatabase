# Waterfront handoff

- Start with [DEPLOYMENT.md](DEPLOYMENT.md) and [MIGRATIONS.md](MIGRATIONS.md). Use documentation matching the deployment tag. The app repository owns the image and Compose reference. Site infrastructure owns mounts, secrets, DNS, proxy and cutover.
- A request to build, publish or test does not authorize a live cutover. Never connect test inputs to live MQTT or a production database. Keep scanner workflow, physical labels and existing lookup URLs stable.
- Use [CONTRIBUTING.md](CONTRIBUTING.md) for verification. Run both database suites and the container smoke test before release. Keep the demo out of the image. Update docs with code changes.
- For v1.1+ prefer WATERFRONT_CONFIG with the mounted YAML and named secrets. Preserve the same database path for preflight and startup. Never add a hardware registry to configure embedded MQTT.
- For an authorized migration, obtain the release digest, source database and verified backup, target host and mount, service environment, rollback binary and operator maintenance window. Check scanner endpoint, credentials and topic while keeping values out of logs.
- Existing unversioned SQLite needs the operator's separate baseline script. Stop if unavailable or if schema checks fail. Never initialize an empty replacement for an existing installation. Run preflight with the candidate image against a copy before touching the source.
- Do not run concurrent legacy and replacement writers. Keep the old instance stopped but recoverable until lookup, export, scanner and rollback checks pass.
