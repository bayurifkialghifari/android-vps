# Android notes

Android is not a normal Linux host. This page lists the constraints that shaped the app
and the settings that keep it reliable.

## Supported devices

- Android 10 (API 29) or newer.
- arm64 (`arm64-v8a`) only.
- At least 3 GB RAM recommended; 8 GB or more for databases.
- About 1.5 GB free storage for Debian plus the stack.
- The APK is sideload-only. Google Play policy does not allow downloading and executing
  binaries in this way.

## Why proot instead of root

Rooting a phone is invasive, device-specific, and often impossible. proot uses `ptrace` to
emulate a root filesystem and fake uid 0, so Debian binaries can run inside app storage.
The trade-offs are real:

- No kernel namespaces, cgroups, or overlayfs, so Docker cannot work.
- No systemd; the app supervises processes itself.
- `fork()` may need proot's `clone()` rewrite on some kernels.
- proot is slower than native execution, especially for apt and large builds.

## Executable files

Apps targeting SDK 29+ cannot `execve()` files in their data directory. Android still
allows `mmap(PROT_EXEC)`, which is what proot needs. The bundled executables are therefore
named `lib*.so` and extracted to `nativeLibraryDir`:

- `libproot.so`
- `libproot-loader.so`
- `libcloudflared.so`

The build enables `useLegacyPackaging` and `extractNativeLibs` so extraction happens at
install time.

## Ports

Android apps cannot bind ports below 1024. The defaults are:

| Service | Port |
| --- | --- |
| nginx / Caddy | 8080 |
| Node demo | 3000 |
| MariaDB | 3306 (loopback) |
| PostgreSQL | 5432 (loopback) |
| SSH | 2222 |
| MCP server (loopback by default) | 8790 |

Use the tunnel or a reverse proxy for public HTTP/HTTPS.

## Background survival

Android aggressively reclaims background processes. AndroidVPS uses:

- a `START_STICKY` foreground service with a persistent notification and `onTaskRemoved`
  restoration;
- a partial wake lock;
- a low-latency Wi-Fi lock (Android 10+) while the server or tunnel is running;
- a `ConnectivityManager.NetworkCallback` that refreshes DNS and wakes the tunnel on
  network transitions;
- a `BootReceiver` for `BOOT_COMPLETED` and `MY_PACKAGE_REPLACED` when boot auto-start is
  enabled;
- a battery-optimisation exemption request.

The user must still disable vendor-specific battery savers (Xiaomi, Samsung, Oppo, Vivo)
for reliable operation.

## Phantom process killer

Android 12+ limits the number of child processes. When the limit is exceeded, processes
are killed with signal 9 and often leave no log. Raise the limit once from a computer:

```sh
adb shell device_config put activity_manager max_phantom_processes 2147483647
```

The Settings screen shows and copies this command.

## Storage

Everything lives in app-private storage by default. Uninstalling the app deletes Debian,
projects, and databases. Use the diagnostics export and a project backup before uninstalling.

Projects can optionally be created on shared storage at
`/storage/emulated/0/AndroidVPS/projects/`, which survives an uninstall and is reachable
from a file manager, ADB, or a Git client. Android 11+ requires **All files access** for
this; the project dialog links to the system page when it is missing. Because shared
storage has no symlink support, `node_modules`, `.venv`, and `venv` for shared Node and
Python projects live in app storage and are bind-mounted into the project while Debian
runs. The rest of the project stays visible on shared storage.

## Networking

- The server listens on all interfaces by default, so other devices on the LAN can reach
  `http://<phone-ip>:8080`.
- Databases bind to `127.0.0.1` on purpose.
- Cloudflare Tunnel is the supported way to expose a service to the internet.
- Some mobile networks use CGNAT; a tunnel avoids the problem entirely.

## Permissions used

| Permission | Why |
| --- | --- |
| `INTERNET` | Downloads, apt, tunnel |
| `ACCESS_NETWORK_STATE` | Network availability |
| `FOREGROUND_SERVICE` | Keep the server alive |
| `FOREGROUND_SERVICE_SPECIAL_USE` | Android 14+ foreground type |
| `POST_NOTIFICATIONS` | Persistent notification |
| `WAKE_LOCK` | Keep CPU/Wi-Fi awake |
| `CHANGE_WIFI_STATE` | Wi-Fi lock |
| `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` | Battery exemption prompt |
| `RECEIVE_BOOT_COMPLETED` | Restore desired server/tunnel state after reboot |
| `MANAGE_EXTERNAL_STORAGE` | Optional shared project folder (`AndroidVPS/projects`) |

Location, camera, contacts, and general storage permissions are not requested. All files
access is only used for the opt-in shared project folder; app-private storage stays the
default.

## Tested devices

- Lenovo TB320FC, Android 15, 12 GB RAM
- Xiaomi M2007J20CG (surya), Android 12, 8 GB RAM

Other arm64 devices should work, but vendor process killers vary.
