# Features

Status legend: **Working** · **Beta** · **Planned**

## Platform

| Feature | Status | Notes |
| --- | --- | --- |
| Debian 12 arm64 under proot | Working | Downloaded once, app-private |
| Foreground service + wake locks | Working | Keeps services alive with screen off |
| Orphan process cleanup | Working | Kills leftovers from a force-stop, even when `/proc` hides them |
| Process-tree stop | Working | PPID scan via `/proc/<pid>/stat` |
| Crash restart with backoff | Working | Six attempts, 1 s → 30 s |
| Live CPU/RAM/storage/network | Working | 1 s sampling, 60 s CPU sparkline |
| Base CLI tools | Working | `sudo`, `curl`, `wget`, `nano`, `git`, `unzip`, `zip`, `xz`, `procps` |
| Terminal with a real PTY | Working | `script` + bash, ANSI colours and styles |
| Terminal IME layout | Working | Keyboard sits above the input |
| Terminal keys and font | Working | Ctrl C/D/Z/L, Tab, Esc, arrows, Home/End, PgUp/PgDn, paste, 9–22 sp |
| Terminal copy and scrollback | Working | Copy the whole transcript; follows output at the bottom |
| Full reset | Working | Deletes the rootfs and every project |

## Web stack

| Feature | Status | Notes |
| --- | --- | --- |
| nginx on port 8080 | Working | Ports below 1024 are unavailable |
| PHP-FPM + SQLite | Working | PHP 8.2 from Debian by default |
| PHP multi-version | Working | Sury repository, 8.1–8.6 catalog |
| PHP default switching | Working | Rebuilds the stable socket link |
| Composer | Working | Checksum-verified install with every PHP version |
| Node demo on port 3000 | Working | Serves a small JSON status page |
| Node via nvm | Working | 18/20/22/24 catalog, PM2 on first install |
| Go via official tarball | Working | GVM-style directory |
| Python via uv | Working | Optional, per-project interpreters |
| Caddy as an alternative | Beta | Install and switch in Settings |
| MariaDB | Working | `innodb_use_native_aio=0`, loopback only, local admin bootstrap |
| PostgreSQL | Working | Supervised under the `postgres` user, loopback only |
| Supervisor | Working | For queue workers and long-lived commands |
| SSH server | Working | Configurable port, key auth default |
| SSH password auth | Working | Opt-in, set the password with `passwd` |
| Cloudflare Tunnel token mode | Working | Standalone or with server; `proot` DNS bind + `TUNNEL_TOKEN` env |
| Route management from the app | Working | API token, ingress + DNS |

## Projects

| Feature | Status | Notes |
| --- | --- | --- |
| Project list and creation | Working | Runtime, version, command, port, process mode, app or shared storage |
| nginx/Caddy site generation | Working | One vhost per project, reloaded on change |
| PM2 process mode | Working | Per-version `pm2-runtime` |
| Supervisor workers | Working | Program blocks with process-group stop |
| Start/stop/restart per project | Working | Persisted, with per-project logs |
| Edit port, command, runtime version, mode | Working | Stops the old process, then starts the new one |
| Custom start commands | Working | `{port}`, `{host}`, `{webroot}`, `$PHP_BIN`, npm/pnpm/artisan |
| Runtime install progress | Working | Scrolls to the live apt log and highlights the running install |
| Git clone | Working | Depth-1 clone into the project folder |
| Shared-storage projects | Working | Optional `AndroidVPS/projects` on `/storage/emulated/0`, mounted at `/mnt/projects` |
| Automatic port allocation | Working | Starts at 8081; reserved ports skipped |
| HTTP health checks | Working | Status code and latency on each running project card |
| Laravel one-click preset | Planned | PHP site plus queue worker in one step |

## Tunnel and networking

| Feature | Status | Notes |
| --- | --- | --- |
| Token mode | Working | `cloudflared` via `proot` DNS bind, `TUNNEL_TOKEN` env, persistent backoff |
| Background & protocol controls | Working | Auto-start, boot restore, Auto / QUIC / HTTP/2 selector |
| Connection state parsing | Working | Connected / invalid-token halt / transient errors |
| Route management | Working | API token; ingress and DNS from the app |
| Connector switch | Working | Fetches the selected tunnel's token via API |
| Live tunnel status | Working | Re-reads the tunnel list every 15 s on the Tunnel screen |
| Routing UI | Working | Hostname → local port, multiple per project |
| Route test | Working | Local HTTP probe plus public HTTPS probe |
| Health checks | Working | HTTP probe every 12 s; shown on project cards |

## Databases

| Feature | Status | Notes |
| --- | --- | --- |
| Install MariaDB | Working | Optional during stack install |
| Install PostgreSQL | Working | Starts with the server, local `avps` superuser |
| Create database/user | Working | Services → Databases |
| Connection details + copy | Working | Generated password, loopback by default |
| Backup/restore | Working | Part of Settings → Backups |

## Operations

| Feature | Status | Notes |
| --- | --- | --- |
| Disk usage per project | Working | `du` inside Debian; total in the Projects header |
| Log rotation | Working | 2 MB per file, one `.1` kept |
| Manifest export/import | Working | Settings → Projects, JSON |
| Project backup | Working | `.tar.gz` with manifest, MariaDB dumps, and shared projects |
| Restore | Working | Validates paths, merges files, reimports the manifest |
| Scheduled jobs | Working | Services → Schedules, backed by Debian cron |
| Job logs and run now | Working | Per-job output under `/root/.avps/logs/jobs` |

## Developer experience

| Feature | Status | Notes |
| --- | --- | --- |
| English documentation | Working | `docs/` and top-level design docs |
| GitHub Actions CI | Working | Unit tests + debug APK on push/PR |
| Tag releases | Working | Signed APK with the dedicated release key |
| In-app update check | Working | GitHub Releases API, APK download and installer |
| Changelog viewer | Working | Fetched from GitHub, bundled fallback |
| Diagnostics export | Working | Share activity and service logs |
| MCP server | Working | Settings → MCP server, HTTP JSON-RPC, bearer token, opt-in shell tool |
| Crash reporting | Not planned | No telemetry by design |

## Known limits

- No Docker, systemd, or kernel namespaces.
- No ports below 1024.
- Android may kill child processes; raise the phantom process limit.
- Battery optimisation must be disabled for reliable background operation.
- MariaDB and PostgreSQL are heavy; run one database server at a time on low-memory devices.
- The app is sideload-only because it downloads and executes binaries.
