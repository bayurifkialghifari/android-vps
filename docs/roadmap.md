# Roadmap

## v0.1.0 — foundation

- Debian 12 arm64 under proot.
- Stack installer: nginx, PHP, Node, SQLite, optional MariaDB.
- Process supervisor with crash backoff and tree kill.
- Terminal with a real PTY and fixed IME layout.
- CPU, RAM, storage, and network monitoring.
- Cloudflare Tunnel token mode.
- Runtime manager: PHP, Node, Go, Python, Caddy, MariaDB, PostgreSQL, SSH, Supervisor.
- SSH server with a configurable port.
- English documentation, CI, and tag releases.

## v0.2.0 — projects and updates

- Project model: name, path, runtime, version, command, port, process mode.
- Create from a starter app or `git clone`.
- nginx/Caddy site generation and reload.
- Start, stop, restart, and logs per project.
- Edit name, version, mode, port, web root, and command in place; the old process stops
  before the new one starts.
- Custom commands with placeholders and runtime-aware `PATH`.
- PM2 mode for Node, with a per-project interpreter.
- Supervisor mode for workers and custom commands.
- HTTP health checks on project cards, with status code and latency.
- In-app update check against GitHub Releases: download the APK, verify its SHA-256, and
  hand it to the system installer.
- Changelog viewer in Settings, fetched from GitHub with a bundled offline fallback.
- MariaDB database manager: create and drop databases and users, generate passwords, and
  copy connection URLs.
- Still planned: a one-click Laravel preset that creates the site and queue worker together.

## v0.2.1 — polish

- Base CLI tools in the stack: `sudo`, `curl`, `wget`, `nano`, `git`, `unzip`, `zip`,
  `xz`, `less`, and `procps`.
- Screenshots of every main screen in the README.

## v0.3.0 — routing

- Connect a scoped Cloudflare API token from the app, stored in EncryptedSharedPreferences.
- Read existing token-mode tunnels and their ingress rules from Cloudflare.
- Hostname → local port routing UI with validation and per-route test.
- Apply rewrites the remote tunnel ingress; DNS CNAMEs are created or updated automatically.
- Multiple public hostnames per project; removed routes also remove their DNS record.
- Database and admin ports are blocked from routing.

## v0.4.0 — operations

- Disk usage per project, measured inside Debian and shown on the Projects screen.
- Size-based log rotation for worker and nginx logs.
- Project manifest export/import as JSON.
- Backup and restore: one archive with project folders, the manifest, and MariaDB dumps.
- SSH key authentication fixed under proot by disabling sshd's ownership check.

## v0.4.1 — schedules

- Cron-backed scheduled jobs in Services → Schedules: five-field schedules, presets,
  per-job working directory, pause/resume, run now, and output logs.
- Debian cron installed on demand and supervised with the server; `cron` is also part of
  the stack installer.

## v0.5.0 — hardening

- PostgreSQL supervised under the `postgres` user with `setpriv`, backed by proot's
  `--sysvipc` extension, with a local `avps` superuser and docs.
- Accessibility pass: tab semantics, TalkBack labels on icon buttons and toggles, 48 dp
  touch targets, and layouts that survive larger system font sizes.
- MySQL 8 evaluated: Oracle's APT repository has no arm64 Debian packages, so MariaDB stays
  the MySQL-compatible option.
- Signed release pipeline deferred until a release keystore is available; v0.5.0 ships
  debug-signed like previous versions.

## v0.6.0 — signed releases

- Release keystore generated and stored outside the repository; its values are configured
  as GitHub Actions secrets.
- Tag releases now publish `androidvps-v<version>.apk`, signed with a dedicated 4096-bit
  RSA key, instead of a debug-signed fallback.
- Local `assembleRelease` builds read the gitignored `keystore.properties`, with the same
  certificate as CI.
- Existing debug-signed installs must be backed up and uninstalled once before installing
  v0.6.0.

## v0.7.0 — shared storage and terminal

- Projects can live on shared storage at `/storage/emulated/0/AndroidVPS/projects`, gated by
  Android's All files access permission and bind-mounted at `/mnt/projects` inside Debian.
  Project cards show both the Android and Debian paths.
- Backups include shared projects and restore moves them back to `/mnt/projects` after
  importing the manifest.
- The terminal renders ANSI colours and styles, handles carriage returns and backspaces in
  place, copies the whole transcript, remembers a 9–22 sp font size, and adds Ctrl D/Z/L,
  Home, End, PgUp, PgDn, Paste, and font buttons.
- The terminal only auto-scrolls while it is at the bottom, so reading older output is not
  interrupted by new lines.

## v0.8.0 — MCP server

- Optional Model Context Protocol server over HTTP JSON-RPC at `POST /mcp`, off by default.
- Loopback-only unless **Allow LAN access** is enabled; every request needs a bearer token
  kept in EncryptedSharedPreferences, with copy and rotate actions in Settings.
- Read tools for server status, services, projects, project logs, and schedules; write tools
  for starting and stopping services, projects, and the whole stack, plus running and
  pausing scheduled jobs.
- Opt-in `run_command` tool for root shell access inside Debian, hidden from `tools/list`
  until **Shell command tool** is enabled.

## v0.8.1 — shared-storage dependencies and project terminals

- Shared projects keep `node_modules`, `.venv`, and `venv` in app storage and bind-mount
  them into the project while Debian runs, because Android shared storage has no symlink
  support. This fixes `npm install` (`EACCES` on `.bin` links) and
  `python3 -m venv` (`EPERM` on `.venv/lib64`).
- Every project card has a **Terminal** action that opens a PTY shell in the project folder
  with its runtime environment, so dependencies can be installed and secrets entered
  without leaving the app.
- Removing a project clears its internal dependency folder, and backups skip `.venv` and
  `venv` in addition to `node_modules`.

## v0.8.2 — persistent Cloudflare Tunnel

- `libcloudflared.so` runs through `proot --kill-on-exit -b <resolv.conf>:/etc/resolv.conf`
  using Android's active `LinkProperties` DNS servers (`1.1.1.1` / `8.8.8.8` fallback) so
  the connector works standalone without a Debian rootfs or terminal.
- Connector tokens pass via the `TUNNEL_TOKEN` environment variable instead of `--token`
  CLI arguments.
- `TunnelSupervisor` and `TunnelRetryPolicy` add indefinite capped exponential backoff
  (`1s → 60s`), reset after 15 seconds of stable uptime, and halt only on explicit
  invalid-token errors.
- `ServerService` gains `START_STICKY`, low-latency Wi-Fi lock, `NetworkCallback` DNS
  refresh/wakeup, and `onTaskRemoved` restore; `BootReceiver` restores desired state on
  `BOOT_COMPLETED` and `MY_PACKAGE_REPLACED`.
- Tunnel screen adds **Auto-start tunnel**, **Start on device boot**, and **Protocol**
  (**Auto** / **QUIC** / **HTTP/2**) controls; `ci.yml` now runs `testDebugUnitTest`.

## Next — v0.9.0 ideas

- Low-memory device testing and tuning (one database at a time, smaller defaults).
- Localization once the English strings are extracted.
- Continued device testing across Android versions.

## Ideas, not commitments

- Multiple Debian images (Alpine, Ubuntu).
- A web-based panel served from the phone itself.
- SFTP support through SSH.
- One-click Laravel/WordPress installers.
- Remote access to the panel through the tunnel.
- Widgets for server status.
