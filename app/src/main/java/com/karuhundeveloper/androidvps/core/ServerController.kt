package com.karuhundeveloper.androidvps.core

import android.content.Context
import android.net.ConnectivityManager
import android.system.Os
import android.system.OsConstants
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.karuhundeveloper.androidvps.service.ServerService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.net.Inet4Address
import java.net.NetworkInterface
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class SvcStatus { STOPPED, STARTING, RUNNING, ERROR }

data class ServiceUi(
    val id: String,
    val label: String,
    val detail: String,
    val port: Int?,
    val status: SvcStatus = SvcStatus.STOPPED,
    val message: String? = null,
    val logs: List<String> = emptyList(),
)

data class ServerState(
    val phase: Rootfs.Phase = Rootfs.Phase.Absent,
    val stackInstalled: Boolean = false,
    val installing: Boolean = false,
    val stackInstalling: Boolean = false,
    val installLog: List<String> = emptyList(),
    val running: Boolean = false,
    val services: List<ServiceUi> = emptyList(),
    val activity: List<String> = emptyList(),
    val tokenSet: Boolean = false,
    val localIp: String? = null,
    val webServer: String = "nginx",
    val sshEnabled: Boolean = false,
    val sshPort: Int = 2222,
    val sshPasswordAuth: Boolean = false,
    val mcpEnabled: Boolean = false,
    val mcpPort: Int = 8790,
    val mcpAllowLan: Boolean = false,
    val mcpAllowShell: Boolean = false,
    val mcpRunning: Boolean = false,
    val mcpEndpoint: String? = null,
    val mcpError: String? = null,
    val tunnelProtocol: String = "auto",
    val tunnelAutoStart: Boolean = true,
    val autoStartOnBoot: Boolean = true,
    val tunnelRunning: Boolean = false,
    val tokenRevision: Long = 0L,
    val error: String? = null,
)

private enum class LaunchMode { PROOT_ROOTFS, DIRECT, PROOT_TUNNEL }

private data class ServiceDef(
    val id: String,
    val label: String,
    val detail: String,
    val port: Int?,
    val argv: List<String>,
    val env: Map<String, String> = emptyMap(),
    val mode: LaunchMode = LaunchMode.PROOT_ROOTFS,
    val workdir: String = "/root",
)

class ServerController(private val ctx: Context) {

    val paths = Paths(ctx).also { it.ensure() }
    val proot = Proot(ctx, paths)
    val rootfs = Rootfs(ctx, paths)
    val terminal = TerminalSession(proot, paths)
    val settings = Settings(ctx)

    private val secrets by lazy {
        val key = MasterKey.Builder(ctx)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        EncryptedSharedPreferences.create(
            ctx,
            "avps_secrets",
            key,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    }

    val runtimes = RuntimeManager(ctx, paths, proot, rootfs)
    val projects = ProjectManager(ctx, paths, proot, runtimes, rootfs)
    val schedules = ScheduleManager(paths, proot, rootfs)
    val databases = DatabaseManager(ctx, paths, proot)
    val backups = BackupManager(paths, proot, projects, rootfs)
    val tunnels = TunnelManager(ctx, paths, secrets)
    val health = HealthMonitor(projects)
    val metrics = MetricsSampler(paths) { serverRootPids() }
    val mcp = McpServer(this)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val runnersLock = Any()
    private val resolvConfLock = Any()
    private val runners = LinkedHashMap<String, Runner>()
    private val projectTerminals = mutableMapOf<String, TerminalSession>()
    private var stackJob: Job? = null
    private var rootfsJob: Job? = null

    private val _state = MutableStateFlow(
        ServerState(
            phase = if (rootfs.installed) Rootfs.Phase.Ready else Rootfs.Phase.Absent,
            stackInstalled = stackInstalled(),
            tokenSet = token().isNotBlank(),
            localIp = localIp(),
            webServer = settings.webServer,
            sshEnabled = settings.sshEnabled,
            sshPort = settings.sshPort,
            sshPasswordAuth = settings.sshPasswordAuth,
            mcpEnabled = settings.mcpEnabled,
            mcpPort = settings.mcpPort,
            mcpAllowLan = settings.mcpAllowLan,
            mcpAllowShell = settings.mcpAllowShell,
            tunnelProtocol = TunnelSupervisor.normalizeProtocol(settings.tunnelProtocol),
            tunnelAutoStart = settings.tunnelAutoStart,
            autoStartOnBoot = settings.autoStartOnBoot,
            activity = listOf("Ready. Install Debian to begin."),
        )
    )
    val state: StateFlow<ServerState> = _state.asStateFlow()

    init {
        runtimes.onDefaultChanged = { kind ->
            if (kind == RuntimeKind.PHP && _state.value.running) {
                prepareRuntime()
                getRunner("php")?.stop()
                startService("php")
            }
        }
        projects.onChanged = { change, id -> handleProjectChange(change, id) }
        projects.onStopService = { id -> stopService(id) }
        // Shared-storage projects keep node_modules/.venv on app storage; proot needs the
        // current bind list for every command, including terminals and one-off runs.
        proot.extraBinds = { projects.dependencyBinds() }
        schedules.onChanged = {
            reconcile()
            if (_state.value.running && schedules.jobs.value.any { it.enabled }) {
                startService("cron")
            }
        }
        runtimes.onChanged = {
            reconcile()
            scope.launch { databases.refresh() }
        }
        tunnels.onApplied = {
            if (_state.value.running || settings.tunnelDesiredRunning ||
                (settings.tunnelAutoStart && token().isNotBlank())
            ) {
                startTunnel()
            }
        }
        tunnels.onConnectorToken = { token -> setToken(token) }
        metrics.start(scope)
        health.start(scope) { _state.value.running }
        killOrphans()
        syncResolvConf()
        reconcile()
        if (settings.mcpEnabled) startMcp()
    }

    /** Returns the interactive shell for a project, creating it on first use. */
    fun projectTerminal(project: Project): TerminalSession = synchronized(projectTerminals) {
        projectTerminals.getOrPut(project.id) {
            TerminalSession(
                proot = proot,
                paths = paths,
                title = "Project terminal · ${project.name}",
                workdir = project.path,
                login = false,
                env = { projects.find(project.id)?.let { projects.processEnv(it) } ?: emptyMap() },
            )
        }
    }

    fun closeProjectTerminal(id: String) {
        synchronized(projectTerminals) { projectTerminals.remove(id)?.close() }
    }

    private fun closeProjectTerminals() {
        synchronized(projectTerminals) {
            projectTerminals.values.forEach { it.close() }
            projectTerminals.clear()
        }
    }

    /** Roots for the CPU sampler: the app process plus every supervised tree. */
    private fun serverRootPids(): List<Int> = buildList {
        add(android.os.Process.myPid())
        terminal.pid()?.let { add(it) }
        synchronized(projectTerminals) {
            projectTerminals.values.forEach { session -> session.pid()?.let { add(it) } }
        }
        val activeRunners = synchronized(runnersLock) { runners.values.toList() }
        for (runner in activeRunners) runner.pid()?.let { add(it) }
    }

    /**
     * proot's tracees can outlive a force-stopped app. At process start every other process
     * with our uid is a leftover from the previous run, so remove it before binding ports.
     */
    private fun killOrphans() {
        val myPid = android.os.Process.myPid()
        val myUid = android.os.Process.myUid()
        val keep = setOfNotNull(myPid, terminal.pid())
        var killed = 0
        File("/proc").listFiles()?.forEach { dir ->
            val pid = dir.name.toIntOrNull() ?: return@forEach
            if (pid in keep) return@forEach
            val uid = runCatching {
                File(dir, "status").useLines { lines ->
                    lines.firstOrNull { it.startsWith("Uid:") }
                        ?.trim()?.split(Regex("\\s+"))?.getOrNull(1)?.toInt()
                }
            }.getOrNull()
            // A tracee under proot can be ptraced in a way that hides its status from
            // another process. Fall back to the command line for known guest programs.
            if (uid != null && uid != myUid) return@forEach
            if (uid == null && !looksLikeGuestProcess(dir)) return@forEach
            if (runCatching { Os.kill(pid, OsConstants.SIGKILL) }.isSuccess) killed++
        }
        if (killed > 0) logActivity("Cleaned up $killed leftover processes")
    }

    private fun looksLikeGuestProcess(dir: File): Boolean {
        val comm = runCatching { File(dir, "comm").readText().trim() }.getOrDefault("")
        val cmd = runCatching {
            File(dir, "cmdline").readText().replace('\u0000', ' ')
        }.getOrDefault("")
        val haystack = "$comm $cmd".lowercase()
        return GUEST_MARKERS.any { haystack.contains(it) }
    }

    fun token(): String = runCatching { secrets.getString("cf_token", "").orEmpty() }.getOrDefault("")

    fun setToken(value: String) {
        val token = value.trim()
        runCatching { secrets.edit().putString("cf_token", token).apply() }
        _state.update {
            it.copy(
                tokenSet = token.isNotBlank(),
                tokenRevision = it.tokenRevision + 1L,
            )
        }
        if (token.isBlank()) {
            stopTunnel()
            reconcile()
        } else {
            getRunner("tunnel")?.stop()
            reconcile()
            if (_state.value.running || settings.tunnelDesiredRunning || settings.tunnelAutoStart) {
                startTunnel()
            }
        }
    }

    fun setTunnelProtocol(value: String) {
        val normalized = TunnelSupervisor.normalizeProtocol(value)
        if (normalized == settings.tunnelProtocol && normalized == _state.value.tunnelProtocol) return
        settings.tunnelProtocol = normalized
        _state.update { it.copy(tunnelProtocol = normalized) }
        val wasActive = _state.value.tunnelRunning || getRunner("tunnel")?.isActive() == true
        if (wasActive) {
            getRunner("tunnel")?.stop()
        }
        reconcile()
        if (wasActive || (_state.value.running && settings.tunnelDesiredRunning)) {
            startTunnel()
        }
        logActivity("Tunnel protocol set to $normalized")
    }

    fun setTunnelAutoStart(enabled: Boolean) {
        settings.tunnelAutoStart = enabled
        _state.update { it.copy(tunnelAutoStart = enabled) }
        logActivity(if (enabled) "Tunnel auto-start enabled" else "Tunnel auto-start disabled")
    }

    fun setAutoStartOnBoot(enabled: Boolean) {
        settings.autoStartOnBoot = enabled
        _state.update { it.copy(autoStartOnBoot = enabled) }
        logActivity(if (enabled) "Boot auto-start enabled" else "Boot auto-start disabled")
    }

    fun syncResolvConf() {
        val dns = runCatching {
            val cm = ctx.getSystemService(ConnectivityManager::class.java)
            val link = cm?.activeNetwork?.let { cm.getLinkProperties(it) }
            link?.dnsServers.orEmpty().mapNotNull { it.hostAddress }
        }.getOrDefault(emptyList())
        val content = TunnelSupervisor.formatResolvConf(dns)
        synchronized(resolvConfLock) {
            val target = paths.resolvConf
            val tmp = File(paths.files, "resolv.conf.tmp")
            runCatching {
                tmp.writeText(content)
                if (!tmp.renameTo(target)) {
                    target.writeText(content)
                    tmp.delete()
                }
            }
        }
    }

    fun setWebServer(value: String) {
        if (value == settings.webServer) return
        settings.webServer = value
        _state.update { it.copy(webServer = value) }
        prepareRuntime()
        getRunner(if (value == "caddy") "nginx" else "caddy")?.stop()
        reconcile()
        if (_state.value.running) startService(value)
        logActivity("Web server set to $value")
    }

    fun setSshEnabled(enabled: Boolean) {
        settings.sshEnabled = enabled
        _state.update { it.copy(sshEnabled = enabled) }
        reconcile()
        if (!enabled) {
            getRunner("ssh")?.stop()
        } else if (_state.value.running) {
            startService("ssh")
        }
        logActivity(if (enabled) "SSH enabled" else "SSH disabled")
    }

    fun setSshPasswordAuth(enabled: Boolean) {
        settings.sshPasswordAuth = enabled
        _state.update { it.copy(sshPasswordAuth = enabled) }
        reconcile()
        if (settings.sshEnabled && _state.value.running) {
            getRunner("ssh")?.stop()
            startService("ssh")
        }
    }

    fun setSshPort(port: Int) {
        val safe = port.coerceIn(1024, 65535)
        settings.sshPort = safe
        _state.update { it.copy(sshPort = safe) }
        reconcile()
        if (settings.sshEnabled && _state.value.running) {
            getRunner("ssh")?.stop()
            startService("ssh")
        }
    }

    fun mcpToken(): String {
        val existing = runCatching { secrets.getString("mcp_token", "").orEmpty() }.getOrDefault("")
        if (existing.isNotBlank()) return existing
        return regenerateMcpToken()
    }

    fun regenerateMcpToken(): String {
        val random = ByteArray(32)
        java.security.SecureRandom().nextBytes(random)
        val token = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(random)
        runCatching { secrets.edit().putString("mcp_token", token).apply() }
        return token
    }

    fun setMcpEnabled(enabled: Boolean) {
        settings.mcpEnabled = enabled
        _state.update { it.copy(mcpEnabled = enabled) }
        if (enabled) {
            startMcp()
            logActivity("MCP server enabled")
        } else {
            stopMcp()
            logActivity("MCP server disabled")
        }
    }

    fun setMcpPort(port: Int) {
        val safe = port.coerceIn(1024, 65535)
        if (safe == settings.mcpPort) return
        settings.mcpPort = safe
        _state.update { it.copy(mcpPort = safe) }
        if (settings.mcpEnabled) startMcp()
    }

    fun setMcpAllowLan(enabled: Boolean) {
        if (enabled == settings.mcpAllowLan) return
        settings.mcpAllowLan = enabled
        _state.update { it.copy(mcpAllowLan = enabled) }
        if (settings.mcpEnabled) startMcp()
        logActivity(if (enabled) "MCP server opened to the LAN" else "MCP server is loopback-only")
    }

    fun setMcpAllowShell(enabled: Boolean) {
        settings.mcpAllowShell = enabled
        _state.update { it.copy(mcpAllowShell = enabled) }
        logActivity(if (enabled) "MCP shell tool enabled" else "MCP shell tool disabled")
    }

    private fun startMcp() {
        val error = mcp.start(settings.mcpPort, settings.mcpAllowLan)
        _state.update {
            it.copy(
                mcpRunning = mcp.running.value,
                mcpEndpoint = mcp.endpoint.value,
                mcpError = error,
            )
        }
    }

    private fun stopMcp() {
        mcp.stop()
        _state.update { it.copy(mcpRunning = false, mcpEndpoint = null, mcpError = null) }
    }

    fun installRootfs() {
        if (rootfsJob?.isActive == true || _state.value.installing) return
        rootfsJob = scope.launch {
            _state.update { it.copy(installing = true, error = null) }
            logActivity("Installing Debian…")
            try {
                rootfs.install { phase -> _state.update { it.copy(phase = phase) } }
                _state.update {
                    it.copy(
                        phase = Rootfs.Phase.Ready,
                        installing = false,
                        stackInstalled = stackInstalled(),
                    )
                }
                _state.update { it.copy(activity = emptyList()) }
                logActivity("Debian installed")
                runtimes.refresh()
                projects.ensureConfigs()
                reconcile()
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        installing = false,
                        phase = Rootfs.Phase.Failed(e.message ?: "Install failed"),
                        error = e.message,
                    )
                }
                logActivity("Install failed: ${e.message}")
            }
        }
    }

    fun installStack(withMariaDb: Boolean) {
        if (stackJob?.isActive == true || !rootfs.installed) return
        stackJob = scope.launch {
            _state.update { it.copy(stackInstalling = true, installLog = emptyList(), error = null) }
            logActivity("Installing stack…")
            try {
                val script = File(paths.scripts, "install-stack.sh")
                ctx.assets.open("scripts/install-stack.sh").use { input ->
                    script.outputStream().use { input.copyTo(it) }
                }
                script.setExecutable(true)
                val rc = proot.run(
                    listOf("/bin/sh", "/mnt/shared/scripts/install-stack.sh"),
                    mapOf("AVPS_MARIADB" to if (withMariaDb) "1" else "0"),
                ) { line -> appendInstall(line) }
                flushInstall()
                if (rc == 0) {
                    File(paths.rootfs, "root/.avps-stack").writeText("1\n")
                    prepareRuntime()
                    appendInstall("Stack ready.")
                    _state.update { it.copy(stackInstalling = false, stackInstalled = true) }
                    logActivity("Stack installed")
                    runtimes.refresh()
                    projects.ensureConfigs()
                    reconcile()
                } else {
                    appendInstall("Installer exited with code $rc")
                    _state.update { it.copy(stackInstalling = false) }
                    logActivity("Stack install failed ($rc)")
                }
            } catch (e: Exception) {
                flushInstall()
                appendInstall("Installer failed: ${e.message}")
                _state.update { it.copy(stackInstalling = false) }
                logActivity("Stack install failed: ${e.message}")
            }
        }
    }

    fun startAll() {
        if (!rootfs.installed) return
        settings.serverDesiredRunning = true
        if (token().isNotBlank() && settings.tunnelAutoStart) {
            settings.tunnelDesiredRunning = true
        }
        rootfs.refresh()
        syncResolvConf()
        prepareRuntime()
        Logs.rotateAll(File(paths.rootfs, "var/log/nginx"))
        schedules.writeCronFiles()
        projects.ensureConfigs()
        reconcile()
        _state.update { it.copy(running = true, localIp = localIp(), error = null) }
        ServerService.start(ctx, ServerService.ACTION_START)
        for (def in buildDefs()) {
            if (def.id == "tunnel" && !settings.tunnelAutoStart && !settings.tunnelDesiredRunning) {
                continue
            }
            runner(def).start()
        }
        logActivity("Server started")
    }

    fun stopAll() {
        settings.serverDesiredRunning = false
        settings.tunnelDesiredRunning = false
        val snapshot = synchronized(runnersLock) { runners.values.toList() }
        for (runner in snapshot) runner.stop()
        health.clear()
        _state.update { it.copy(running = false, tunnelRunning = false) }
        ServerService.stop(ctx)
        logActivity("Server stopped")
    }

    fun startTunnel() {
        if (token().isBlank()) {
            logActivity("Cannot start tunnel: no connector token saved")
            _state.update { it.copy(error = "No connector token saved") }
            return
        }
        if (!File(paths.exe("cloudflared")).exists()) {
            logActivity("Cannot start tunnel: cloudflared binary missing")
            _state.update { it.copy(error = "cloudflared binary missing") }
            return
        }
        syncResolvConf()
        settings.tunnelDesiredRunning = true
        reconcile()
        val def = buildDefs().firstOrNull { it.id == "tunnel" } ?: return
        ServerService.start(ctx, ServerService.ACTION_START)
        _state.update { it.copy(tunnelRunning = true, error = null) }
        val tunnelRunner = runner(def)
        if (tunnelRunner.isActive()) {
            tunnelRunner.wake()
        } else {
            tunnelRunner.start()
            logActivity("Cloudflare Tunnel started")
        }
    }

    fun stopTunnel() {
        settings.tunnelDesiredRunning = false
        getRunner("tunnel")?.stop()
        _state.update { it.copy(tunnelRunning = false) }
        if (!_state.value.running) {
            ServerService.stop(ctx)
        }
        logActivity("Cloudflare Tunnel stopped")
    }

    fun restoreIfDesired() {
        if (settings.serverDesiredRunning && rootfs.installed && !_state.value.running) {
            startAll()
        } else if (
            token().isNotBlank() &&
            (settings.tunnelDesiredRunning || settings.tunnelAutoStart) &&
            !_state.value.tunnelRunning &&
            getRunner("tunnel")?.isActive() != true
        ) {
            startTunnel()
        }
    }

    fun shouldKeepAlive(): Boolean =
        _state.value.running || settings.serverDesiredRunning || settings.tunnelDesiredRunning

    fun onNetworkAvailable() {
        syncResolvConf()
        rootfs.refresh()
        _state.update { it.copy(localIp = localIp()) }
        getRunner("tunnel")?.wake()
    }

    fun startService(id: String) {
        if (id == "tunnel") {
            startTunnel()
            return
        }
        if (!_state.value.running) {
            startAll()
            return
        }
        val def = buildDefs().firstOrNull { it.id == id } ?: return
        runner(def).start()
    }

    fun stopService(id: String) {
        if (id == "tunnel") {
            stopTunnel()
            return
        }
        getRunner(id)?.stop()
    }

    fun reset() {
        stopAll()
        closeProjectTerminals()
        projects.clear()
        synchronized(runnersLock) { runners.clear() }
        val job = scope.launch {
            _state.update { it.copy(installing = true, phase = Rootfs.Phase.Absent) }
            runCatching {
                ProcessBuilder("/system/bin/rm", "-rf", "--", paths.rootfs.path).start().waitFor()
            }
            runCatching { File(paths.tmp, "debian-arm64.tar.xz").delete() }
            _state.update { current ->
                ServerState(
                    phase = Rootfs.Phase.Absent,
                    tokenSet = token().isNotBlank(),
                    localIp = localIp(),
                    tunnelProtocol = current.tunnelProtocol,
                    tunnelAutoStart = current.tunnelAutoStart,
                    autoStartOnBoot = current.autoStartOnBoot,
                    tunnelRunning = false,
                    tokenRevision = current.tokenRevision,
                    activity = listOf("Root filesystem removed."),
                )
            }
        }
        rootfsJob = job
    }

    fun exportLogs(): String = buildString {
        appendLine("AndroidVPS diagnostics")
        appendLine("phase=${_state.value.phase}")
        appendLine("stack=${_state.value.stackInstalled} running=${_state.value.running}")
        appendLine("ip=${_state.value.localIp}")
        appendLine()
        appendLine("== activity ==")
        _state.value.activity.forEach(::appendLine)
        appendLine()
        appendLine("== install ==")
        _state.value.installLog.forEach(::appendLine)
        appendLine()
        appendLine("== projects ==")
        for (project in projects.state.value) {
            appendLine(
                "${project.name} runtime=${project.runtime.key} version=${project.version} " +
                    "mode=${project.mode.key} port=${project.port} enabled=${project.enabled} path=${project.path}",
            )
        }
        appendLine()
        appendLine("== project operations ==")
        projects.log.value.forEach(::appendLine)
        appendLine()
        appendLine("== scheduled jobs ==")
        appendLine("cron=${schedules.cronInstalled} jobs=${schedules.jobs.value.size}")
        schedules.jobs.value.forEach {
            appendLine("${it.name} schedule=${it.schedule} enabled=${it.enabled} wd=${it.workdir} cmd=${it.command}")
        }
        appendLine()
        val pgVersion = File(paths.rootfs, "usr/lib/postgresql").list()
            ?.filter { it.toIntOrNull() != null }?.maxByOrNull { it.toInt() }
        appendLine("== databases ==")
        appendLine(
            "mariadb=${File(paths.rootfs, "usr/sbin/mariadbd").exists()} " +
                "postgres=${pgVersion != null && File(paths.rootfs, "var/lib/postgresql/$pgVersion/main/PG_VERSION").exists()} " +
                "pg_version=${pgVersion ?: "none"}",
        )
        appendLine()
        appendLine("== tunnel routes ==")
        val tunnelState = tunnels.state.value
        appendLine(
            "api=${tunnelState.apiTokenSet} account=${tunnelState.accountName} " +
                "tunnel=${tunnelState.tunnelName} routes=${tunnelState.routes.size}",
        )
        tunnelState.log.forEach(::appendLine)
        for (service in _state.value.services) {
            appendLine()
            appendLine("== ${service.id} ==")
            service.logs.forEach(::appendLine)
        }
    }

    fun reconcile() {
        val defs = buildDefs()
        val existing = _state.value.services.associateBy { it.id }
        val list = defs.map { def ->
            existing[def.id]?.copy(label = def.label, detail = def.detail, port = def.port)
                ?: ServiceUi(def.id, def.label, def.detail, def.port)
        }
        _state.update { it.copy(services = list) }
        val stale = synchronized(runnersLock) {
            runners.entries.filter { (id, _) -> defs.none { it.id == id } }.map { it.key to it.value }
        }
        for ((id, runner) in stale) {
            runner.stop()
            synchronized(runnersLock) {
                if (runners[id] === runner) runners.remove(id)
            }
        }
    }

    private fun handleProjectChange(change: ProjectChange, projectId: String?) {
        reconcile()
        when (change) {
            ProjectChange.REMOVED -> projectId?.let { closeProjectTerminal(it) }
            // An import replaces every definition, so old project shells are stale.
            ProjectChange.REFRESHED -> closeProjectTerminals()
            else -> Unit
        }
        if ((change == ProjectChange.CREATED || change == ProjectChange.STARTED) &&
            !_state.value.running && projects.state.value.any { it.enabled }
        ) {
            startAll()
        }
        if (_state.value.running) {
            val target = projectId?.let { projects.find(it) }
            when {
                // A manifest import replaces every definition and stops running processes
                // first, so bring the enabled ones back with their new config.
                change == ProjectChange.REFRESHED ->
                    projects.state.value
                        .filter { it.enabled && it.hasProcess }
                        .forEach { startService(it.serviceId) }
                // A worker's command lives in its launcher script, which supervisor does
                // not watch. Restart the program so the new command takes effect.
                target != null && target.isWorker && target.enabled &&
                    (change == ProjectChange.UPDATED || change == ProjectChange.RESTARTED) ->
                    restartWorker(target)
                change == ProjectChange.RESTARTED && target != null -> {
                    stopService(target.serviceId)
                    if (target.enabled && target.hasProcess) startService(target.serviceId)
                }
                target != null && target.enabled && target.hasProcess ->
                    startService(target.serviceId)
                change == ProjectChange.STARTED || change == ProjectChange.CREATED ->
                    projects.state.value
                        .filter { it.enabled && it.hasProcess }
                        .forEach { startService(it.serviceId) }
            }
            if (projects.state.value.any { it.enabled && it.isWorker }) {
                startService("supervisord")
            }
            reloadWebServer()
            reloadSupervisor()
        }
    }

    /** Restarts one supervisor program so it rereads its launcher script. */
    private fun restartWorker(project: Project) {
        if (getRunner("supervisord")?.pid() == null) return
        scope.launch {
            delay(600)
            proot.run(listOf("/usr/bin/supervisorctl", "restart", "avps-${project.slug}")) { line ->
                if (line.isNotBlank()) logActivity("supervisor: ${line.take(140)}")
            }
        }
    }

    private var reloadJob: Job? = null

    /** Ask the active web server to reread its vhost directory. */
    private fun reloadWebServer() {
        if (!_state.value.running) return
        reloadJob?.cancel()
        reloadJob = scope.launch {
            if (settings.webServer == "caddy") {
                if (getRunner("caddy")?.pid() == null) return@launch
                proot.run(
                    listOf("/usr/local/bin/caddy", "reload", "--config", "/etc/caddy/Caddyfile", "--adapter", "caddyfile"),
                ) { line -> if (line.isNotBlank()) logActivity("caddy: ${line.take(140)}") }
            } else {
                if (getRunner("nginx")?.pid() == null) return@launch
                var failed: String? = null
                val test = proot.run(listOf("/usr/sbin/nginx", "-t")) { line ->
                    if (line.contains("emerg") || line.contains("error")) failed = line
                }
                if (test == 0) {
                    proot.run(listOf("/usr/sbin/nginx", "-s", "reload")) { line ->
                        if (line.isNotBlank()) logActivity("nginx: ${line.take(140)}")
                    }
                } else {
                    logActivity("nginx config test failed: ${failed ?: "exit $test"}")
                }
            }
        }
    }

    /** supervisord only rereads program blocks when told to. */
    private fun reloadSupervisor() {
        if (getRunner("supervisord")?.pid() == null) return
        scope.launch {
            // Give a just-started supervisord a moment to create its control socket.
            delay(1_500)
            proot.run(listOf("/usr/bin/supervisorctl", "update")) { line ->
                if (line.isNotBlank()) logActivity("supervisor: ${line.take(140)}")
            }
        }
    }

    private fun stackInstalled(): Boolean = File(paths.rootfs, "root/.avps-stack").exists()

    private fun prepareRuntime() {
        for (dir in listOf(
            "run/php", "run/mysqld", "run/postgresql", "run/sshd", "var/log/nginx",
            "var/log/postgresql", "var/www/html",
            "var/lib/mysql", "root/app", "etc/nginx/conf.d", "etc/caddy/conf.d",
            "root/.avps/workers", "root/.avps/logs", "root/.avps/logs/jobs", "root/.avps/jobs",
            "etc/supervisor/conf.d", "etc/cron.d",
        )) {
            File(paths.rootfs, dir).mkdirs()
        }
        syncPhpSocket()
        ensureCaddyImport()
    }

    private fun ensureCaddyImport() {
        val caddyfile = File(paths.rootfs, "etc/caddy/Caddyfile")
        if (!caddyfile.exists()) return
        val text = caddyfile.readText()
        if (!text.contains("import /etc/caddy/conf.d/*.caddy")) {
            caddyfile.appendText("\nimport /etc/caddy/conf.d/*.caddy\n")
        }
    }

    /**
     * nginx points at /run/php/php-fpm.sock. PHP-FPM pools listen on versioned sockets,
     * so keep the stable name linked to whichever PHP version is currently the default.
     */
    private fun syncPhpSocket() {
        val version = runtimes.defaultVersion(RuntimeKind.PHP) ?: return
        val link = File(paths.rootfs, "run/php/php-fpm.sock")
        runCatching {
            link.delete()
            Os.symlink("/run/php/php$version-fpm.sock", link.path)
        }
    }

    private fun buildDefs(): List<ServiceDef> {
        val defs = mutableListOf<ServiceDef>()
        if (rootfs.installed) {
            val caddyInstalled = File(paths.rootfs, "usr/local/bin/caddy").exists()
            if (settings.webServer == "caddy" && caddyInstalled) {
                defs += ServiceDef(
                    "caddy", "Caddy", "Web server · port 8080", 8080,
                    listOf("/usr/local/bin/caddy", "run", "--config", "/etc/caddy/Caddyfile", "--adapter", "caddyfile"),
                )
            } else if (File(paths.rootfs, "usr/sbin/nginx").exists()) {
                defs += ServiceDef("nginx", "nginx", "Web server · port 8080", 8080, listOf("/usr/sbin/nginx", "-g", "daemon off;"))
            }
            val phpVersion = runtimes.defaultVersion(RuntimeKind.PHP)
            val phpBin = phpVersion
                ?.takeIf { File(paths.rootfs, "usr/sbin/php-fpm$it").exists() }
                ?.let { "/usr/sbin/php-fpm$it" }
                ?: phpFpm()
            phpBin?.let { bin ->
                val ver = phpVersion ?: "default"
                // proot fakes uid 0; PHP-FPM only agrees to run as root with -R.
                defs += ServiceDef(
                    "php", "PHP-FPM", "FastCGI · /run/php/php$ver-fpm.sock", null,
                    listOf(bin, "-F", "-R"),
                )
            }
            if (File(paths.rootfs, "root/app/server.js").exists()) {
                val node = when {
                    File(paths.rootfs, "usr/local/bin/node").exists() -> "/usr/local/bin/node"
                    else -> "/usr/bin/node"
                }
                defs += ServiceDef("node", "Node.js", "Demo app · port 3000", 3000, listOf(node, "/root/app/server.js"))
            }
            val projectList = projects.state.value
            for (project in projectList.filter { it.enabled && it.hasProcess }) {
                defs += ServiceDef(
                    id = project.serviceId,
                    label = project.name,
                    detail = "${project.runtime.label} · port ${project.port}",
                    port = project.port,
                    argv = projects.processArgv(project),
                    env = projects.processEnv(project),
                    workdir = project.path,
                )
            }
            if (projectList.any { it.enabled && it.isWorker } && File(paths.rootfs, "usr/bin/supervisord").exists()) {
                val workers = projectList.count { it.enabled && it.isWorker }
                defs += ServiceDef(
                    "supervisord", "Supervisor", "Workers · $workers running", null,
                    listOf("/usr/bin/supervisord", "-n", "-c", "/etc/supervisor/supervisord.conf"),
                )
            }
            if (File(paths.rootfs, "usr/sbin/mariadbd").exists()) {
                defs += ServiceDef(
                    "mariadb", "MariaDB", "SQL · port 3306", 3306,
                    listOf(
                        "/usr/sbin/mariadbd",
                        "--user=root",
                        "--datadir=/var/lib/mysql",
                        "--socket=/run/mysqld/mysqld.sock",
                        "--port=3306",
                        "--bind-address=127.0.0.1",
                        "--innodb-use-native-aio=0",
                    ),
                )
            }
            val pgVersion = File(paths.rootfs, "usr/lib/postgresql")
                .list()?.filter { it.toIntOrNull() != null }
                ?.sortedBy { it.toInt() }
                ?.lastOrNull()
            if (pgVersion != null &&
                File(paths.rootfs, "var/lib/postgresql/$pgVersion/main/PG_VERSION").exists()
            ) {
                // proot reports uid 0, and PostgreSQL refuses to run as root. setpriv drops to
                // the postgres user; proot's --sysvipc extension supplies the shared memory and
                // semaphores PostgreSQL expects on Android.
                defs += ServiceDef(
                    "postgres", "PostgreSQL", "SQL · port 5432", 5432,
                    listOf(
                        "/usr/bin/setpriv",
                        "--reuid=postgres", "--regid=postgres", "--init-groups",
                        "/usr/lib/postgresql/$pgVersion/bin/postgres",
                        "-D", "/var/lib/postgresql/$pgVersion/main",
                    ),
                    workdir = "/var/lib/postgresql",
                )
            }
            if (schedules.cronInstalled) {
                val active = schedules.jobs.value.count { it.enabled }
                if (active > 0) {
                    defs += ServiceDef(
                        "cron", "Cron", "Scheduled jobs · $active active", null,
                        listOf("/usr/sbin/cron", "-f"),
                    )
                }
            }
            if (settings.sshEnabled && File(paths.rootfs, "usr/sbin/sshd").exists()) {
                defs += ServiceDef(
                    "ssh", "OpenSSH", "Remote shell · port ${settings.sshPort}", settings.sshPort,
                    listOf(
                        "/usr/sbin/sshd", "-D", "-p", settings.sshPort.toString(),
                        "-o", "UsePAM=no",
                        "-o", "PermitRootLogin=yes",
                        // proot reports uid 0 but files keep the Android app uid, so sshd's
                        // ownership check rejects a valid authorized_keys. Keys are still
                        // protected by the app sandbox and the .ssh permissions.
                        "-o", "StrictModes=no",
                        "-o", "PasswordAuthentication=${if (settings.sshPasswordAuth) "yes" else "no"}",
                    ),
                )
            }
        }
        if (token().isNotBlank() && File(paths.exe("cloudflared")).exists()) {
            val proto = TunnelSupervisor.normalizeProtocol(settings.tunnelProtocol)
            defs += ServiceDef(
                id = "tunnel",
                label = "Cloudflare Tunnel",
                detail = if (proto == "auto") "Connector · token" else "Connector · $proto",
                port = null,
                argv = TunnelSupervisor.buildCloudflaredArgs(
                    exe = paths.exe("cloudflared"),
                    protocol = proto,
                ),
                mode = LaunchMode.PROOT_TUNNEL,
            )
        }
        return defs
    }

    private fun phpFpm(): String? {
        val sbin = File(paths.rootfs, "usr/sbin")
        val name = sbin.list()?.firstOrNull { it.startsWith("php-fpm") } ?: return null
        return "/usr/sbin/$name"
    }

    private fun getRunner(id: String): Runner? = synchronized(runnersLock) { runners[id] }

    private fun runner(def: ServiceDef): Runner = synchronized(runnersLock) {
        runners[def.id]?.let { it.def = def; return it }
        return Runner(def).also { runners[def.id] = it }
    }

    private fun localIp(): String? = runCatching {
        NetworkInterface.getNetworkInterfaces().toList()
            .flatMap { it.inetAddresses.toList() }
            .filterIsInstance<Inet4Address>()
            .firstOrNull { !it.isLoopbackAddress && it.isSiteLocalAddress }
            ?.hostAddress
    }.getOrNull()

    private fun logActivity(message: String) {
        val time = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
        _state.update { it.copy(activity = (it.activity + "$time  $message").takeLast(200)) }
    }

    private val installBuffer = ArrayList<String>()
    private var lastInstallPublish = 0L

    private fun appendInstall(line: String) {
        synchronized(installBuffer) {
            installBuffer += line
            val now = System.currentTimeMillis()
            if (now - lastInstallPublish < 200) return
            lastInstallPublish = now
            val chunk = installBuffer.toList()
            installBuffer.clear()
            _state.update { it.copy(installLog = (it.installLog + chunk).takeLast(600)) }
        }
    }

    private fun flushInstall() {
        synchronized(installBuffer) {
            if (installBuffer.isEmpty()) return
            val chunk = installBuffer.toList()
            installBuffer.clear()
            _state.update { it.copy(installLog = (it.installLog + chunk).takeLast(600)) }
        }
    }

    private class RunHandle(
        val id: Int,
        @Volatile var cancelled: Boolean = false,
        @Volatile var process: Process? = null,
        @Volatile var backoffSignal: CompletableDeferred<Unit>? = null,
        @Volatile var job: Job? = null,
    )

    private inner class Runner(var def: ServiceDef) {
        private val runnerLock = Any()
        @Volatile private var activeRun: RunHandle? = null
        private var runId = 0
        private val logsLock = Any()
        private val logs = ArrayDeque<String>()

        fun isActive(): Boolean = synchronized(runnerLock) {
            activeRun?.let { !it.cancelled && it.job?.isActive == true } == true
        }

        fun wake() {
            val signal = synchronized(runnerLock) {
                activeRun?.takeIf { !it.cancelled }?.backoffSignal
            }
            signal?.complete(Unit)
        }

        fun start() {
            val isTunnel = def.id == "tunnel"
            val run: RunHandle
            val job: Job
            synchronized(runnerLock) {
                val current = activeRun
                if (current != null && !current.cancelled && current.job?.isActive == true) {
                    return
                }
                val next = RunHandle(++runId)
                activeRun = next
                if (isTunnel) {
                    _state.update { it.copy(tunnelRunning = true) }
                }
                run = next
                job = scope.launch(start = CoroutineStart.LAZY) {
                    val retryPolicy = if (isTunnel) TunnelRetryPolicy() else null
                    var backoff = 1000L
                    var failures = 0
                    var haltedWithFatalAuth: String? = null
                    try {
                        while (isCurrent(run) && isActive) {
                            setFor(run, SvcStatus.STARTING, "starting")
                            val startedAt = System.currentTimeMillis()
                            var fatalAuthReason: String? = null
                            try {
                                val p = when (def.mode) {
                                    LaunchMode.PROOT_TUNNEL -> {
                                        val currentToken = token()
                                        if (currentToken.isBlank()) {
                                            fatalAuthReason = "No connector token saved"
                                            throw IllegalStateException(fatalAuthReason)
                                        }
                                        syncResolvConf()
                                        proot.startTunnel(
                                            def.argv,
                                            paths.resolvConf,
                                            def.env + mapOf("TUNNEL_TOKEN" to currentToken),
                                        )
                                    }
                                    LaunchMode.DIRECT ->
                                        ProcessBuilder(def.argv).redirectErrorStream(true).start()
                                    LaunchMode.PROOT_ROOTFS ->
                                        proot.start(def.argv, def.env, def.workdir)
                                }
                                val attached = synchronized(runnerLock) {
                                    if (isCurrent(run)) {
                                        run.process = p
                                        true
                                    } else {
                                        false
                                    }
                                }
                                if (!attached) {
                                    Proc.killTree(p)
                                    break
                                }
                                if (!isTunnel) {
                                    failures = 0
                                    backoff = 1000L
                                }
                                setFor(run, SvcStatus.RUNNING, null)
                                p.inputStream.bufferedReader().useLines { lines ->
                                    for (line in lines) {
                                        if (!isCurrent(run)) break
                                        appendFor(run, line)
                                        if (isTunnel) {
                                            when (val event = TunnelSupervisor.classifyLogLine(line)) {
                                                is TunnelLogEvent.Connected -> {
                                                    if (!isCurrent(run)) break
                                                    retryPolicy?.onRunningStable()
                                                    setFor(run, SvcStatus.RUNNING, event.message)
                                                }
                                                is TunnelLogEvent.AuthError -> {
                                                    if (!isCurrent(run)) break
                                                    fatalAuthReason = event.message
                                                    setFor(run, SvcStatus.ERROR, event.message)
                                                }
                                                is TunnelLogEvent.TransientError -> {
                                                    if (!isCurrent(run)) break
                                                    setFor(run, SvcStatus.ERROR, event.message)
                                                }
                                                null -> Unit
                                            }
                                        }
                                    }
                                }
                                val code = p.waitFor()
                                synchronized(runnerLock) {
                                    if (run.process === p) run.process = null
                                }
                                if (!isCurrent(run)) break
                                val ranForMs = System.currentTimeMillis() - startedAt
                                if (isTunnel && retryPolicy != null) {
                                    val decision = retryPolicy.nextDecision(ranForMs, fatalAuthReason)
                                    if (!decision.shouldRetry) {
                                        haltedWithFatalAuth = decision.fatalReason ?: "Invalid connector token"
                                        settings.tunnelDesiredRunning = false
                                        setFor(run, SvcStatus.ERROR, haltedWithFatalAuth)
                                        appendFor(run, "Tunnel halted: $haltedWithFatalAuth")
                                        logActivity("${def.label} halted: $haltedWithFatalAuth")
                                        break
                                    }
                                    setFor(run, SvcStatus.ERROR, "reconnecting in ${decision.delayMs / 1000}s (exit $code)")
                                    logActivity("${def.label} exited ($code), retrying in ${decision.delayMs / 1000}s")
                                    val signal = CompletableDeferred<Unit>()
                                    val armed = synchronized(runnerLock) {
                                        if (isCurrent(run)) {
                                            run.backoffSignal = signal
                                            true
                                        } else {
                                            false
                                        }
                                    }
                                    if (!armed) break
                                    withTimeoutOrNull(decision.delayMs) { signal.await() }
                                    synchronized(runnerLock) {
                                        if (run.backoffSignal === signal) run.backoffSignal = null
                                    }
                                } else {
                                    if (ranForMs > 15_000L) {
                                        failures = 0
                                        backoff = 1000L
                                    }
                                    failures++
                                    setFor(run, SvcStatus.ERROR, "exited ($code)")
                                    logActivity("${def.label} exited ($code)")
                                    if (failures >= MAX_FAILURES) {
                                        appendFor(run, "Gave up after $failures failed starts.")
                                        break
                                    }
                                    delay(backoff)
                                    backoff = (backoff * 2).coerceAtMost(30_000L)
                                }
                            } catch (e: Throwable) {
                                val stray = synchronized(runnerLock) {
                                    val p = run.process
                                    run.process = null
                                    run.backoffSignal = null
                                    p
                                }
                                if (stray != null && !isCurrent(run)) {
                                    Proc.killTree(stray)
                                }
                                if (e is CancellationException || !isCurrent(run)) break
                                val ranForMs = System.currentTimeMillis() - startedAt
                                if (isTunnel && retryPolicy != null) {
                                    val decision = retryPolicy.nextDecision(ranForMs, fatalAuthReason)
                                    if (!decision.shouldRetry) {
                                        haltedWithFatalAuth = decision.fatalReason ?: (e.message ?: "Auth error")
                                        settings.tunnelDesiredRunning = false
                                        setFor(run, SvcStatus.ERROR, haltedWithFatalAuth)
                                        appendFor(run, "Tunnel halted: $haltedWithFatalAuth")
                                        logActivity("${def.label} halted: $haltedWithFatalAuth")
                                        break
                                    }
                                    setFor(run, SvcStatus.ERROR, e.message ?: "failed to start")
                                    logActivity("${def.label} failed: ${e.message}")
                                    val signal = CompletableDeferred<Unit>()
                                    val armed = synchronized(runnerLock) {
                                        if (isCurrent(run)) {
                                            run.backoffSignal = signal
                                            true
                                        } else {
                                            false
                                        }
                                    }
                                    if (!armed) break
                                    withTimeoutOrNull(decision.delayMs) { signal.await() }
                                    synchronized(runnerLock) {
                                        if (run.backoffSignal === signal) run.backoffSignal = null
                                    }
                                } else {
                                    failures++
                                    setFor(run, SvcStatus.ERROR, e.message ?: "failed to start")
                                    logActivity("${def.label} failed: ${e.message}")
                                    if (failures >= MAX_FAILURES) break
                                    delay(backoff)
                                    backoff = (backoff * 2).coerceAtMost(30_000L)
                                }
                            }
                        }
                    } finally {
                        val leftover = synchronized(runnerLock) {
                            val p = run.process
                            run.process = null
                            run.backoffSignal = null
                            if (activeRun === run && !run.cancelled) {
                                activeRun = null
                                if (isTunnel) {
                                    _state.update { it.copy(tunnelRunning = false) }
                                    if (haltedWithFatalAuth == null) {
                                        setUnchecked(SvcStatus.STOPPED, null)
                                    }
                                } else {
                                    setUnchecked(SvcStatus.STOPPED, null)
                                }
                            }
                            p
                        }
                        if (leftover != null) {
                            Proc.killTree(leftover)
                        }
                        if (isTunnel && haltedWithFatalAuth != null && !run.cancelled && !_state.value.running) {
                            ServerService.stop(ctx)
                        }
                    }
                }
                next.job = job
            }
            job.start()
        }

        fun pid(): Int? {
            val p = synchronized(runnerLock) {
                activeRun?.takeIf { !it.cancelled }?.process
            }
            return p?.let { Proc.pidOf(it) }
        }

        fun stop() {
            val p: Process?
            val job: Job?
            val signal: CompletableDeferred<Unit>?
            synchronized(runnerLock) {
                val run = activeRun
                activeRun = null
                runId++
                if (run != null) {
                    run.cancelled = true
                    signal = run.backoffSignal
                    run.backoffSignal = null
                    p = run.process
                    run.process = null
                    job = run.job
                    run.job = null
                } else {
                    signal = null
                    p = null
                    job = null
                }
                if (def.id == "tunnel") {
                    _state.update { it.copy(tunnelRunning = false) }
                }
                setUnchecked(SvcStatus.STOPPED, null)
            }
            signal?.complete(Unit)
            job?.cancel()
            if (p != null) {
                // proot's --kill-on-exit does not always reach tracees when the tracer is
                // SIGKILLed, so take the whole tree down explicitly.
                val pid = Proc.pidOf(p)
                val killed = Proc.killTree(p)
                logActivity("Stopped ${def.id} (pid=$pid, killed=$killed)")
            }
        }

        private fun isCurrent(run: RunHandle): Boolean =
            !run.cancelled && activeRun === run

        private fun setFor(run: RunHandle, status: SvcStatus, message: String?) {
            synchronized(runnerLock) {
                if (!isCurrent(run)) return
                setUnchecked(status, message)
            }
        }

        private fun setUnchecked(status: SvcStatus, message: String?) {
            val snapshot = synchronized(logsLock) { logs.toList() }
            _state.update { state ->
                state.copy(
                    services = state.services.map {
                        if (it.id == def.id) it.copy(status = status, message = message, logs = snapshot) else it
                    }
                )
            }
        }

        private fun appendFor(run: RunHandle, line: String) {
            val clean = line.trimEnd()
            if (clean.isEmpty()) return
            val snapshot = synchronized(logsLock) {
                logs.addLast(clean.take(500))
                while (logs.size > MAX_LOG_LINES) logs.removeFirst()
                logs.toList()
            }
            synchronized(runnerLock) {
                if (!isCurrent(run)) return
                _state.update { state ->
                    state.copy(
                        services = state.services.map {
                            if (it.id == def.id) it.copy(logs = snapshot) else it
                        }
                    )
                }
            }
        }
    }

    companion object {
        private const val MAX_LOG_LINES = 200
        private const val MAX_FAILURES = 6

        /**
         * Command-line fragments that identify processes started inside the guest. They are
         * only used when /proc/<pid>/status is unreadable, which happens for proot tracees.
         */
        private val GUEST_MARKERS = listOf(
            "libproot.so",
            "nginx",
            "php-fpm",
            "sshd",
            "supervisord",
            "mariadbd",
            "mysqld",
            "caddy",
            "cloudflared",
            "server.js",
            "app.py",
            "/root/projects/",
            "/mnt/projects/",
        )
    }
}
