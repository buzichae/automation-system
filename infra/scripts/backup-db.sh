#!/bin/sh
# Run on macOS/Linux, or Git Bash on Windows. Never prints DB credentials.
set -eu
umask 077

PROJECT_DIR=$(CDPATH= cd -- "$(dirname -- "$0")/../.." && pwd)
cd "$PROJECT_DIR"

# Optional destination is resolved relative to the repository root.
BACKUP_DIR=${1:-"$PROJECT_DIR/local-data/backups"}
# Optional remaining arguments select the Compose project. Preserve the original
# development DB when no selection is passed; root Compose now runs production.
if [ "$#" -gt 0 ]; then shift; fi
if [ "$#" -eq 0 ]; then set -- --env-file .env -f compose.fastapi.yaml; fi
mkdir -p "$BACKUP_DIR"
BACKUP_DIR=$(CDPATH= cd -- "$BACKUP_DIR" && pwd)
STAMP=$(date -u +%Y%m%dT%H%M%SZ)
TEMP_FILE=$(mktemp "$BACKUP_DIR/postgres-$STAMP-XXXXXX")
FINAL_FILE="$TEMP_FILE.dump"
trap 'rm -f -- "$TEMP_FILE"' EXIT
trap 'exit 1' HUP INT TERM

# Single-database consistent logical backup; credentials stay in the container.
docker compose "$@" exec -T db sh -c \
  'exec pg_dump --username="$POSTGRES_USER" --dbname="$POSTGRES_DB" --format=custom --no-owner --no-acl' \
  > "$TEMP_FILE"

test -s "$TEMP_FILE"
# Check that pg_restore can read the archive index; this is not a restore rehearsal.
docker compose "$@" exec -T db pg_restore --list < "$TEMP_FILE" > /dev/null
mv -- "$TEMP_FILE" "$FINAL_FILE"
printf 'Database backup created: %s\n' "$FINAL_FILE"
