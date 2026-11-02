#!/bin/sh
# Restores into an isolated disposable container, never into the running portal DB.
set -eu
PROJECT_DIR=$(CDPATH= cd -- "$(dirname -- "$0")/../.." && pwd)
cd "$PROJECT_DIR"
if [ "$#" -ne 1 ] || [ ! -s "$1" ]; then
  printf 'Usage: sh infra/scripts/check-db-restore.sh path/to/backup.dump\n' >&2
  exit 1
fi
BACKUP_FILE=$1
START=$(date +%s)
CONTAINER_ID=
cleanup() {
  if [ -n "$CONTAINER_ID" ]; then
    docker stop "$CONTAINER_ID" > /dev/null
  fi
}
trap cleanup EXIT
trap 'exit 1' HUP INT TERM

# No network, host ports or volumes. Trust authentication exists only in this container.
CONTAINER_ID=$(docker run --rm -d --network none \
  -e POSTGRES_HOST_AUTH_METHOD=trust pgvector/pgvector:pg16)
READY=0
for attempt in $(seq 1 60); do
  if docker exec "$CONTAINER_ID" pg_isready -h 127.0.0.1 -U postgres > /dev/null 2>&1; then
    READY=1
    break
  fi
  sleep 1
done
if [ "$READY" -ne 1 ]; then
  printf 'Temporary database startup timed out.\n' >&2
  exit 1
fi
docker exec "$CONTAINER_ID" createdb -U postgres portal_restore
docker exec -i "$CONTAINER_ID" pg_restore -U postgres -d portal_restore \
  --exit-on-error --no-owner --no-acl < "$BACKUP_FILE"
printf 'Actual backup restored successfully. User table count: '
docker exec "$CONTAINER_ID" psql -U postgres -d portal_restore -Atc \
  "SELECT count(*) FROM pg_tables WHERE schemaname NOT IN ('pg_catalog', 'information_schema');"

# The current portal DB may be empty: separately prove rows and vectors survive a round trip.
docker exec "$CONTAINER_ID" createdb -U postgres fixture_source
docker exec "$CONTAINER_ID" psql -U postgres -d fixture_source -v ON_ERROR_STOP=1 -c \
  "CREATE EXTENSION vector; CREATE TABLE restore_probe (id integer PRIMARY KEY, label text NOT NULL, embedding vector(3)); INSERT INTO restore_probe VALUES (1, '복구 확인', '[1,2,3]'), (2, 'restore check', '[4,5,6]');"
docker exec "$CONTAINER_ID" pg_dump -U postgres -d fixture_source -Fc --no-owner --no-acl -f fixture.dump
docker exec "$CONTAINER_ID" createdb -U postgres fixture_restore
docker exec "$CONTAINER_ID" pg_restore -U postgres -d fixture_restore \
  --exit-on-error --no-owner --no-acl fixture.dump
CHECK_SQL="SELECT md5(string_agg(id::text || ':' || label || ':' || embedding::text, '|' ORDER BY id)) FROM restore_probe;"
SOURCE_DIGEST=$(docker exec "$CONTAINER_ID" psql -U postgres -d fixture_source -Atc "$CHECK_SQL")
RESTORED_DIGEST=$(docker exec "$CONTAINER_ID" psql -U postgres -d fixture_restore -Atc "$CHECK_SQL")
test -n "$SOURCE_DIGEST"
test "$SOURCE_DIGEST" = "$RESTORED_DIGEST"
printf 'Fixture round trip passed: 2 rows, Korean text, primary key and vector(3).\n'
printf 'Elapsed seconds (including temporary DB startup): %s\n' "$(( $(date +%s) - START ))"
