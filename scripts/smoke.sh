#!/usr/bin/env bash
# Supply a locally built candidate. Never use a deployment's Compose project or volume.
set -euo pipefail
cd "$(dirname "$0")/.."
export WATERFRONT_IMAGE=${1:?provide a local image tag}
work=$(mktemp -d)
project="wf-test-$(basename "$work" | tr -cd 'a-z0-9')-$$"
cp compose.yaml "$work/"
mkdir "$work/config"
cp analytics.example.yaml "$work/config/analytics.yaml"
cat > "$work/runtime.env" <<'ENV'
ANALYTICS_FILE=/config/analytics.yaml
MQTT_MODE=embedded
MQTT_BIND=0.0.0.0
MQTT_USERNAME=fixture
MQTT_PASSWORD=test-only
MQTT_TOPIC=fixture
HTTP_BIND=0.0.0.0
HTTP_PORT=8080
HTTP_TOKEN_packing=local-test-only
ENV
cat > "$work/ports.yaml" <<'YAML'
services:
  inventory:
    ports: ["127.0.0.1::8080"]
    healthcheck:
      interval: 3s
YAML
export DASHBOARD_ADDRESS=127.0.0.1 DASHBOARD_HOST_PORT=0
stack() {
  docker compose -p "$project" --env-file /dev/null -f "$work/compose.yaml" -f "$work/ports.yaml" "$@"
}
cleanup() {
  if [ "$?" -ne 0 ]; then stack logs --tail 40 || true; fi
  stack down -v
  rm -rf "$work"
}
trap cleanup EXIT
start() {
  stack up --pull never --wait --wait-timeout 90 --force-recreate
  web=http://$(stack port inventory 8099)
  curl -fsS "$web/api/analytics" | python3 -c 'import json,sys; assert json.load(sys.stdin)["outcomes"]'
}
status() {
  result=0
  stack run --rm -T inventory --db-status > "$work/status" || result=$?
  cat "$work/status"
  test "$result" -eq "$1"
  grep -q "\"state\":\"$2\"" "$work/status"
}
start
test "$(stack exec -T inventory id -u)" = 10001
scan=http://$(stack port inventory 8080)/api/scans
for code in C021 I000021; do
  curl -fsS -H 'Authorization: Bearer local-test-only' -H 'Content-Type: text/plain' --data "$code" "$scan"
done
# Switch the existing deployment to YAML without changing storage.
python3 - "$work/config/waterfront.yaml" <<'PY'
import pathlib, sys
template = pathlib.Path("waterfront.example.yaml").read_text()
pathlib.Path(sys.argv[1]).write_text(template.replace("http:\n  enabled: false","http:\n  enabled: true"))
PY
cat > "$work/runtime.env" <<'ENV'
WATERFRONT_CONFIG=/config/waterfront.yaml
MQTT_SCANNER_PASSWORD=test-only
PACKING_TOKEN=local-test-only
DB_URL=jdbc:sqlite:/data/decoy.db
ENV
start
stack exec -T inventory test ! -e /data/decoy.db
curl -fsS "$web/api/inventory?container_barcode=21" | python3 -c 'import json,sys; assert json.load(sys.stdin)["rows"][0]["item_barcode"]=="I000021"'
curl -fsS "$web/api/history" | python3 -c 'import json,sys; assert json.load(sys.stdin)["total"]==2'
scan=http://$(stack port inventory 8080)/api/scans
test "$(curl -sS -o /dev/null -w '%{http_code}' -H 'Authorization: Bearer local-test-only' -H 'Content-Type: text/plain' --data I999 "$scan")" = 409
stack stop
status 0 CURRENT
# Replace only the disposable fixture with a frozen V1 backup.
python3 - "$work/v1.db" <<'PY'
import sqlite3, sys
with sqlite3.connect(sys.argv[1]) as db:
    db.executescript("""
    CREATE TABLE inventory(item_barcode VARCHAR(50) PRIMARY KEY,container_barcode VARCHAR(50),last_updated TIMESTAMP DEFAULT CURRENT_TIMESTAMP);
    INSERT INTO inventory VALUES ('I999','C009','2020-01-02 03:04:05');
    CREATE TABLE schema_migrations(version INTEGER PRIMARY KEY, filename TEXT NOT NULL, checksum TEXT NOT NULL, applied_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP);
    INSERT INTO schema_migrations(version,filename,checksum) VALUES(1,'V1__inventory.sql','edb6b491fd295f0dd88f73a5dfc1eaf5f81f17e47c1a71103d5b0ebee6a0e6ce');
    """)
PY
restore() {
  stack run --rm -T --entrypoint sh inventory -c 'cat > /data/inventory.db' < "$work/v1.db"
  status 11 OUTDATED
}
restore
stack run --rm -T inventory --migrate
status 0 CURRENT
start
curl -fsS "$web/api/inventory" | python3 -c 'import json,sys; assert json.load(sys.stdin)["rows"]==[dict(item_barcode="I999",container_barcode="C009",updated="2020-01-02 03:04:05")]'
stack stop
restore
stack run --rm -T --entrypoint cat inventory /data/inventory.db > "$work/restored.db"
cmp "$work/v1.db" "$work/restored.db"
