#!/usr/bin/env bash
# Dumps the databases of compose.yaml, one folder per dump, and keeps the newest KEEP. Runs in the `backup` service:
#   nightly      goes on for good: a dump after 03:00 UTC, or at once when last night's is missing
#   dump <name>  one dump into the folder <name>, for example before an update
#   check        whether the newest dump is recent, for the health check
set -euo pipefail
# The dumps hold the data of every account.
umask 077

ROOT=/backups
KEEP=14
RETRY_SECONDS=600
# A day, and time for the dump itself.
RECENT_MINUTES=1560

dump_database() { # <zone|login|api> <password> <folder>
  MYSQL_PWD=$2 mariadb-dump --host="$1-db" --user=bestia --single-transaction --quick --hex-blob \
    --add-drop-database --databases "bestia_$1" | gzip >"$3/$1.sql.gz"
}

dump() { # <name>
  local unfinished=$ROOT/.unfinished
  rm -rf "$unfinished"
  mkdir "$unfinished"
  dump_database zone "$ZONE_DB_PASSWORD" "$unfinished"
  dump_database login "$LOGIN_DB_PASSWORD" "$unfinished"
  dump_database api "$API_DB_PASSWORD" "$unfinished"
  mv -T "$unfinished" "$ROOT/$1"
  echo "Dumped all databases to $1"

  # Last, so the old dumps stay while new ones fail.
  find "$ROOT" -mindepth 1 -maxdepth 1 -type d -name '20*' | sort -r | tail -n +$((KEEP + 1)) | xargs -r rm -rf
}

nightly() {
  while true; do
    local today last_night
    today=$(date +%F)
    last_night=$(date -d yesterday +%F)
    if [ ! -d "$ROOT/$today" ] && { [ "$(date +%H)" -ge 3 ] || [ ! -d "$ROOT/$last_night" ]; }; then
      # In a process of its own: inside an `if` or `||`, bash would go on after a failed step.
      bash "$0" dump "$today" || echo "The dump for $today failed; trying again in $RETRY_SECONDS seconds" >&2
    fi
    sleep "$RETRY_SECONDS"
  done
}

case "${1:-}" in
  nightly) nightly ;;
  dump) dump "${2:-$(date +%F-%H%M)}" ;;
  check) find "$ROOT" -mindepth 1 -maxdepth 1 -type d -name '20*' -mmin "-$RECENT_MINUTES" | grep -q . ;;
  *)
    echo "usage: backup.sh nightly | dump [name] | check" >&2
    exit 2
    ;;
esac
