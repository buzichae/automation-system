#!/bin/sh
set -eu
cd "$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)"
# Keep writable data owned by the actual host operator on Linux/macOS.
export NLP_UID="$(id -u)"
export NLP_GID="$(id -g)"
umask 077
mkdir -p runtime-data
exec docker compose -f compose.portal.yaml up --build "$@"
