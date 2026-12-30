# Product Requirements Document

## AndroidVPS

AndroidVPS turns an Android phone or tablet into a small, self-contained Linux hosting
panel. It runs a Debian userland under proot, supervises web and database processes, and
lets the user install language runtimes and publish services through a Cloudflare Tunnel —
without root, Termux, aaPanel, systemd, or Docker.

- **Package:** `com.karuhundeveloper.androidvps`
- **Minimum Android:** 10 (API 29), arm64 only
- **License:** GPL-3.0
- **Status:** v0.8.2, signed releases

## Problem

Phones are powerful, always-on computers, but there is no friendly way to use one as a
small server. Existing options require root, a terminal emulator, a desktop Linux
distribution, or a separate VPS. AndroidVPS aims to make the phone a first-class hosting
target: install once, start services, add projects, and publish them.

## Target users

1. **Hobbyist developer** — wants to host a Laravel or Node app, a database, and a tunnel
   from a spare phone.
2. **Learner** — wants a real Debian shell and web stack on a device they already own.
3. **Small team / lab** — wants an internal staging box that fits in a pocket.

## Goals

- One-tap install of a Debian root filesystem and a working web stack.
- Multiple PHP versions, multiple Node versions, Go, optional Python.
- A process supervisor that survives screen-off and restarts crashed services.
- A project manager with per-project runtime, port, and process mode.
- Databases: MariaDB first-class, PostgreSQL next, MySQL experimental.
- SSH server with a configurable port.
- Cloudflare Tunnel in token mode, with a path to named tunnels.
- Live CPU, RAM, storage, and network monitoring.
- Clear, honest documentation of Android's limits.

## Non-goals for v1

- Running Docker containers. proot has no namespaces, cgroups, or overlayfs.
- Replacing a production VPS. There is no SLA, no battery backup, and Android may kill
  background processes.
- Arbitrary Linux distributions. Debian 12 arm64 is the supported base.
- x86 devices, 32-bit devices, or Android below 10.
- A multi-user control panel with authentication. The phone is the boundary.

## Functional requirements

### F1 — Debian installation

- Download Debian 12 arm64 once, verify the archive can be extracted, and unpack it into
  app-private storage.
- Configure DNS, apt sources, `/usr/sbin/policy-rc.d`, and a working shell.
- Show download and extraction progress.
- Allow a full reset that removes the root filesystem and every project inside it.

### F2 — Stack installation

- Install nginx, PHP-FPM, PHP CLI, SQLite, Node.js, curl, git, and basic tools.
- Optional MariaDB during stack install.
- Write a landing page that reports PHP version and whether nginx and Node are reachable.
- Stream installer output to the UI.

### F3 — Process supervision

- Start and stop the whole server, or individual services.
- Restart a crashed service with exponential backoff and a failure cap (with indefinite
  capped backoff for the Cloudflare Tunnel connector).
- Kill the entire process tree, not just the proot tracer.
- Clean up orphaned processes from a previous force-stop at app launch.
- Keep a foreground service and wake locks while the server is running.

### F4 — Runtime manager

- PHP: install and remove multiple versions side by side; choose the default used by
  PHP-FPM and the `php` command.
- Node: install and remove versions through nvm; install PM2 with the first version.
- Go: install official arm64 tarballs into a GVM-style directory.
- Python: optional, through uv and python-build-standalone.
- Caddy: optional alternative web server on port 8080.
- MariaDB and PostgreSQL: install and remove; data is preserved on removal.
- OpenSSH: install, enable, set the port, and optionally allow password sign-in.
- Supervisor: install for queue workers and other long-lived commands.

### F5 — Project manager

- Create a project from a directory or a git URL.
- Choose runtime and version, start command, port, and process mode (PM2, supervisor,
  or supervised process).
- Edit every field in place; saving stops the old process and starts the new one.
- Custom commands with `{port}`, `{host}`, `{webroot}`, and `PHP_BIN`, including
  `npm run dev`, `pnpm run dev`, and `php artisan serve`.
- Generate nginx/Caddy site configuration.
- Start, stop, restart, and view logs per project.
- Laravel preset: PHP-FPM site plus queue worker under supervisor (planned as a one-click
  preset; both halves already work manually).

### F6 — Databases

- Create and drop databases and users from the app.
- Show connection details and a copy button.
- Bind to `127.0.0.1` by default.
- Never expose a database port through the tunnel by accident.
- Bootstrap a local admin account because Debian's `unix_socket` root login cannot work
  through proot's uid mapping.

### F7 — SSH

- Toggle the server on and off.
- Configurable port in the range 1024–65535.
- Key authentication by default; password authentication opt-in.
- Generate host keys on install.

### F8 — Tunnel

- Token mode: paste a Cloudflare Tunnel token, run `cloudflared` standalone or alongside
  the server through `proot` with a host-managed `/etc/resolv.conf`, pass the token via
  `TUNNEL_TOKEN`, support Auto/QUIC/HTTP/2 protocol selection, auto-start, boot recovery,
  and persistent reconnection with indefinite capped backoff (halting only on explicit
  invalid-token errors).
- Route management: connect a scoped Cloudflare API token, select the tunnel, and edit
  hostname → local port routes. Applying writes the tunnel ingress and syncs DNS CNAMEs.
- Route validation rejects malformed hostnames and database/admin ports.
- Per-route test checks the local origin and the public HTTPS hostname.
- Multiple hostnames may point at the same project port.

### F9 — Monitoring

- CPU usage of the app and its supervised process trees.
- RAM used and total, swap used and total.
- App storage used and total.
- Network receive and transmit rates plus totals.
- 60-second CPU sparkline.
- Uptime and process count.

### F10 — Terminal

- Real PTY so bash line editing, colours, and curses programs work.
- Keyboard sits directly above the input field; no dead space.
- Extra keys: Ctrl-C, Tab, Esc, arrows, Clear.
- Command history via the shell itself.

### F11 — Updates

- Check the project's public GitHub Releases for a newer version.
- Download the APK with progress, verify its SHA-256 when GitHub provides a digest, and
  hand it to the system installer.
- Show the changelog from GitHub with a bundled offline fallback.
- Never download an APK from an untrusted host: releases and assets must come from
  `github.com/bayurifkialghifari/android-vps`.

## Non-functional requirements

- **Startup:** app opens to a usable screen in under two seconds after the rootfs exists.
- **Install size:** APK under 80 MB; rootfs about 300 MB on disk.
- **Battery:** server mode holds a partial wake lock and a Wi-Fi lock; idle monitoring
  samples once per second.
- **Reliability:** regular services restart up to six times before the supervisor gives
  up and shows the error; the Cloudflare Tunnel connector retries transient disconnects
  indefinitely with capped exponential backoff (`1s → 60s`).
- **Privacy:** no analytics, no telemetry, no account. Tokens live in
  EncryptedSharedPreferences.
- **Security:** database ports bind to loopback; the app does not request root; tokens are
  never written to logs or the repository.
- **Accessibility:** readable contrast, 48 dp touch targets, no colour-only status.

## Success metrics

- A new user can install Debian, install the stack, and load the landing page in under
  ten minutes on a 50 Mbps connection.
- Starting and stopping the server leaves no listening ports or orphan processes.
- A crashed nginx or PHP-FPM process is back within five seconds.
- The terminal accepts input with the keyboard open without manual scrolling.

## Milestones

| Phase | Scope | State |
| --- | --- | --- |
| 0 | Terminal IME fix, metrics, docs, public repo, CI, v0.1.0 | Done |
| 1 | Runtime manager UI, PHP/Node/Go/Python, Caddy, SSH, databases | Done |
| 2 | Project manager, PM2, supervisor workers, per-project ports | Done |
| 3 | Tunnel routing UI, health checks, monitoring polish | Done |
| 4 | Disk usage, log rotation, manifest, backup/restore, SSH key fix | Done |
| 5 | Scheduled jobs with cron, per-job logs | Done |
| 6 | PostgreSQL supervision, accessibility pass | Done |
| 7 | Signed releases with a dedicated keystore | Done |
| 8 | Shared-storage projects, ANSI terminal, MCP server, persistent tunnel supervision | Done |

## Open questions

- Should the app bundle a second rootfs variant with PHP preinstalled to shorten setup?
- How much of the project manager can work without a git binary or a remote?
- ~~Is PostgreSQL viable under proot with a fake non-root uid?~~ Yes: run it through
  `setpriv` with proot's `--sysvipc` extension, and supervise it with the stack.
- Should token mode support multiple hostnames from the app, or always defer to the
  Cloudflare dashboard?
