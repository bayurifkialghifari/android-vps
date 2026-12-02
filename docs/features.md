# Features

Status legend: **Working** · **Beta** · **Planned**

## Platform

| Feature | Status | Notes |
| --- | --- | --- |
| Debian 12 arm64 under proot | Working | Downloaded once, app-private |
| Foreground service + wake locks | Working | Keeps services alive with screen off |
| Orphan process cleanup | Working | Kills leftovers from a force-stop |
| Process-tree stop | Working | PPID scan via `/proc/<pid>/stat` |
| Crash restart with backoff | Working | Six attempts, 1 s → 30 s |
| Live CPU/RAM/storage/network | Working | 1 s sampling, 60 s CPU sparkline |
| Terminal with a real PTY | Working | `script` + bash, ANSI stripped |
| Terminal IME layout | Working | Keyboard sits above the input |
| Full reset | Working | Deletes the rootfs and every project |

## Web stack

| Feature | Status | Notes |
| --- | --- | --- |
| nginx on port 8080 | Working | Ports below 1024 are unavailable |
| PHP-FPM + SQLite | Working | PHP 8.2 from Debian by default |
| PHP multi-version | Working | Sury repository, 8.1–8.4 catalog |
| PHP default switching | Working | Rebuilds the stable socket link |
| Node demo on port 3000 | Working | Serves a small JSON status page |
| Node via nvm | Working | 18/20/22/24 catalog, PM2 on first install |
| Go via official tarball | Working | GVM-style directory |
| Python via uv | Working | Optional, per-project interpreters |
| Caddy as an alternative | Beta | Install and switch in Settings |
| MariaDB | Beta | `innodb_use_native_aio=0`, loopback only |
| PostgreSQL | Beta | Installed, not supervised (root restriction) |
| Supervisor | Working | For queue workers and long-lived commands |
| SSH server | Working | Configurable port, key auth default |
| SSH password auth | Working | Opt-in, set the password with `passwd` |
| Cloudflare Tunnel token mode | Working | Hostnames configured in the dashboard |

## Projects

| Feature | Status | Notes |
| --- | --- | --- |
| Project list and creation | Planned | Runtime, command, port, process mode |
| nginx/Caddy site generation | Planned | One site per project |
| PM2 process mode | Planned | Per-project Node interpreter |
| Supervisor presets | Planned | Laravel queue worker preset |
| Start/stop/restart per project | Planned | Logs per project |
| Git clone | Planned | Uses git inside Debian |

## Tunnel and networking

| Feature | Status | Notes |
| --- | --- | --- |
| Token mode | Working | `cloudflared tunnel run --token` |
| Connection state parsing | Working | Registered / terminated / failed |
| Named tunnel with credentials | Planned | Local ingress config |
| Routing UI | Planned | Hostname → local port |
| Health checks | Planned | HTTP probe per project |

## Databases

| Feature | Status | Notes |
| --- | --- | --- |
| Install MariaDB | Beta | Optional during stack install |
| Install PostgreSQL | Beta | Not auto-started |
| Create database/user | Planned | From the app |
| Connection details + copy | Planned | Loopback by default |
| Backup/restore | Planned | Dump to app storage |

## Developer experience

| Feature | Status | Notes |
| --- | --- | --- |
| English documentation | Working | `docs/` and top-level design docs |
| GitHub Actions CI | Working | Debug APK on push/PR |
| Tag releases | Working | Signed release when secrets exist |
| Diagnostics export | Working | Share activity and service logs |
| Crash reporting | Not planned | No telemetry by design |

## Known limits

- No Docker, systemd, or kernel namespaces.
- No ports below 1024.
- Android may kill child processes; raise the phantom process limit.
- Battery optimisation must be disabled for reliable background operation.
- MariaDB and PostgreSQL are heavy and remain beta under proot.
- The app is sideload-only because it downloads and executes binaries.
