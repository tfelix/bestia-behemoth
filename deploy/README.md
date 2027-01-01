# Running a Bestia server

This folder is the `bestia-deploy-<version>.zip` of a release, apart from `docker/` and `observability/`, which are for
building and development.

1. Copy `.env.example` to `.env` and fill in every value.
2. `docker compose up -d`

For a new release, unpack its zip beside the old folder, copy `.env` over and run `docker compose up -d` there. The data
is in Docker volumes and stays. Take a dump first, see below.

## Backups

The `backup` service dumps the three databases every night after 03:00 UTC into `bestia-backups/<date>/`, beside this
folder, and keeps the newest 14 folders. `BACKUP_DIR` in `.env` puts them elsewhere. A folder with a date as its name is
always complete. `docker compose ps` shows the service as unhealthy when the last dump is more than 26 hours old, and
`docker compose logs backup` says why.

The dumps hold the data of every account and are not encrypted. Only root on the host can read them.

A dump at any other time, for example before an update:

```sh
docker compose exec backup bash /backup.sh dump
```

### Copy them off the host

A dump on the same disk does not survive the loss of the host. Fetch the folder from another machine, so the game host
holds no key to the place its backups are in. For example, every morning from that machine's cron:

```sh
rsync -a root@play.bestia.example:/opt/bestia-backups/ /srv/bestia-backups/
```

Without `--delete`, the copies outlive the 14 nights on the host, so delete old ones there yourself.

Keep a copy of `.env` as well, in a password manager for example. The dumps do not contain it. `BESTIA_HOST` matters most:
the passkeys only work under that name.

### Restore

The accounts, their masters and the web client's data belong together, so restore all three from the same folder. This
replaces what is in the databases now.

```sh
docker compose stop zone login api backup
for db in zone login api; do
  gunzip -c ../bestia-backups/2026-12-31/$db.sql.gz |
    docker compose exec -T $db-db sh -c 'MYSQL_PWD="$MARIADB_PASSWORD" mariadb --user=bestia' || echo "$db FAILED"
done
docker compose up -d
```

On a new host, first put `.env` back, then start only the databases with
`docker compose up -d --wait zone-db login-db api-db`, and go on as above.

Try a restore now and then on another machine: a backup nobody has restored is only a hope.
