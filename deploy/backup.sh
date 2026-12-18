#!/bin/sh
# Saves a compressed copy of the database into ./backups and keeps the newest 14.
# Run it from this folder. To run it every night at 03:00, add this line with `crontab -e`:
#   0 3 * * * cd /opt/crypto-alerts/deploy && ./backup.sh
set -eu

mkdir -p backups
file="backups/cryptoalerts-$(date +%Y%m%d-%H%M%S).sql.gz"

docker compose exec -T postgres pg_dump -U cryptoalerts cryptoalerts | gzip > "$file"

# A failed dump would leave an empty file, so refuse to keep one.
if [ ! -s "$file" ]; then
  rm -f "$file"
  echo "Backup failed" >&2
  exit 1
fi

# Keep the 14 newest, delete the rest.
ls -1t backups/cryptoalerts-*.sql.gz | tail -n +15 | xargs -r rm --
echo "Saved $file"
