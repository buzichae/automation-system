#!/usr/bin/env bash
# Back up the running Spring/NLP Compose project using its approved GPG recipient.
set -euo pipefail
umask 077

PROJECT_DIR=$(cd -- "$(dirname -- "$0")/../.." && pwd)
cd "$PROJECT_DIR"

if [[ $# -eq 1 && ( $1 == --help || $1 == -h ) ]]; then
    printf '%s\n' \
        'Usage: bash infra/scripts/backup-spring-portal.sh [COMPOSE_GLOBAL_OPTIONS...]' \
        'No options: use the existing three-file Spring development project.' \
        'Production: --env-file .env.production -f infra/compose.production.yaml' \
        'Add -p PROJECT_NAME when the running project uses a custom name.' \
        'Required environment: BACKUP_DIR, BACKUP_GPG_RECIPIENT.'
    exit 0
fi

# Pass the same selection to every database and NLP operation. Arrays preserve
# spaces in environment-file paths and avoid evaluating shell command strings.
if [[ $# -gt 0 ]]; then
    compose_args=("$@")
else
    compose_args=(
        --env-file "${SPRING_LOCAL_ENV_FILE:-.env.spring-local}"
        -f infra/compose.spring-local.yaml
        -f infra/compose.spring-proxy.yaml
        -f infra/compose.spring-nlp.yaml
    )
fi

: "${BACKUP_DIR:?Set BACKUP_DIR to the local test or synced backup folder}"
: "${BACKUP_GPG_RECIPIENT:?Set BACKUP_GPG_RECIPIENT to the approved public key fingerprint}"
RETENTION_DAYS=${BACKUP_RETENTION_DAYS:-14}
if [[ ! $BACKUP_GPG_RECIPIENT =~ ^([[:xdigit:]]{40}|[[:xdigit:]]{64})$ ]]; then
    printf 'BACKUP_GPG_RECIPIENT must be a full GPG key fingerprint.\n' >&2
    exit 1
fi
if [[ ! $RETENTION_DAYS =~ ^[1-9][0-9]{0,3}$ ]]; then
    printf 'BACKUP_RETENTION_DAYS must be a positive integer up to 9999.\n' >&2
    exit 1
fi

gpg --no-options --batch --list-keys "$BACKUP_GPG_RECIPIENT" > /dev/null
docker compose "${compose_args[@]}" config --quiet
mkdir -p -- "$BACKUP_DIR"
BACKUP_DIR=$(cd -- "$BACKUP_DIR" && pwd)
STAGE=$(mktemp -d "${TMPDIR:-/tmp}/spring-portal-backup-XXXXXX")
CIPHERTEXT=
cleanup() {
    if [[ -n $CIPHERTEXT ]]; then rm -f -- "$CIPHERTEXT"; fi
    rm -f -- "$STAGE"/postgres-*.dump "$STAGE/postgres.dump" "$STAGE/nlp-state.tar.gz"
    rmdir -- "$STAGE"
}
trap cleanup EXIT
trap 'exit 1' HUP INT TERM

sh infra/scripts/backup-db.sh "$STAGE" "${compose_args[@]}" > /dev/null
mv -- "$STAGE"/postgres-*.dump "$STAGE/postgres.dump"
docker compose "${compose_args[@]}" exec -T nlp python - < infra/scripts/snapshot-nlp-state.py > "$STAGE/nlp-state.tar.gz"
test -s "$STAGE/nlp-state.tar.gz"

STAMP=$(date -u +%Y%m%dT%H%M%SZ)
CIPHERTEXT=$(mktemp "$BACKUP_DIR/.spring-portal-$STAMP-XXXXXX")
FINAL_FILE="$BACKUP_DIR/${CIPHERTEXT##*/.}.tar.gz.gpg"
tar -C "$STAGE" -czf - postgres.dump nlp-state.tar.gz |
    gpg --no-options --batch --no-tty --no-auto-key-locate --trust-model always \
        --recipient "$BACKUP_GPG_RECIPIENT" --encrypt > "$CIPHERTEXT"
test -s "$CIPHERTEXT"
mv -- "$CIPHERTEXT" "$FINAL_FILE"
CIPHERTEXT=
printf 'Encrypted backup created: %s\n' "$FINAL_FILE"

# Only expire backups produced by this script, after the new backup has been published.
for archive in "$BACKUP_DIR"/spring-portal-*.tar.gz.gpg; do
    if [[ ${archive##*/} =~ ^spring-portal-[0-9]{8}T[0-9]{6}Z-[[:alnum:]]{6}\.tar\.gz\.gpg$ ]]; then
        find "$archive" -prune -type f -mmin "+$((RETENTION_DAYS * 1440 - 1))" -exec rm -f -- {} +
    fi
done
