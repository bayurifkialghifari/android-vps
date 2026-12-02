# Runtimes

Open **Services → Runtimes** to install, remove, and select versions. Only one operation
runs at a time; the log panel shows the installer output.

## PHP

- Versions: 8.1, 8.2, 8.3, 8.4, 8.5, 8.6 (Sury repository for bookworm).
- The Debian stack installs 8.2 first. Add others as needed.
- Each version has its own FPM pool and listens on `/run/php/php<version>-fpm.sock`.
- nginx points at `/run/php/php-fpm.sock`; the app keeps that name linked to the default
  version.
- Changing the default restarts PHP-FPM. nginx does not need a reload.
- PHP-FPM runs with `-R` because proot reports uid 0.
- Every PHP install also installs **Composer** to `/usr/local/bin/composer`, using the
  checksum-verified installer from getcomposer.org. If Composer is already present it is left
  alone.

Check from the terminal:

```sh
php -v
composer --version
/usr/sbin/php-fpm8.4 -t
```

## Node.js

- Versions: 18, 20, 22, 24 through nvm.
- The first install also installs PM2 globally.
- The stack also ships a standalone Node at `/usr/local/bin/node` for the demo app.
- nvm versions live in `/root/.nvm/versions/node/`.
- The default is an nvm alias. Projects call the versioned binary directly, so different
  projects can use different Node versions.

```sh
node -v
npm -v
pm2 -v
```

## Go

- Official arm64 tarballs, stored in `/root/.gvm/versions/go<version>`.
- `go` and `gofmt` are linked into `/usr/local/bin` when a default is set.
- gvm source builds are not used; the official tarball is faster and reproducible.

```sh
go version
```

## Python

- Optional; not installed by default.
- Uses uv with python-build-standalone builds.
- Versions are selected per project; there is no global default.
- Install `uv` once; it lives in `/root/.local/bin/uv`.

```sh
uv python list
```

## Caddy

- Alternative web server on port 8080.
- Install from Runtimes, then switch in **Settings → Web server**.
- The default Caddyfile:

```caddyfile
:8080 {
    root * /var/www/html
    encode gzip
    php_fastcgi unix//run/php/php-fpm.sock
    file_server
}
import /etc/caddy/conf.d/*.caddy
```

The import line lets project sites live in `/etc/caddy/conf.d/`.

- nginx stays installed; only one web server runs at a time.
- Caddy's automatic HTTPS is not useful here because Android cannot bind port 443.
  Terminate TLS at Cloudflare.

## MariaDB

- Install from Runtimes or check the box during stack installation.
- Bound to `127.0.0.1:3306`.
- `innodb_use_native_aio=0` is required under proot.
- Data lives in `/var/lib/mysql` and is kept when the package is removed.
- The installer creates a local `avps` admin user. Its credentials live in
  `/root/.avps/mariadb.cnf` (mode 600) because Debian's `unix_socket` root login cannot
  see proot's fake uid 0.
- **Services → Databases** creates and drops application databases and users, generates
  passwords, and copies a ready-to-use connection URL.

```sh
mariadb --defaults-extra-file=/root/.avps/mariadb.cnf
```

- Removing MariaDB purges the server packages but leaves `/var/lib/mysql` and the admin
  defaults file in place, so reinstalling keeps existing databases.

## PostgreSQL

- Install from Runtimes. The app supervises it with the rest of the stack.
- Bound to `127.0.0.1:5432`; data lives in `/var/lib/postgresql/<version>/main`.
- proot reports uid 0, and PostgreSQL refuses to run as root. The runner uses Debian's
  `setpriv` to drop to the `postgres` user before the server starts.
- proot's `--sysvipc` extension provides the System V shared memory and semaphores that
  PostgreSQL expects. Without it, `initdb` fails with
  `could not create shared memory segment: Function not implemented`.
- The installer creates a local `avps` superuser. Credentials are in
  `/root/.avps/postgres.cnf` (mode 600), and `/root/.pgpass` makes password prompts
  unnecessary for the `avps` user.

```sh
psql -h 127.0.0.1 -U avps -d postgres
```

Create an application database and user:

```sh
psql -h 127.0.0.1 -U avps -d postgres \
  -c "CREATE USER app WITH PASSWORD 'secret';" \
  -c "CREATE DATABASE app OWNER app;"
```

- Removing PostgreSQL purges the server packages but leaves `/var/lib/postgresql` and the
  admin files in place, so reinstalling keeps existing databases.

## OpenSSH

- Install from Runtimes, then enable in **Settings → Remote access**.
- Default port: 2222. Range: 1024–65535.
- Host keys are generated during install.
- Key authentication is enabled by default. Put your public key in
  `/root/.ssh/authorized_keys`.
- sshd runs with `StrictModes=no` because proot reports uid 0 while files keep the Android
  app uid; otherwise sshd rejects the key file. The `.ssh` directory is still protected by
  the app sandbox.
- Password authentication is opt-in. Set a root password in the terminal with `passwd`.

```sh
ssh -p 2222 root@<phone-ip>
```

## Supervisor

- Install from Runtimes.
- Configuration lives in `/etc/supervisor/conf.d/`.
- Worker projects write a program block with `stopasgroup=true` and `killasgroup=true`, so
  queue workers do not leave orphans.
- The app supervises `supervisord` itself. Start a worker from the Projects tab; the
  supervisor starts automatically when the first worker is enabled.
- Manual use:

```sh
supervisord -c /etc/supervisor/supervisord.conf
supervisorctl status
```

## Where versions are stored

| Runtime | Path |
| --- | --- |
| PHP | `/etc/php/<version>`, `/usr/sbin/php-fpm<version>` |
| Node | `/root/.nvm/versions/node/v<version>` |
| Go | `/root/.gvm/versions/go<version>` |
| Python | `/root/.local/share/uv/python/` |
| Caddy | `/usr/local/bin/caddy`, `/etc/caddy/Caddyfile` |
| MariaDB | `/usr/sbin/mariadbd`, `/var/lib/mysql` |
| PostgreSQL | `/usr/lib/postgresql/<version>`, `/var/lib/postgresql` |
| SSH | `/usr/sbin/sshd`, `/etc/ssh` |
| Supervisor | `/usr/bin/supervisord`, `/etc/supervisor` |

## Disk usage

Approximate, after the stack:

| Item | Size |
| --- | --- |
| Debian rootfs | 300 MB |
| nginx + PHP + Node + tools | 250 MB |
| Each extra PHP version | 80–120 MB |
| Each nvm Node version | 60–100 MB |
| Go | 250 MB |
| MariaDB | 200 MB |
| PostgreSQL | 150 MB |

Install only what you need.
