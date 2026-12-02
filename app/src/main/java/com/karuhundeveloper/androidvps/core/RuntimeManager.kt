package com.karuhundeveloper.androidvps.core

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

enum class RuntimeKind(val label: String, val key: String) {
    PHP("PHP", "php"),
    NODE("Node.js", "node"),
    GO("Go", "go"),
    PYTHON("Python", "python"),
    CADDY("Caddy", "caddy"),
    MARIADB("MariaDB", "mariadb"),
    POSTGRES("PostgreSQL", "postgres"),
    SSH("OpenSSH", "ssh"),
    SUPERVISOR("Supervisor", "supervisor"),
}

data class RuntimeUi(
    val id: String,
    val kind: RuntimeKind,
    val version: String,
    val label: String,
    val installed: Boolean,
    val isDefault: Boolean = false,
    val detail: String = "",
)

/**
 * Installs and removes language runtimes and daemons inside the Debian rootfs.
 * Downloads happen through the guest's curl/apt so the app needs no extra permissions.
 */
class RuntimeManager(
    private val ctx: Context,
    private val paths: Paths,
    private val proot: Proot,
    private val rootfs: Rootfs,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val prefs = ctx.getSharedPreferences("avps_runtimes", Context.MODE_PRIVATE)

    private val _runtimes = MutableStateFlow<List<RuntimeUi>>(emptyList())
    private val _busy = MutableStateFlow<String?>(null)
    private val _log = MutableStateFlow<List<String>>(emptyList())

    val state: StateFlow<List<RuntimeUi>> = _runtimes.asStateFlow()
    val busy: StateFlow<String?> = _busy.asStateFlow()
    val log: StateFlow<List<String>> = _log.asStateFlow()

    /** Called after a default version changes so running services can be restarted. */
    var onDefaultChanged: ((RuntimeKind) -> Unit)? = null

    /** Called after any successful install or removal so the service list can be rebuilt. */
    var onChanged: (() -> Unit)? = null

    init {
        refresh()
    }

    fun refresh() {
        _runtimes.value = detect()
        ensureDefaults()
    }

    fun catalog(): List<RuntimeUi> {
        val installed = _runtimes.value
        val result = installed.toMutableList()
        for (kind in RuntimeKind.entries) {
            for (version in available(kind)) {
                if (installed.none { it.kind == kind && it.version == version }) {
                    result += RuntimeUi(
                        id = idOf(kind, version),
                        kind = kind,
                        version = version,
                        label = labelOf(kind, version),
                        installed = false,
                        detail = "Not installed",
                    )
                }
            }
        }
        return result.sortedWith(compareBy({ it.kind.ordinal }, { it.version }))
    }

    fun availableVersions(kind: RuntimeKind): List<String> = available(kind)

    fun installed(kind: RuntimeKind): List<String> =
        _runtimes.value.filter { it.kind == kind }.map { it.version }

    fun isInstalled(kind: RuntimeKind): Boolean = _runtimes.value.any { it.kind == kind }

    fun defaultVersion(kind: RuntimeKind): String? = prefs.getString("default_${kind.key}", null)

    fun setDefault(kind: RuntimeKind, version: String) {
        prefs.edit().putString("default_${kind.key}", version).apply()
        refresh()
        if (kind == RuntimeKind.PHP || kind == RuntimeKind.NODE || kind == RuntimeKind.GO) {
            scope.launch {
                runAction(kind, "default", version)
                onDefaultChanged?.invoke(kind)
            }
        }
    }

    fun install(kind: RuntimeKind, version: String) {
        if (_busy.value != null || !rootfs.installed) return
        scope.launch {
            _busy.value = idOf(kind, version)
            _log.value = emptyList()
            append("Installing ${labelOf(kind, version)}…")
            val ok = runAction(kind, "install", version)
            if (ok) refresh()
            if (ok && (kind == RuntimeKind.PHP || kind == RuntimeKind.NODE || kind == RuntimeKind.GO)) {
                val detected = installed(kind).lastOrNull()
                if (defaultVersion(kind) == null && detected != null) {
                    prefs.edit().putString("default_${kind.key}", detected).apply()
                    runAction(kind, "default", detected)
                    onDefaultChanged?.invoke(kind)
                }
            }
            append(if (ok) "${labelOf(kind, version)} ready." else "Install failed. Check the log above.")
            if (ok) onChanged?.invoke()
            _busy.value = null
            refresh()
        }
    }

    fun uninstall(kind: RuntimeKind, version: String) {
        if (_busy.value != null || !rootfs.installed) return
        scope.launch {
            _busy.value = idOf(kind, version)
            _log.value = emptyList()
            append("Removing ${labelOf(kind, version)}…")
            val ok = runAction(kind, "uninstall", version)
            if (ok && defaultVersion(kind) == version) {
                prefs.edit().remove("default_${kind.key}").apply()
            }
            append(if (ok) "Removed." else "Remove failed.")
            if (ok) onChanged?.invoke()
            _busy.value = null
            refresh()
        }
    }

    fun phpSocket(version: String): String = "/run/php/php$version-fpm.sock"

    fun phpFpmBinary(version: String): String = "/usr/sbin/php-fpm$version"

    fun phpCli(version: String): String = "/usr/bin/php$version"

    fun nodeBin(version: String): String {
        val v = if (version.startsWith("v")) version else "v$version"
        return "/root/.nvm/versions/node/$v/bin/node"
    }

    fun nodeNpm(version: String): String {
        val v = if (version.startsWith("v")) version else "v$version"
        return "/root/.nvm/versions/node/$v/bin/npm"
    }

    fun goBin(version: String): String = "/root/.gvm/versions/go$version/bin/go"

    fun pythonBin(version: String): String {
        val base = File(paths.rootfs, "root/.local/share/uv/python")
        val dir = base.listFiles()?.firstOrNull { it.name.contains(version) }
        return if (dir != null) "/root/.local/share/uv/python/${dir.name}/bin/python3" else "/usr/bin/python3"
    }

    private fun runAction(kind: RuntimeKind, action: String, version: String): Boolean {
        if (!rootfs.installed) return false
        return try {
            ensureScript()
            val rc = proot.run(
                listOf("/bin/sh", "/mnt/shared/scripts/runtime.sh", kind.key, action, version),
            ) { line -> append(line) }
            rc == 0
        } catch (e: Exception) {
            append("!! ${e.message}")
            false
        }
    }

    private fun ensureScript() {
        val script = File(paths.scripts, "runtime.sh")
        ctx.assets.open("scripts/runtime.sh").use { input ->
            script.outputStream().use { input.copyTo(it) }
        }
        script.setExecutable(true)
    }

    private fun append(line: String) {
        val clean = line.trimEnd()
        if (clean.isEmpty()) return
        _log.update { (it + clean).takeLast(300) }
    }

    private fun ensureDefaults() {
        for (kind in listOf(RuntimeKind.PHP, RuntimeKind.NODE, RuntimeKind.GO)) {
            if (defaultVersion(kind) == null) {
                val versions = installed(kind)
                versions.maxOrNull()?.let { prefs.edit().putString("default_${kind.key}", it).apply() }
            }
        }
    }

    private fun detect(): List<RuntimeUi> {
        if (!rootfs.installed) return emptyList()
        val list = mutableListOf<RuntimeUi>()

        File(paths.rootfs, "etc/php").listFiles()
            ?.filter { it.isDirectory && File(it, "fpm/php-fpm.conf").exists() }
            ?.sortedBy { it.name }
            ?.forEach { dir ->
                list += RuntimeUi(
                    id = idOf(RuntimeKind.PHP, dir.name),
                    kind = RuntimeKind.PHP,
                    version = dir.name,
                    label = "PHP ${dir.name}",
                    installed = true,
                    isDefault = defaultVersion(RuntimeKind.PHP) == dir.name,
                    detail = "/usr/sbin/php-fpm${dir.name}",
                )
            }

        File(paths.rootfs, "root/.nvm/versions/node").listFiles()
            ?.map { it.name.removePrefix("v") }
            ?.sortedWith(compareBy { it.toDoubleOrNull() ?: 0.0 })
            ?.forEach { version ->
                list += RuntimeUi(
                    id = idOf(RuntimeKind.NODE, version),
                    kind = RuntimeKind.NODE,
                    version = version,
                    label = "Node $version",
                    installed = true,
                    isDefault = defaultVersion(RuntimeKind.NODE) == version,
                    detail = "/root/.nvm/versions/node/v$version/bin/node",
                )
            }

        File(paths.rootfs, "root/.gvm/versions").listFiles()
            ?.filter { it.name.startsWith("go") }
            ?.map { it.name.removePrefix("go") }
            ?.sortedWith(compareBy { it })
            ?.forEach { version ->
                list += RuntimeUi(
                    id = idOf(RuntimeKind.GO, version),
                    kind = RuntimeKind.GO,
                    version = version,
                    label = "Go $version",
                    installed = true,
                    isDefault = defaultVersion(RuntimeKind.GO) == version,
                    detail = "/root/.gvm/versions/go$version",
                )
            }

        File(paths.rootfs, "root/.local/share/uv/python").listFiles()
            ?.mapNotNull { dir ->
                Regex("(\\d+\\.\\d+\\.\\d+)").find(dir.name)?.value
            }
            ?.distinct()
            ?.sortedWith(compareBy { it })
            ?.forEach { version ->
                list += RuntimeUi(
                    id = idOf(RuntimeKind.PYTHON, version),
                    kind = RuntimeKind.PYTHON,
                    version = version,
                    label = "Python $version",
                    installed = true,
                    detail = "/root/.local/share/uv/python",
                )
            }

        if (File(paths.rootfs, "usr/local/bin/caddy").exists()) {
            list += RuntimeUi("caddy", RuntimeKind.CADDY, "2.10.0", "Caddy", true, detail = "/usr/local/bin/caddy")
        }
        if (File(paths.rootfs, "usr/sbin/mariadbd").exists() || File(paths.rootfs, "usr/sbin/mysqld").exists()) {
            list += RuntimeUi("mariadb", RuntimeKind.MARIADB, "system", "MariaDB", true, detail = "/usr/sbin/mariadbd")
        }
        File(paths.rootfs, "usr/lib/postgresql").listFiles()
            ?.filter { it.name.toIntOrNull() != null }
            ?.maxByOrNull { it.name.toInt() }
            ?.let { dir ->
                list += RuntimeUi(
                    "postgres", RuntimeKind.POSTGRES, dir.name, "PostgreSQL ${dir.name}", true,
                    detail = "/var/lib/postgresql/${dir.name}/main",
                )
            }
        if (File(paths.rootfs, "usr/sbin/sshd").exists()) {
            list += RuntimeUi("ssh", RuntimeKind.SSH, "system", "OpenSSH", true, detail = "/usr/sbin/sshd")
        }
        if (File(paths.rootfs, "usr/bin/supervisord").exists()) {
            list += RuntimeUi("supervisor", RuntimeKind.SUPERVISOR, "system", "Supervisor", true, detail = "/usr/bin/supervisord")
        }
        return list
    }

    private fun available(kind: RuntimeKind): List<String> = when (kind) {
        RuntimeKind.PHP -> listOf("8.1", "8.2", "8.3", "8.4", "8.5", "8.6")
        RuntimeKind.NODE -> listOf("18", "20", "22", "24")
        RuntimeKind.GO -> listOf("1.22.12", "1.23.6", "1.24.4")
        RuntimeKind.PYTHON -> listOf("3.10", "3.11", "3.12", "3.13")
        RuntimeKind.CADDY -> listOf("2.10.0")
        RuntimeKind.MARIADB, RuntimeKind.POSTGRES, RuntimeKind.SSH, RuntimeKind.SUPERVISOR -> listOf("")
    }

    private fun idOf(kind: RuntimeKind, version: String): String = "${kind.key}:$version"

    private fun labelOf(kind: RuntimeKind, version: String): String = when (kind) {
        RuntimeKind.PHP -> "PHP $version"
        RuntimeKind.NODE -> "Node $version"
        RuntimeKind.GO -> "Go $version"
        RuntimeKind.PYTHON -> "Python $version"
        RuntimeKind.CADDY -> "Caddy"
        RuntimeKind.MARIADB -> "MariaDB"
        RuntimeKind.POSTGRES -> "PostgreSQL"
        RuntimeKind.SSH -> "OpenSSH"
        RuntimeKind.SUPERVISOR -> "Supervisor"
    }
}
