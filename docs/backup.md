# Backups and restore

AndroidVPS can archive every project into one `.tar.gz` and restore it later. Settings →
**Backups** has both actions.

## What is in a backup

- Every folder under `/root/projects/<slug>` and `/mnt/projects/<slug>`, including projects
  created on shared storage.
- `manifest.json`: the project list (name, runtime, version, port, command, web root, mode,
  and storage location).
- `db/<database>.sql`: a `mariadb-dump` of each application database, when MariaDB is
  installed and running.

`node_modules`, `vendor`, and `.git` are skipped. They are large and reproducible, so a
backup of a Laravel app is a few hundred kilobytes instead of tens of megabytes.

The app keeps the three newest archives inside Debian at `/root/.avps/backups/`. The copy you
save through the system picker is yours to move off the phone.

## Create

1. Open **Settings → Backups**.
2. Tap **Create backup**.
3. Wait for the summary (projects, databases, size), then pick where to save the file.

The database dump runs with the local admin file `/root/.avps/mariadb.cnf`. If MariaDB is
stopped, the backup still succeeds and simply contains no database files.

## Restore

1. Tap **Restore** and pick an `androidvps-backup.tar.gz`.
2. The archive is staged inside Debian and checked for absolute paths or `..` entries.
3. Project files are **merged** into their folders. Existing files with the same name are
   replaced; files that are not in the archive (for example `vendor/`) are kept.
4. The archived manifest is imported, so nginx/Caddy/supervisor configs are regenerated and
   enabled projects start again. Projects marked as shared storage are moved from the staging
   area into `/mnt/projects/<slug>` before their configs are written.
5. MariaDB dumps are replayed into databases with the same name. Existing tables are
   overwritten by the dump.

Restoring on a fresh install leaves each project without its dependencies. Run the usual
install command in the Terminal, for example:

```sh
cd /root/projects/laravel && composer install
cd /root/projects/node-app && npm install
```

## Manifest only

**Settings → Projects → Export** writes just the project list as JSON. Import it on another
phone to recreate the definitions without copying files. Import validates duplicate folders,
reserved ports, and duplicate ports before replacing the list.

## Limits

- The archive is not encrypted. Store it somewhere you trust.
- MariaDB users and grants are not included; only database contents are dumped.
- A restore replaces the current project list. Export the current manifest first if you are
  experimenting.
