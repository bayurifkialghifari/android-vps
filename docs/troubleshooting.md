# Troubleshooting

## The app cannot install Debian

- Check the connection; the archive is about 78 MB.
- Make sure the device has at least 1.5 GB free.
- If a partial download remains, remove Debian in Settings and retry.
- Corporate Wi-Fi may block GitHub raw content; try mobile data.

## apt is very slow or runs out of memory

proot adds overhead and apt unpacks a lot of small files. Close other apps, keep the screen
on, and install one runtime at a time. A 4 GB device may struggle with MariaDB and Go
installed together.

## A service says "Error" immediately

Open **Services → Logs** for that service. Common causes:

| Log | Cause | Fix |
| --- | --- | --- |
| `Address already in use` | Another process owns the port | Stop the server, then start again, or change the port in Settings |
| MCP returns 401 | Missing or stale bearer token | Copy the token again from Settings → MCP server |
| MCP refuses connections | MCP is off or bound to loopback | Enable it, then use `adb forward` or allow LAN access |
| `please specify user and group other than root` | PHP-FPM without `-R` | Update to a build that passes `-R` |
| `No such file or directory` for a socket | PHP default changed but socket link is stale | Restart the server |
| `Permission denied` | A binary is not executable | Reinstall the runtime |
| `cannot execute` | Wrong ABI | arm64 only |

## Services die when the screen is off

1. Disable battery optimisation in Settings.
2. Disable vendor battery savers for AndroidVPS.
3. Raise the phantom process limit (Android 12+):

```sh
adb shell device_config put activity_manager max_phantom_processes 2147483647
```

4. Keep the phone charging for long-running servers.

## Port 8080 is unreachable from another device

- Both devices must be on the same network.
- Check the phone's IP in Settings; the URL is `http://<ip>:8080`.
- Some routers enable client isolation; disable it.
- A VPN on the phone may capture traffic; exclude the app or turn the VPN off.

## PHP pages download instead of executing

nginx is not passing `.php` to PHP-FPM. Check:

```sh
ls -l /run/php/php-fpm.sock
/usr/sbin/php-fpm8.2 -t
```

If the socket is missing, start PHP-FPM from Services. If the default version changed,
restart the server so the stable link is recreated.

## SSH connection refused

- Enable SSH in Settings and make sure the service shows **Running**.
- Use the configured port: `ssh -p 2222 root@<ip>`.
- With key auth, the public key must be in `/root/.ssh/authorized_keys`.
- With password auth, set a password with `passwd` first.
- Check that the phone and client are on the same network.

If the server answers with `Permission denied (publickey)`:

- Confirm the key is on one line and has no Windows `\r`: `sed -i 's/\r$//' /root/.ssh/authorized_keys`.
- `chmod 700 /root/.ssh && chmod 600 /root/.ssh/authorized_keys`.
- The app runs sshd with `StrictModes=no` because proot reports uid 0 while files keep the
  Android app uid. Without it, sshd rejects a valid `authorized_keys`.

## Cloudflare Tunnel is not connecting

- Re-copy the token; explicit invalid-token errors halt retries until a new token is saved.
- Tap **Start tunnel** on the **Tunnel** screen (the connector runs standalone without
  starting Debian).
- Check that the connector log shows `Registered tunnel connection` (DNS comes from a
  host-managed `resolv.conf` bind-mounted into `/etc/resolv.conf`).
- In the dashboard, the public hostname must point to `http://localhost:<port>`.
- Restricted Wi-Fi or mobile networks sometimes block UDP/QUIC; switch **Protocol** to
  **HTTP/2** under **Tunnel → Background & protocol**.
- A 502 from Cloudflare means the local service is down or on the wrong port.

## The terminal has no prompt

- Debian may not be installed; install it from Home.
- Tap the refresh button to start a new shell.
- If the rootfs is corrupted, remove and reinstall Debian (this deletes data).

## `python -m venv` or `npm install` fails with EACCES / Permission denied

Android shared storage does not allow symlinks. Typical errors:

```
[Errno 13] Permission denied: 'lib' -> '.venv/lib64'
EACCES: permission denied, symlink '../image-size/bin/image-size.js'
```

Open **Projects → Terminal** on that project and retry. Shared projects keep
`node_modules`, `.venv`, and `venv` in app storage and bind-mount them into the project,
so symlinks are created on a normal filesystem. If an old partial folder exists on shared
storage, it is hidden by the mount; delete it from a file manager if you want the space
back. Creating the project on app storage also avoids the limitation entirely.

## The app was force-stopped and ports are still open

AndroidVPS sweeps same-uid processes at launch. If a port is still busy, force-stop the
app, wait a few seconds, and reopen it. As a last resort, reboot the phone.

## The APK will not install

- The device must be arm64.
- Uninstall an older build signed with a different key.
- Enable install from unknown sources for the file manager or ADB.

## MariaDB says "Access denied for user 'root'@'localhost'"

Debian configures root with the `unix_socket` plugin, which checks the kernel's peer uid.
proot reports uid 0 inside the guest, but the kernel still sees the Android app uid, so
root login over the socket fails. AndroidVPS creates a local `avps` admin account instead:

```sh
mariadb --defaults-extra-file=/root/.avps/mariadb.cnf
```

If that file is missing, remove and reinstall MariaDB from Runtimes. The data directory is
kept.

## PostgreSQL will not start

- PostgreSQL cannot run as root; the service starts it through Debian's `setpriv` as the
  `postgres` user. Check that the service entry shows that command under
  Services → Processes → Logs.
- The app passes `--sysvipc` to proot. Older builds without it fail with
  `could not create shared memory segment: Function not implemented`.
- The cluster lives in `/var/lib/postgresql/<version>/main`; if `PG_VERSION` is missing,
  remove and reinstall PostgreSQL from Runtimes. The installer re-runs `initdb` and
  recreates the `avps` admin user. Existing data directories are left alone.
- Connection failures for `root` are expected: Debian uses peer authentication and proot's
  fake uid 0 is not the kernel uid. Connect as the local admin instead:

```sh
psql -h 127.0.0.1 -U avps -d postgres
```

- The credentials are in `/root/.avps/postgres.cnf`; `/root/.pgpass` supplies the password
  automatically for `psql`.

## A scheduled job did not run

- The server must be running; cron is started and stopped with the server.
- The first job installs the `cron` package. Watch for **Installing cron…** in
  Services → Schedules.
- Cron has a one-minute resolution. A job scheduled for `* * * * *` first runs at the next
  minute boundary, not immediately.
- Open **Log** on the job. If it is empty, check that the cron service is **Running** under
  Services → Processes.
- Run the same command in the Terminal as root, from the job's working directory. Most
  failures are a missing file or a command that is not on `PATH`.

## The in-app update does not install

- Allow **Install unknown apps** for AndroidVPS when prompted.
- Releases from v0.6.0 onwards are signed with the AndroidVPS release key. They upgrade each
  other, but not the debug-signed v0.5.0 build. Export a project backup, uninstall the old
  app, and install v0.6.0 once.
- If the installer reports a signature mismatch, the installed app came from a different
  key. Uninstalling deletes Debian, projects, and databases, so back up first.
- If the download stops, check storage space and retry.
- The checksum is verified when GitHub provides a SHA-256 digest; a mismatch deletes the
  partial file.

## Logs

**Settings → Export logs** shares the activity log, installer output, and per-service
logs. Tokens and passwords are not included.
