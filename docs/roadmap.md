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

## v0.2.0 — projects

- Project model: name, path, runtime, version, command, port, process mode.
- Create from an existing directory or `git clone`.
- nginx/Caddy site generation and reload.
- Start, stop, restart, and logs per project.
- PM2 mode for Node, with a per-project interpreter.
- Supervisor mode for workers and custom commands.
- Laravel preset: public directory, PHP-FPM, queue worker.

## v0.3.0 — data and routing

- Database creation UI for MariaDB.
- Connection details with copy.
- Named Cloudflare Tunnel with local ingress.
- Hostname → port routing UI.
- HTTP health checks and status badges.

## v0.4.0 — operations

- Backup and restore for sites and databases.
- Scheduled jobs (cron-like) inside Debian.
- Log rotation.
- Disk usage per project.
- Import/export of the project manifest.

## v0.5.0 — hardening

- PostgreSQL supervised under a fake non-root uid.
- MySQL 8 evaluation.
- Signed release pipeline and update checks.
- More device testing.
- Accessibility and localization pass.

## Ideas, not commitments

- Multiple Debian images (Alpine, Ubuntu).
- A web-based panel served from the phone itself.
- SFTP support through SSH.
- One-click Laravel/WordPress installers.
- Remote access to the panel through the tunnel.
- Widgets for server status.
