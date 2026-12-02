# Changelog

All notable changes to AndroidVPS are documented here. The format follows
[Keep a Changelog](https://keepachangelog.com/en/1.1.0/) and the project uses
[Semantic Versioning](https://semver.org/).

## [Unreleased]

### Added

- Runtime manager UI with install, remove, and default selection.
- PHP multi-version support through the Sury repository.
- Node versions through nvm, with PM2 installed on the first version.
- Go through official arm64 tarballs in a GVM-style layout.
- Optional Python through uv.
- Caddy as an alternative web server.
- MariaDB, PostgreSQL, OpenSSH, and Supervisor installers.
- SSH server toggle, configurable port, and optional password authentication.
- System metrics: CPU, RAM, swap, storage, network rates and totals.
- 60-second CPU sparkline and process count.
- English product, design, Android, terminal, runtime, tunnel, build, and troubleshooting
  documentation.
- GitHub Actions CI and tag-release workflows.

### Changed

- nginx now reaches PHP through a stable socket symlink, so switching the default PHP
  version does not require editing nginx.
- PHP-FPM runs with `-R` because proot reports uid 0.
- The terminal hides the bottom navigation bar while the keyboard is open.
- The terminal input uses a single `imePadding()` and brings itself into view on focus.
- The About screen now states the correct proot license (GPL-2.0-or-later).

### Fixed

- Keyboard dead space in the terminal.
- Stale PHP socket after changing the default version.
- Services not stopping their whole process tree.
- Orphan processes surviving a force-stop.
- PHP-FPM refusing to start as root.
- CPU and network metrics being unavailable because Android blocks `/proc/stat` and
  `/proc/net/dev`.

## [0.1.0] - 2026-12-02

### Added

- Initial public release.
- Debian 12 arm64 installation.
- nginx, PHP 8.2, Node.js, SQLite stack.
- Optional MariaDB.
- Foreground service with wake locks.
- Terminal with a real PTY.
- Cloudflare Tunnel token mode.
- Diagnostics export.
- GPL-3.0 license and third-party notices.

[Unreleased]: https://github.com/bayurifkialghifari/android-vps/compare/v0.1.0...HEAD
[0.1.0]: https://github.com/bayurifkialghifari/android-vps/releases/tag/v0.1.0
