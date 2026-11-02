#!/bin/sh
set -eu
PROJECT_DIR=$(CDPATH= cd -- "$(dirname -- "$0")/../.." && pwd)
cd "$PROJECT_DIR"
# Run find inside Linux so retention behavior is identical on Windows and Mac.
docker compose exec -T db sh -eu -c '
  current=$(awk '\''$1 == "stderr" { print $2 }'\'' /var/lib/postgresql/data/current_logfiles)
  test -n "$current"
  case "$current" in
    /var/lib/postgresql/logs/postgresql-*.log) ;;
    *) echo "Unexpected active log path; refusing cleanup" >&2; exit 1 ;;
  esac
  find /var/lib/postgresql/logs -maxdepth 1 -type f \
    -name "postgresql-*.log" ! -path "$current" -mmin +20160 -print -delete
'
