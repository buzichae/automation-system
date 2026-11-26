#!/bin/sh
# Host filesystem check for macOS/Linux. No Slack or disk modifications.
set -eu
export LC_ALL=C

fail() {
  printf 'ERROR: %s\n' "$1" >&2
  exit 1
}

if [ "$#" -gt 2 ]; then
  fail 'Usage: sh check-disk-usage.sh [existing-directory] [threshold-percent]'
fi
PROJECT_DIR=$(CDPATH= cd -- "$(dirname -- "$0")/../.." && pwd)
TARGET=${1:-"$PROJECT_DIR/local-data"}
THRESHOLD=${2:-80}
case "$THRESHOLD" in
  ''|*[!0-9]*) fail 'Threshold must be an integer from 1 to 100.' ;;
esac
if ! awk -v value="$THRESHOLD" 'BEGIN { exit !(value >= 1 && value <= 100) }'; then
  fail 'Threshold must be an integer from 1 to 100.'
fi
[ -d "$TARGET" ] || fail 'Target must be an existing directory.'
TARGET=$(CDPATH= cd -- "$TARGET" && pwd -P)
if ! STATS=$(df -Pk "$TARGET"); then
  fail 'Cannot read filesystem capacity.'
fi

# -P keeps each filesystem on one line; -k selects 1024-byte units on BSD/GNU.
# Use numeric columns, not the OS-specific percentage calculation or mount name.
printf '%s\n' "$STATS" | awk -v threshold="$THRESHOLD" '
  NR == 2 {
    if ($2 !~ /^[0-9]+$/ || $3 !~ /^[0-9]+$/ || $4 !~ /^[0-9]+$/ || $2 <= 0) {
      print "ERROR: Unsupported df output." > "/dev/stderr"
      exit 1
    }
    total = $2
    used = $3
    available = $4
    percent = used / total * 100
    warning = percent >= threshold
    printf "Status=%s\n", warning ? "WARNING" : "OK"
    printf "UsedPercent=%.2f\nThresholdPercent=%d\n", percent, threshold
    printf "AvailableGiB=%.2f\nTotalGiB=%.2f\n", available / 1048576, total / 1048576
    seen = 1
    result = warning ? 2 : 0
  }
  END {
    if (!seen) {
      print "ERROR: Cannot parse filesystem capacity." > "/dev/stderr"
      exit 1
    }
    exit result
  }
'
