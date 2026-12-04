#!/usr/bin/env sh
# Restores a dump into a NEW database, so a running one is never overwritten.
# Usage: scripts/restore.sh <postgres-container> <dump-file> <new-database-name>
set -eu
container="$1"
dump="$2"
database="$3"
docker exec "$container" sh -c "createdb -U \"\$POSTGRES_USER\" \"$database\""
docker exec -i "$container" sh -c "pg_restore -U \"\$POSTGRES_USER\" -d \"$database\" --exit-on-error" < "$dump"
echo "Restored into $database"
