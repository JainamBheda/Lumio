#!/usr/bin/env sh
# Dumps the database to a compressed file. Resume files are backed up separately.
# Usage: scripts/backup.sh <postgres-container> [output-directory]
set -eu
container="$1"
directory="${2:-./backups}"
mkdir -p "$directory"
file="$directory/lumio-$(date -u +%Y%m%dT%H%M%SZ).dump"
docker exec "$container" sh -c 'pg_dump -Fc -U "$POSTGRES_USER" -d "$POSTGRES_DB"' > "$file"
test -s "$file"
echo "$file"
