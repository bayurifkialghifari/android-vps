# Design

## Overview

AndroidVPS is a single Android application that embeds a Debian 12 arm64 userland and
runs it through proot. Everything the user installs lives inside app-private storage. The
app is the supervisor, the control panel, and the terminal client.

```
┌───────────────────────────────────────────────────────────────┐
│ Android app                                                   │
│                                                               │
│  Compose UI ── ServerController ── RuntimeManager             │
│       │              │                  │                     │
│       │              ├── Proot ─────────┼── Debian rootfs    │
│       │              ├── TerminalSession│     ├── nginx      │
│       │              ├── MetricsSampler │     ├── PHP-FPM    │
│       │              └── Runner × N     │     ├── Node/PM2   │
│       │                                 │     ├── databases  │
│  Foreground service + wake locks        │     ├── sshd       │
│                                         │     └── cloudflared│
└───────────────────────────────────────────────────────────────┘
```

## Why proot

Android blocks `execve()` on files in app data for apps targeting SDK 29+. It still allows
`mmap(PROT_EXEC)` on those files. proot uses `ptrace` to intercept syscalls and rewrite
paths, so a Debian binary in app storage can run without root and without namespaces.

Consequences:

- No Docker, no cgroups, no overlayfs.
- No real `chroot`; proot fakes it.
- `fork()` may be rewritten to `clone()` by proot on some Android kernels.
- proot is a tracer: when the app dies, tracees can survive. The app kills the whole tree
  explicitly and sweeps orphans at startup.

proot, its loader, and cloudflared are bundled as `libproot.so`, `libproot-loader.so`,
and `libcloudflared.so` in `jniLibs/arm64-v8a`. Android extracts them to
`nativeLibraryDir`, the only executable location. `useLegacyPackaging` and
`extractNativeLibs=true` are required.

## Storage layout

```
filesDir/
├── debian/                 Debian root filesystem
│   ├── etc/php/<ver>/      PHP configuration
│   ├── root/.nvm/          Node versions
│   ├── root/.gvm/          Go versions
│   ├── root/.local/share/uv/python/
│   ├── run/php/            PHP-FPM sockets
│   ├── var/www/html/       Default site
│   └── root/app/           Node demo
├── shared/                 Bind-mounted at /mnt/shared
│   └── scripts/            install-stack.sh, runtime.sh
├── logs/
└── (cacheDir)/tmp/         PROOT_TMP_DIR
```

`Paths` owns this layout. `shared` is the only host directory deliberately exposed to the
guest.

## Process model

### Proot

`Proot` builds a command:

```
libproot.so -0 --link2symlink --kill-on-exit \
  -r <rootfs> -w /root \
  -b /dev -b /proc -b /sys \
  -b <shared>:/mnt/shared \
  /usr/bin/env -i HOME=/root ... <argv>
```

`-0` fakes uid 0. `PROOT_LOADER` and `PROOT_TMP_DIR` are set in the host environment.
`seccompWorks()` probes whether proot can fork with seccomp enabled; if not,
`PROOT_NO_SECCOMP=1` is set.

### Runner

Each service has a `Runner`:

- launches the process (directly for cloudflared, through proot otherwise);
- reads merged stdout/stderr into a 200-line ring buffer;
- exposes `STARTING`, `RUNNING`, `ERROR`, `STOPPED`;
- restarts with exponential backoff (1 s → 30 s) and gives up after six consecutive
  failures;
- on stop, kills the entire process tree using `/proc/<pid>/stat` PPID relationships.

`killTree()` is necessary because Android's kernel in scope does not expose
`/proc/<pid>/task/<tid>/children`, and `--kill-on-exit` does not always reach tracees when
the tracer is killed.

### Orphan cleanup

At controller construction, `killOrphans()` scans `/proc`, finds every process with the
app's uid except the current pid, and SIGKILLs it. A normal launch owns all of its
processes, so any other same-uid process is a leftover from a force-stop. proot tracees can
hide their status; when `/proc/<pid>/status` is unreadable the sweep falls back to the
command line and matches known guest programs.

## Services

`buildDefs()` derives the service list from what exists on disk:

| id | Condition | Command |
| --- | --- | --- |
| `nginx` | nginx installed and selected | `/usr/sbin/nginx -g "daemon off;"` |
| `caddy` | Caddy installed and selected | `/usr/local/bin/caddy run --config /etc/caddy/Caddyfile` |
| `php` | any PHP-FPM version | `/usr/sbin/php-fpm<ver> -F -R` |
| `node` | `/root/app/server.js` | `/usr/local/bin/node /root/app/server.js` |
| `project:<id>` | enabled direct/PM2 project | generated command with project env |
| `supervisord` | any enabled worker | `/usr/bin/supervisord -n -c /etc/supervisor/supervisord.conf` |
| `mariadb` | mariadbd installed | `mariadbd --user=root ...` |
| `ssh` | sshd installed and enabled | `/usr/sbin/sshd -D -p <port> ...` |
| `tunnel` | token saved | `cloudflared tunnel --no-autoupdate run --token ...` |

`-R` is required for PHP-FPM because proot reports uid 0, and PHP-FPM refuses to run as
root without it. The sandbox makes that acceptable.

### PHP sockets

Each PHP version listens on `/run/php/php<version>-fpm.sock`. nginx always points at the
stable name `/run/php/php-fpm.sock`. `prepareRuntime()` recreates that name as a symlink to
the current default version before services start. Changing the default restarts PHP-FPM.

### Web server switch

Only one of nginx and Caddy runs at a time. Switching stops the old server, reconciles the
service list, and starts the new one. Caddy's default Caddyfile uses `php_fastcgi` against
the stable socket and `file_server`, then imports `/etc/caddy/conf.d/*.caddy` for project
sites.

## Runtime manager

`RuntimeManager` is responsible for installation and discovery, not for running services.

- Installation runs `runtime.sh <kind> <action> <version>` inside Debian through proot.
- The script uses apt, nvm, official tarballs, uv, and GitHub releases.
- Discovery reads the filesystem:
  - PHP: `/etc/php/*/fpm/php-fpm.conf`
  - Node: `/root/.nvm/versions/node/*`
  - Go: `/root/.gvm/versions/go*`
  - Python: `/root/.local/share/uv/python/*`
  - daemons: their binary paths
- Defaults live in plain SharedPreferences. Secrets live in EncryptedSharedPreferences.
- Install/uninstall operations are serialized by a `busy` state; the UI disables other
  actions while one runs.

### PHP versions

Sury's repository supplies bookworm packages. Versioned packages are installed, and each
pool is edited to listen on a versioned socket, run as root, and use mode `0666`.
Installing one Sury version may also pull the unversioned `php-fpm` meta package and the
newest version it points at; the app only supervises the selected default.

### Node versions

nvm installs into `/root/.nvm`. The first install also installs PM2 globally. Project
definitions call the versioned `node` binary directly, so one PM2 daemon can serve projects
with different interpreters.

### Go and Python

Go uses official `go<version>.linux-arm64.tar.gz` archives in a GVM-style layout. Python
uses uv's managed python-build-standalone builds and is optional.

## Project manager

`ProjectManager` owns project definitions and generated configuration, but not process
supervision. Definitions are a JSON array in `files/projects.json`; generated files are
written into the rootfs so the guest can read them.

- **Site** projects (PHP, Static) get an nginx vhost and a Caddy site. The web server is
  reloaded after the change; no restart is needed.
- **Direct** projects (Node, Python, Go) become `project:<id>` service definitions. The
  command runs through `/bin/sh -c` with the selected runtime first on `PATH`, and `PORT`
  and `HOST` injected.
- **PM2** projects write `ecosystem.config.js` and run `pm2-runtime start` under the
  versioned Node interpreter.
- **Supervisor** projects write a program block plus a launcher script. `supervisord` is a
  normal service definition, so the app still owns the top of the tree.

`ProjectChange` events trigger a reconcile: new services are added, removed ones are
stopped, the web server is reloaded, and `supervisorctl update` is sent to a running
supervisord. Enabling a project while the server is stopped starts the server.

Editing a project stops the old process tree first, rewrites the generated files, and
starts the new definition. Worker commands live in a launcher script that supervisor does
not watch, so the app runs `supervisorctl restart avps-<slug>` after a worker edit instead
of relying on `update`.

## Terminal

`TerminalSession` starts `script -q -f -c "bash -l" /dev/null` inside proot. `script`
allocates a PTY, so line editing and curses work. The app reads raw bytes, strips ANSI
sequences, and keeps the last 2000 lines.

The Compose screen uses:

- `adjustResize` on the activity;
- a single `imePadding()`;
- a bottom bar that hides when the IME is visible;
- `BringIntoViewRequester` when the input gains focus.

This removes the dead space between the keyboard and the input field.

## Monitoring

Android 10+ denies apps access to `/proc/stat`, `/proc/loadavg`, and `/proc/net/dev`.
`MetricsSampler` therefore uses:

- `/proc/<pid>/stat` for the app and its supervised trees (readable for our uid);
- `/proc/meminfo` for RAM and swap;
- `StatFs` for app storage;
- `TrafficStats` for network totals and rates;
- `SystemClock.elapsedRealtime()` for uptime.

CPU is the share of total device capacity used by the server's process trees. Sampling is
once per second; 60 samples feed the sparkline.

## Tunnel

Token mode runs the bundled cloudflared with the token from encrypted storage. The app
parses its output for "Registered tunnel connection" and connection errors. Cloudflare owns
the tunnel configuration, so the app reads and writes it through the Cloudflare API.

`TunnelManager` stores a scoped API token in EncryptedSharedPreferences. On connect it
verifies the token, lists accounts and tunnels, and reads the selected tunnel's ingress.
Routes whose service is `http://localhost:<port>` or `http://127.0.0.1:<port>` become
editable rows; any other rule is preserved and written back unchanged. Applying replaces
the ingress array (editable routes first, preserved rules, then `http_status:404`) and
upserts a proxied CNAME `<tunnel-id>.cfargotunnel.com` for each hostname. Removed routes
delete their DNS record on the next apply. Cloudflare pushes the new config to the
connected connector, so no restart is needed.

## Updates

`Updater` reads `https://api.github.com/repos/bayurifkialghifari/android-vps/releases`.
Only non-prerelease releases with an APK asset are offered. The APK is downloaded into the
app cache, its size is checked, and the SHA-256 digest GitHub reports for the asset is
verified before the system installer is opened. A release APK must be signed with the same
key as the installed app; otherwise Android rejects the upgrade. When the keystore secrets
are absent the release workflow publishes a debug APK, which only upgrades builds from the
same workflow.

The changelog is fetched from `raw.githubusercontent.com` and cached. If the network is
unavailable the app falls back to the last cached copy or the `CHANGELOG.md` bundled at
build time.

## Databases

`DatabaseManager` talks to MariaDB through `mariadb --defaults-extra-file` using an `avps`
admin account created at install time. Debian's `unix_socket` root login cannot work
because the kernel reports the Android app uid to the server, while proot reports uid 0
inside the guest. The admin password is random, written to
`/root/.avps/mariadb.cnf` with mode 600, and never leaves the guest.

Databases and app users are created with `utf8mb4`. Passwords for app users are stored in
EncryptedSharedPreferences so the UI can show and copy the connection URL. Dropping a
database also drops its app user. Port 3306 is never added to a tunnel route automatically.

## Security model

- No root, no `su`, no system-wide changes.
- Tokens and passwords in EncryptedSharedPreferences; never logged.
- Database ports bind to `127.0.0.1`.
- SSH key auth by default; password auth is opt-in.
- The APK is sideload-only because it downloads and executes binaries.
- proot is GPL-2.0-or-later; cloudflared is Apache-2.0; the app is GPL-3.0.

## Failure modes

| Failure | Behaviour |
| --- | --- |
| Service crashes | Restart with backoff; give up after six failures |
| App force-stopped | Orphan sweep on next launch |
| Android kills children | Raise `max_phantom_processes`; battery exemption |
| Port already in use | Service exits; log shows the bind error |
| PHP-FPM refuses root | `-R` flag |
| nginx cannot reach PHP | Stable socket symlink recreated before start |
| Rootfs download fails | Retry from Home; partial archive removed |
| apt post-install starts a daemon | `policy-rc.d` returns 101 |

## UI design

- Dark, high-contrast palette: ink `#0B0C0E`, surface `#141619`, accent `#E3A455`.
- Six tabs: Home, Services, Projects, Terminal, Tunnel, Settings.
- Services has a segmented switch between supervised processes, runtimes, and databases.
- Projects shows one card per project with status, path, port, health, and actions.
- Settings includes update checks and a changelog viewer backed by GitHub Releases.
- Status is always shown with a dot, a label, and a colour.
- Destructive actions require confirmation.
- Logs are monospace and capped so the UI stays responsive.

## Roadmap

1. ~~Project manager with per-project runtime, port, and process mode.~~
2. ~~PM2 and supervisor integration.~~
3. ~~Database creation UI and health checks.~~
4. ~~In-app update checks and changelog viewer.~~
5. Named tunnels and routing UI.
6. Backup and restore of sites and databases.
7. Signed release pipeline with the keystore secrets enabled.
