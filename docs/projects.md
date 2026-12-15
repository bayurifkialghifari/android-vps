# Projects

A project is one site, app, or worker with its own folder, runtime, and port. Open the
**Projects** tab to create, start, stop, restart, and inspect them.

Definitions are stored in `files/projects.json` in app storage. Generated configuration
lives inside Debian, so the same files are visible from the terminal.

## Creating a project

Tap **New** and fill in:

| Field | Meaning |
| --- | --- |
| Name | Display name. Also becomes the folder slug. |
| Runtime | PHP, Static, Node.js, Python, Go, or Worker. |
| Location | **App storage** (default, inside Debian) or **Shared storage** (visible to file managers and ADB). |
| Version | Installed runtime version. Not shown for Static and Worker. |
| Process mode | Site, Direct, PM2, or Supervisor, depending on the runtime. |
| Port | 1024–65535. 8080, 3000, 2222, 3306, 5432, and 2019 are reserved. |
| Web root | PHP and Static only. `public` for Laravel, `.` for the project root. |
| Start command | Direct, PM2, and Worker projects. `PORT` and `HOST` are injected. |
| Git URL | Optional. Clones into the folder instead of writing a starter app. |

Projects start disabled. Tap **Start** to write the generated configuration and run the
project. If the server is not running, starting a project starts the whole server.

## Shared storage

By default a project lives at `/root/projects/<slug>` inside Debian, in app-private
storage. Set **Location → Shared storage** to keep the files somewhere you can reach
without ADB or root:

```
/storage/emulated/0/AndroidVPS/projects/<slug>
```

That folder is bind-mounted into Debian at `/mnt/projects/<slug>`, so the generated nginx,
PM2, and supervisor configs use the same path the app shows on the card. Both paths are
printed under the project name.

Android 11 and newer requires the **All files access** permission for this. Tapping
**Shared storage** opens the system page when the permission is missing; grant it, return
to the app, and create the project.

Notes:

- The location is chosen at creation time and cannot change in place. Create a new project
  to move between app and shared storage.
- Files written from Android (a file manager, ADB push, a Git client) are immediately
  visible inside Debian. Keep the Android user in mind: files created on the phone are
  owned by the app's shared-storage group, not by root.
- Android shared storage does not support symlinks. Node.js and Python projects on shared
  storage therefore keep `node_modules`, `.venv`, and `venv` in app storage
  (`files/deps/<slug>/`) and bind-mount them over the project paths while Debian runs. The
  tools keep working normally, but those folders are not listed in a file manager. The
  rest of the project stays on shared storage.
- **Remove** deletes the project definition, generated config, and its internal dependency
  folder, but keeps the project files on both storage types.

## Editing a project

Tap **Edit** on a project card to change its name, version, process mode, port, web root,
or start command. Saving is safe while the project runs:

1. The old process is stopped first, including its whole process tree.
2. Generated vhost, PM2, or supervisor files are rewritten.
3. The project is started again with the new settings.

Runtime and folder cannot change in place; create a new project for a different runtime.
The slug and folder stay the same when you rename a project. For workers, the supervisor
program is restarted so the new launcher script takes effect immediately.

## Project terminal

Tap **Terminal** on a project card to open a shell in that project:

- The shell starts in the project folder (`/root/projects/<slug>` or
  `/mnt/projects/<slug>`).
- `PATH`, `PORT`, `HOST`, `NODE_ENV`, and `PHP_BIN` are the same values the project
  process gets, so `npm install`, `python3 -m venv .venv`, `composer install`, and the
  selected runtime version all work without extra setup.
- Interactive programs work: run the app by hand and type a bot token or password when it
  asks. The prompt is a real PTY, like the main Terminal tab.
- **Close** ends the shell. Long-running processes still belong in **Start** (Direct, PM2)
  or a Worker project, so they survive backgrounding.

The project terminal is independent from the global Terminal tab; both keep their own
scrollback while the app is open.

## Runtime and mode matrix

| Runtime | Mode | What runs |
| --- | --- | --- |
| PHP | Site | nginx or Caddy vhost on the project port, PHP-FPM over the shared socket |
| PHP | Direct | `php -S` from the selected version, using `$PHP_BIN` |
| Static | Site | nginx or Caddy vhost serving the web root |
| Node.js | Direct | `/bin/sh -c "<command>"` with the versioned Node on `PATH` |
| Node.js | PM2 | `pm2-runtime start ecosystem.config.js` |
| Python | Direct | `/bin/sh -c "<command>"` with the selected Python on `PATH` |
| Go | Direct | `/bin/sh -c "<command>"` with the selected Go on `PATH` |
| Worker | Supervisor | `supervisord` runs a generated program block |

## Generated files

| File | Purpose |
| --- | --- |
| `/root/projects/<slug>/` | App-storage project folder, starter files, or cloned repository |
| `/mnt/projects/<slug>/` | Shared-storage project folder (shown as `/storage/emulated/0/AndroidVPS/projects/<slug>` in Android) |
| `files/deps/<slug>/` | Internal `node_modules`, `.venv`, and `venv` for shared projects, bind-mounted into the project |
| `/etc/nginx/conf.d/avps-<slug>.conf` | nginx vhost for site projects |
| `/etc/caddy/conf.d/avps-<slug>.caddy` | Caddy vhost for site projects |
| `/root/projects/<slug>/ecosystem.config.js` | PM2 app definition |
| `/etc/supervisor/conf.d/avps-<slug>.conf` | Supervisor program block |
| `/root/.avps/workers/<slug>.sh` | Worker launcher with environment exports |
| `/root/.avps/logs/<slug>.log` | Worker standard output |
| `/root/.avps/logs/<slug>.err.log` | Worker standard error |

Site projects are served by the web server selected in **Settings → Web server**. Saving a
project reloads nginx or Caddy; the server itself keeps running.

## Start commands

Direct, PM2, and Worker projects run the command through `/bin/sh -c` in the project
folder. The selected runtime version is first on `PATH`, and the app substitutes:

| Placeholder | Value |
| --- | --- |
| `{port}` | The project port. |
| `{host}` | `0.0.0.0`. |
| `{webroot}` | Absolute path of the project web root. |

It also exports `PORT`, `HOST`, `NODE_ENV=production`, and `PHP_BIN` for PHP projects.
Anything the shell accepts works, for example:

```sh
npm run dev
pnpm run dev
node server.js
php artisan serve --host=0.0.0.0 --port={port}
"$PHP_BIN" -S 0.0.0.0:{port} -t {webroot}
php artisan queue:work --tries=3
```

## Ports

`nextPort()` picks the first free port from 8081 upward, skipping reserved ports and ports
already used by another project. Two projects cannot share a port. Change the port from
**Edit**; the old process stops before the new port is used. The manifest is plain JSON if
you prefer to edit it while the server is stopped.

The Cloudflare dashboard still decides which public hostname maps to
`http://localhost:<port>`. See [tunnel.md](tunnel.md).

## Process supervision

- Direct and PM2 projects are supervised by the app, with crash backoff and a whole-tree
  stop, the same as nginx and PHP-FPM.
- Workers are supervised by `supervisord`, which the app supervises in turn. Program blocks
  use `stopasgroup=true` and `killasgroup=true`, so a queue worker does not leave children
  behind.
- Stopping a project disables it. It stays disabled across app restarts and is not started
  by **Start server** until you enable it again.
- Removing a project stops its process first, then deletes its definition and generated
  configuration. Project files under `/root/projects` or `/mnt/projects` are kept on purpose.

## Logs

- Direct and PM2 projects show their recent output in the project card under **Logs**.
- Worker projects read `/root/.avps/logs/<slug>.log` and `.err.log`.
- Site projects show the nginx error log. Application logs depend on the framework; for
  Laravel use `storage/logs/laravel.log`.
- Logs rotate by size: once a file passes 2 MB it is renamed to `<name>.log.1` and the
  previous `.1` is dropped, so each log keeps at most one previous file. Rotation runs when
  a project starts, when its logs are opened, and for nginx when the server starts.

## Disk usage

Each project card shows how much space its folder uses. The measurement runs `du` inside
Debian on both project roots, so it counts the real files and not the host-side symlinks.
The Projects header shows the total for all defined projects.

## Health checks

- While the server is running, the app probes every enabled project that owns a port once
  every 12 seconds.
- Any HTTP response counts as healthy, including 404, because the probe is checking that
  the process is listening. Connection failures show **No response on port …**.
- The card shows the status code and round-trip latency, for example
  `Healthy · HTTP 200 · 10 ms`.
- A site project that only serves HTTPS or a non-HTTP protocol will show as unhealthy;
  the probe is deliberately plain HTTP on loopback.

From the terminal:

```sh
tail -f /root/.avps/logs/my-worker.log
supervisorctl status
pm2 list
```

## Starter apps

Without a Git URL the app writes a minimal starter:

- PHP: `public/index.php` that prints the PHP version.
- Static: `index.html`.
- Node: `package.json` and `server.js` that answer JSON on `PORT`.
- Python: `app.py` using `http.server` and `PORT`.
- Go: `go.mod` and `main.go` using `net/http` and `PORT`.
- Worker: no files; supply a command that already exists in your project.

## Git clone

A Git URL runs `git clone --depth 1` inside Debian after the project is created. The
operation is logged in the project panel. If cloning fails, the folder remains so you can
copy files in manually. Private repositories need credentials configured inside Debian, for
example an SSH key in `/root/.ssh`.

## Limits

- PHP **Site** projects share the default PHP-FPM version. To pin a project to another PHP
  version, use **Direct** mode with `$PHP_BIN`, or change the default in
  **Services → Runtimes**.
- Python and Go are installed per version but a project command must call the right binary;
  the app puts the selected version first on `PATH`.
- PM2 keeps its own daemon state in `/root/.pm2`. Removing a project does not run
  `pm2 delete`; use the terminal if you need to clean it.
- Shared storage needs the All files access permission on Android 11+. Without it the app
  falls back to app storage for new projects.
- Shared storage does not support symlinks, so Node and Python dependency folders are kept
  in app storage and hidden from the file manager. Disk usage on the card counts the
  project folder; dependency trees are counted separately in app storage.
- No Docker, systemd, or custom domains without the tunnel.
