# AndroidVPS

A Debian server that lives inside an Android app. No root, no Termux, no aaPanel.

```
┌──────────────────────────────────────────────────────────────┐
│ Android app (Kotlin + Compose)                               │
│                                                              │
│  foreground service ── proot ── Debian 12                    │
│    ├── nginx / Caddy  :8080                                  │
│    ├── PHP-FPM        versioned unix sockets                 │
│    ├── Node + PM2     :3000                                  │
│    ├── projects        vhosts, direct apps, workers          │
│    ├── MariaDB        :3306 (optional, loopback)             │
│    ├── OpenSSH        :2222 (optional)                       │
│    └── cloudflared    token mode                             │
└──────────────────────────────────────────────────────────────┘
```

## What works

- **Debian 12 arm64** downloaded once, unpacked into app storage, run with proot.
- **Base CLI tools**: `sudo`, `curl`, `wget`, `nano`, `git`, `unzip`, `zip`, `xz`,
  `less`, and `procps`, so you can install and manage custom apps from the terminal.
- **Stack installer**: nginx, PHP 8.2 + SQLite, Node.js, SQLite CLI, optional MariaDB.
- **Runtime manager**: add and remove PHP 8.1–8.6, Node 18–24, Go, optional Python,
  Caddy, MariaDB, PostgreSQL, OpenSSH, and Supervisor.
- **Project manager**: PHP, static, Node, Python, Go, and worker projects, each with its
  own port, generated nginx/Caddy vhost or process definition, and start/stop/logs. Projects
  can live in app storage or in an opt-in shared folder visible to file managers and ADB;
  shared Node/Python projects keep `node_modules` and `.venv` on app storage so symlinks
  work. Every project also has a terminal that opens in its folder with its runtime `PATH`.
- **Supervisor** in a foreground service: start/stop/restart with backoff, per-service
  logs, whole-process-tree kill, and orphan cleanup after a force-stop.
- **Terminal** with a real PTY (`script`), so bash line editing, ANSI colours, 256-colour
  output, and true colour work. The keyboard sits directly above the input field; extra keys
  cover Ctrl C/D/Z/L, Tab, Esc, arrows, Home/End, PgUp/PgDn, paste, and font sizing.
- **System monitoring**: CPU, RAM, swap, storage, network rates and totals, uptime, process
  count, and a 60-second CPU sparkline.
- **SSH server** with a configurable port, key auth by default, optional password auth.
- **Cloudflare Tunnel** with two parts: a standalone connector token that runs
  `cloudflared` persistently in the background (through `proot` with synced DNS, `TUNNEL_TOKEN`
  env, auto-start, boot recovery, network-change wakeup, and Auto/QUIC/HTTP/2 selection),
  and an optional scoped API token that lets you edit hostname → port routes and DNS from
  the app.
- **Databases**: create MariaDB databases and users, copy connection URLs, and drop them
  again from Services → Databases.
- **Health checks**: running projects show an HTTP status code and latency.
- **Operations**: disk usage per project, size-based log rotation, project manifest
  export/import, and one-file backups of app-storage and shared project folders plus MariaDB
  dumps.
- **Scheduled jobs**: cron commands managed from Services → Schedules, with presets,
  pause/resume, run now, and per-job logs.
- **PostgreSQL**: supervised on `127.0.0.1:5432` under the `postgres` user, with a local
  `avps` superuser and credentials in `/root/.avps/postgres.cnf`.
- **MCP server** (optional): a loopback-first Model Context Protocol endpoint so AI clients
  can inspect and manage services, projects, logs, and schedules. Bearer token auth, opt-in
  LAN access, and an opt-in root shell tool.
- **In-app updates**: check GitHub Releases, download the APK, verify its checksum, and
  open the system installer. Settings also shows the changelog.
- **Background persistence**: `START_STICKY` foreground service, battery/Wi-Fi locks,
  network-change DNS refresh, and optional boot/app-update restoration.

## Requirements

- Android 10+ (API 29), arm64 device.
- About 1.5 GB free storage for Debian plus the stack.
- Sideload only. An app that downloads and executes binaries cannot ship on Google Play.
- For Cloudflare: an existing tunnel, its connector token, and optionally an API token to
  manage routes from the app.

## Install

Download the APK from [Releases](https://github.com/bayurifkialghifari/android-vps/releases)
and sideload it, or build it yourself.

Releases from v0.6.0 are signed with the AndroidVPS release key. If you are on a
debug-signed build (v0.5.0 or older), export a project backup, uninstall the app, then
install v0.6.0. Uninstalling deletes Debian, projects, and databases.

## First run

1. **Install Debian** — downloads about 78 MB, unpacks about 300 MB.
2. **Install stack** — apt installs nginx/PHP/Node/SQLite; MariaDB is a checkbox.
3. **Start server** — nginx serves `http://<phone-ip>:8080`, Node serves `:3000`.
4. **Add runtimes** — Services → Runtimes for more PHP/Node versions, Go, SSH, Caddy, and
   databases.
5. **Create a project** — Projects → New. Pick a runtime and port; the app writes the
   starter files and generated server config.
6. **Tunnel** — paste the connector token, or add an API token and pick a tunnel then tap
   **Use this tunnel for the connector**. Add hostname → port routes and apply them.

## Connect an AI agent (MCP)

v0.8.0 can expose a [Model Context Protocol](https://modelcontextprotocol.io) server so an
AI client on the same network can inspect and manage the stack. It is off by default.

1. Install Debian, install the stack, and tap **Start server** on Home.
2. Open **Settings → MCP server** and turn on **MCP server**.
3. Turn on **Allow LAN access**, then copy the endpoint (`http://<phone-ip>:8790/mcp`) and
   the bearer token.
4. Add them to your client. Claude Code:

   ```sh
   claude mcp add --transport http androidvps http://192.168.1.10:8790/mcp \
     --header "Authorization: Bearer <token>"
   ```

5. Test from the laptop:

   ```sh
   curl -s http://192.168.1.10:8790/mcp \
     -H "Authorization: Bearer <token>" \
     -H "Content-Type: application/json" \
     -d '{"jsonrpc":"2.0","id":1,"method":"tools/list","params":{}}'
   ```

If the browser shows `405 Method Not Allowed`, the endpoint is reachable; MCP only accepts
`POST`. See [docs/mcp.md](docs/mcp.md) for Cursor and VS Code configs, stdio bridges, ADB
forwarding, the tool list, security notes, and troubleshooting.

## Build

```powershell
$env:JAVA_HOME = "C:\path\to\jdk-21"
$env:Path = "$env:JAVA_HOME\bin;$env:Path"
.\gradlew.bat assembleDebug
adb install -r app\build\outputs\apk\debug\app-debug.apk
```

`local.properties` must point at an Android SDK with platform 36 and build-tools 36.
See [docs/building.md](docs/building.md) for release signing and CI.

The APK bundles `libproot.so`, `libproot-loader.so` and `libcloudflared.so` from
[Homedroid](https://github.com/sudiptacmd/homedroid) and Cloudflare. They are real
executables named `lib*.so` so Android extracts them to `nativeLibraryDir`, the only place
an app targeting SDK 29+ may execute from. `useLegacyPackaging` and `extractNativeLibs`
are required for that.

## Documentation

| Document | Contents |
| --- | --- |
| [PRD.md](PRD.md) | Product requirements, users, scope, milestones |
| [DESIGN.md](DESIGN.md) | Architecture, process model, storage, security |
| [docs/features.md](docs/features.md) | Feature matrix and status |
| [docs/android.md](docs/android.md) | Android limits, permissions, ports, battery |
| [docs/terminal.md](docs/terminal.md) | PTY, keyboard layout, key row |
| [docs/runtimes.md](docs/runtimes.md) | PHP, Node, Go, Python, Caddy, databases, SSH |
| [docs/projects.md](docs/projects.md) | Project model, process modes, generated files |
| [docs/backup.md](docs/backup.md) | Backups, restore, and manifest export |
| [docs/schedules.md](docs/schedules.md) | Cron jobs, schedule format, job logs |
| [docs/tunnel.md](docs/tunnel.md) | Cloudflare Tunnel setup and security |
| [docs/mcp.md](docs/mcp.md) | MCP server, client setup, tools, and security |
| [docs/building.md](docs/building.md) | Build, sign, CI, project layout |
| [docs/troubleshooting.md](docs/troubleshooting.md) | Common failures and fixes |
| [docs/roadmap.md](docs/roadmap.md) | Planned releases |
| [CHANGELOG.md](CHANGELOG.md) | Release history |
| [CONTRIBUTING.md](CONTRIBUTING.md) | Development guidelines |

## Layout

```
app/src/main/java/com/karuhundeveloper/androidvps/
├── core/
│   ├── Paths.kt             app storage + nativeLibraryDir
│   ├── Proot.kt             proot command/env builder
│   ├── Rootfs.kt            download, xz unpack, DNS/apt setup
│   ├── Tar.kt               rootfs-safe tar extractor
│   ├── Proc.kt              process-tree helpers
│   ├── TerminalSession.kt   PTY shell through `script`
│   ├── Metrics.kt           CPU/RAM/disk/network sampler
│   ├── Settings.kt          non-secret preferences
│   ├── RuntimeManager.kt    install and discover runtimes
│   ├── ProjectManager.kt    project definitions and generated config
│   ├── DatabaseManager.kt   MariaDB databases, users, and credentials
│   ├── BackupManager.kt     project + database archives, manifest restore
│   ├── ScheduleManager.kt   cron jobs, runner scripts, job logs
│   ├── HealthMonitor.kt     HTTP probes for running projects
│   ├── TunnelSupervisor.kt  tunnel args, DNS format, log parser, backoff policy
│   ├── Updater.kt           GitHub release check, APK download, changelog
│   └── ServerController.kt  state, stack install, supervisor
├── service/
│   ├── BootReceiver.kt      boot & app-update state restore
│   └── ServerService.kt     foreground service, locks, network callback, notification
└── ui/                      Compose screens (Home, Services, Projects, Terminal, Tunnel, Settings)
```

## Limits (by design)

- **Docker cannot run.** proot has no namespaces, cgroups or overlayfs. Use a remote
  Docker host or QEMU if you truly need it.
- **No systemd.** Services are supervised by the app; `policy-rc.d` blocks package
  post-install scripts from trying to start daemons.
- **Ports below 1024 are unavailable.** nginx listens on 8080, not 80.
- **Databases are heavy.** MariaDB runs with `innodb_use_native_aio=0`; PostgreSQL runs
  under the `postgres` user through `setpriv`, backed by proot's `--sysvipc` extension.
- **Android may kill children.** On Android 12+, raise the phantom process limit:
  `adb shell device_config put activity_manager max_phantom_processes 2147483647`
- **Battery optimisation** must be disabled for reliable background operation.
- **The phone is not a production server.** Backups are manual, and there is no SLA or
  battery redundancy.

## Screenshots

| Home | Projects |
| --- | --- |
| <img src="docs/screenshots/home.png" width="320" alt="Home screen with CPU, RAM, storage and network metrics"> | <img src="docs/screenshots/projects.png" width="320" alt="Project cards with health checks"> |
| **Services** | **Runtimes** |
| <img src="docs/screenshots/services.png" width="320" alt="Supervised processes"> | <img src="docs/screenshots/runtimes.png" width="320" alt="PHP and Node runtime versions"> |
| **Databases** | **Terminal** |
| <img src="docs/screenshots/databases.png" width="320" alt="MariaDB database manager"> | <img src="docs/screenshots/terminal.png" width="320" alt="Terminal with sudo and php -v"> |
| **Cloudflare Tunnel** | **Public routes** |
| <img src="docs/screenshots/tunnel.png" width="320" alt="Cloudflare Tunnel connector, account and tunnel selection"> | <img src="docs/screenshots/tunnel-routes.png" width="320" alt="Public routes mapping hostnames to local project ports"> |
| **Settings** | **MCP server** |
| <img src="docs/screenshots/settings.png" width="320" alt="Settings with update checks and changelog"> | <img src="docs/screenshots/mcp.png" width="320" alt="MCP server settings with endpoint, port, LAN and shell toggles, and token actions"> |
| **Schedules** | |
| <img src="docs/screenshots/schedules.png" width="320" alt="Scheduled cron jobs with presets, run now, and per-job logs"> | |

Screenshots are from a Lenovo TB320FC running Android 15.

## License

GPL-3.0. Bundled proot and loader come from Homedroid (proot is GPL-2.0-or-later);
cloudflared is Apache-2.0. See [NOTICE](NOTICE).
