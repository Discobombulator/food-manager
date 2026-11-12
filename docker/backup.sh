#!/bin/sh
set -eu
umask 077
interval=${BACKUP_INTERVAL_SECONDS:-86400}
retention=${BACKUP_RETENTION_DAYS:-7}
case "$interval:$retention" in *[!0-9:]*|:*|*:) echo 'Invalid backup interval or retention' >&2; exit 1;; esac
[ "$interval" -ge 60 ] && [ "$retention" -ge 7 ] || { echo 'Interval must be >=60 seconds and retention >=7 days' >&2; exit 1; }
partial=''
trap 'if [ -n "$partial" ]; then rm -f -- "$partial"; fi' EXIT
trap 'exit 0' TERM INT
while :; do
    stamp=$(date -u +%Y%m%dT%H%M%SZ)
    final="/backups/food-manager-docker-$stamp.dump"
    partial="$final.partial"
    pg_dump --format=custom --no-password --file="$partial"
    mv -- "$partial" "$final"
    partial=''
    sha256sum "$final" > "$final.sha256"
    date -u +%Y-%m-%dT%H:%M:%SZ > /tmp/backup-success
    echo "backup-created food-manager-docker-$stamp.dump"
    find /backups -maxdepth 1 -type f -name 'food-manager-docker-????????T??????Z.dump' -mtime "+$retention" |
      while IFS= read -r old; do rm -f -- "$old" "$old.sha256"; done
    sleep "$interval" & wait "$!"
done
