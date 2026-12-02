package com.karuhundeveloper.androidvps.core

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class TunnelRoute(
    val hostname: String,
    val port: Int,
)

data class TunnelState(
    val apiTokenSet: Boolean = false,
    val loaded: Boolean = false,
    val accountId: String? = null,
    val accountName: String = "",
    val tunnels: List<CfTunnel> = emptyList(),
    val tunnelId: String? = null,
    val tunnelName: String = "",
    val zones: List<CfZone> = emptyList(),
    val routes: List<TunnelRoute> = emptyList(),
    val busy: String? = null,
    val error: String? = null,
    val log: List<String> = emptyList(),
    val tests: Map<String, String> = emptyMap(),
)

/**
 * Manages public hostnames for a remotely-managed Cloudflare Tunnel.
 *
 * The connector still runs in token mode; Cloudflare owns the configuration. This class
 * uses a scoped API token to read the tunnel's current ingress, write a new one, and keep
 * the matching DNS CNAMEs in sync. The API token is stored in encrypted preferences and
 * never written to logs or exported diagnostics.
 */
class TunnelManager(
    private val ctx: Context,
    private val paths: Paths,
    private val secrets: SharedPreferences,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val prefs = ctx.getSharedPreferences("avps_tunnel", Context.MODE_PRIVATE)

    private val _state = MutableStateFlow(
        TunnelState(
            apiTokenSet = apiToken().isNotBlank(),
            accountId = prefs.getString("account_id", null)?.takeIf { it.isNotBlank() },
            tunnelId = prefs.getString("tunnel_id", null)?.takeIf { it.isNotBlank() },
            routes = loadRoutes(),
        )
    )
    val state: StateFlow<TunnelState> = _state.asStateFlow()

    /** Called after a successful apply so the controller can start the connector. */
    var onApplied: (() -> Unit)? = null

    /** Called with a tunnel token so the controller can point the connector at the selection. */
    var onConnectorToken: ((String) -> Unit)? = null

    private var connectJob: Job? = null
    private var configRaw = JSONObject()
    private val preserved = mutableListOf<JSONObject>()
    private var removedHostnames = loadRemoved()

    val exe: String = paths.exe("cloudflared")

    init {
        // Reconnect silently when a token is already stored, so the route list is
        // populated after a restart without the user tapping Refresh.
        if (_state.value.apiTokenSet) connect()
    }

    fun apiToken(): String =
        runCatching { secrets.getString("cf_api_token", "").orEmpty() }.getOrDefault("")

    fun saveApiToken(value: String) {
        val token = value.trim()
        if (token.isBlank()) {
            disconnect()
            return
        }
        runCatching { secrets.edit().putString("cf_api_token", token).apply() }
        _state.update { it.copy(apiTokenSet = true, error = null, log = emptyList()) }
        connect()
    }

    fun connect() {
        val token = apiToken()
        if (token.isBlank()) {
            _state.update { it.copy(apiTokenSet = false, error = "Add a Cloudflare API token first.") }
            return
        }
        if (connectJob?.isActive == true) return
        _state.update { it.copy(busy = "Connecting to Cloudflare", error = null) }
        connectJob = scope.launch {
            try {
                val api = CloudflareApi(token)
                val status = api.verify()
                if (status != "active") {
                    throw CloudflareException("The API token is $status. Create a new token or activate it.")
                }
                val accounts = api.accounts()
                if (accounts.isEmpty()) {
                    throw CloudflareException(
                        "This token cannot see any account. Add Account → Account Settings → Read.",
                    )
                }
                val savedAccount = _state.value.accountId
                    ?: prefs.getString("account_id", null)
                val account = accounts.firstOrNull { it.id == savedAccount } ?: accounts.first()
                val tunnels = api.tunnels(account.id)
                val zones = api.zones().filter {
                    it.accountId.isBlank() || it.accountId == account.id
                }
                val savedTunnel = _state.value.tunnelId
                    ?: prefs.getString("tunnel_id", null)
                val tunnel = tunnels.firstOrNull { it.id == savedTunnel }
                    ?: tunnels.singleOrNull()

                prefs.edit()
                    .putString("account_id", account.id)
                    .putString("tunnel_id", tunnel?.id)
                    .apply()

                _state.update {
                    it.copy(
                        loaded = true,
                        accountId = account.id,
                        accountName = account.name,
                        tunnels = tunnels,
                        tunnelId = tunnel?.id,
                        tunnelName = tunnel?.name.orEmpty(),
                        zones = zones,
                        busy = null,
                        error = null,
                    )
                }
                append("Connected to ${account.name}.")
                if (tunnel != null) loadConfig(api, account.id, tunnel.id)
                else if (tunnels.isEmpty()) append("No tunnels found in this account.")
            } catch (e: Exception) {
                _state.update { it.copy(busy = null, loaded = false, error = friendly(e)) }
            }
        }
    }

    fun selectTunnel(id: String) {
        val tunnel = _state.value.tunnels.firstOrNull { it.id == id } ?: return
        prefs.edit().putString("tunnel_id", id).apply()
        _state.update { it.copy(tunnelId = id, tunnelName = tunnel.name, routes = emptyList()) }
        val accountId = _state.value.accountId ?: return
        _state.update { it.copy(busy = "Loading tunnel routes") }
        scope.launch {
            try {
                loadConfig(CloudflareApi(apiToken()), accountId, id)
                _state.update { it.copy(busy = null, error = null) }
            } catch (e: Exception) {
                _state.update { it.copy(busy = null, error = friendly(e)) }
            }
        }
    }

    fun refresh() = connect()

    /** Re-reads only the tunnel list so connector status changes show up without a full reload. */
    fun refreshStatus() {
        val accountId = _state.value.accountId ?: return
        if (apiToken().isBlank()) return
        scope.launch {
            runCatching {
                val tunnels = CloudflareApi(apiToken()).tunnels(accountId)
                _state.update { current ->
                    val selected = tunnels.firstOrNull { it.id == current.tunnelId }
                    current.copy(
                        tunnels = tunnels,
                        tunnelName = selected?.name ?: current.tunnelName,
                    )
                }
            }
        }
    }

    /**
     * Fetches the selected tunnel's connector token and hands it to the controller.
     * This is the safe alternative to copying the token from the dashboard: the app already
     * holds a scoped API token that is allowed to read the tunnel it manages.
     */
    fun useForConnector() {
        if (_state.value.busy != null) return
        val accountId = _state.value.accountId
        val tunnelId = _state.value.tunnelId
        if (accountId == null || tunnelId == null) {
            _state.update { it.copy(error = "Choose a tunnel first.") }
            return
        }
        if (apiToken().isBlank()) {
            _state.update { it.copy(error = "Add a Cloudflare API token first.") }
            return
        }
        _state.update { it.copy(busy = "Switching connector", error = null) }
        scope.launch {
            try {
                val token = CloudflareApi(apiToken()).tunnelToken(accountId, tunnelId)
                if (token.isBlank()) {
                    throw CloudflareException("Cloudflare did not return a connector token.")
                }
                onConnectorToken?.invoke(token)
                append("Connector token switched to ${_state.value.tunnelName}.")
                _state.update { it.copy(busy = null) }
            } catch (e: Exception) {
                _state.update { it.copy(busy = null, error = friendly(e)) }
            }
        }
    }

    private fun loadConfig(api: CloudflareApi, accountId: String, tunnelId: String) {
        val config = api.tunnelConfig(accountId, tunnelId)
        configRaw = config.raw
        preserved.clear()
        val imported = mutableListOf<TunnelRoute>()
        for (rule in config.ingress) {
            val hostname = rule.hostname
            if (hostname == null) {
                // Keep hostname-less rules such as a bastion service, but drop the
                // http_status catch-all because apply writes a fresh one at the end.
                if (!rule.service.orEmpty().startsWith("http_status:")) {
                    preserved += rule.raw
                }
                continue
            }
            val port = localPort(rule.service)
            if (port != null) {
                if (imported.none { it.hostname == hostname }) {
                    imported += TunnelRoute(hostname, port)
                }
            } else {
                preserved += rule.raw
            }
        }
        saveRoutes(imported)
        _state.update { it.copy(routes = imported) }
        append("Loaded ${imported.size} route(s) from Cloudflare.")
    }

    // ------------------------------------------------------------------ routes

    fun addRoute(rawHostname: String, port: Int): String? {
        val hostname = rawHostname.trim().lowercase()
        validateHostname(hostname)?.let { return it }
        validatePort(port)?.let { return it }
        if (_state.value.routes.any { it.hostname == hostname }) {
            return "$hostname is already routed."
        }
        if (_state.value.zones.isNotEmpty() && zoneFor(hostname) == null) {
            return "No Cloudflare zone matches $hostname."
        }
        val routes = _state.value.routes + TunnelRoute(hostname, port)
        removedHostnames = removedHostnames - hostname
        saveRoutes(routes)
        saveRemoved()
        _state.update { it.copy(routes = routes, error = null) }
        return null
    }

    fun removeRoute(hostname: String) {
        val routes = _state.value.routes.filterNot { it.hostname == hostname }
        removedHostnames = removedHostnames + hostname
        saveRoutes(routes)
        saveRemoved()
        _state.update { it.copy(routes = routes, tests = it.tests - hostname) }
    }

    /**
     * Writes the remote ingress configuration and keeps DNS in sync.
     *
     * Cloudflare pushes the new config to the connected cloudflared instance, so the
     * connector does not need a restart. Rules that were not created by the app (for
     * example a non-local service) are carried over untouched.
     */
    fun applyRoutes() {
        if (_state.value.busy != null) return
        val token = apiToken()
        if (token.isBlank()) {
            _state.update { it.copy(error = "Add a Cloudflare API token first.") }
            return
        }
        val accountId = _state.value.accountId
        val tunnelId = _state.value.tunnelId
        if (accountId == null || tunnelId == null) {
            _state.update { it.copy(error = "Choose a tunnel first.") }
            return
        }
        if (_state.value.routes.isEmpty()) {
            _state.update { it.copy(error = "Add at least one hostname first.") }
            return
        }
        _state.update { it.copy(busy = "Applying routes", error = null) }
        scope.launch {
            try {
                val api = CloudflareApi(token)
                val ingress = JSONArray()
                for (route in _state.value.routes) {
                    ingress.put(
                        JSONObject()
                            .put("hostname", route.hostname)
                            .put("service", "http://127.0.0.1:${route.port}"),
                    )
                }
                for (rule in preserved) ingress.put(rule)
                ingress.put(JSONObject().put("service", "http_status:404"))

                val config = JSONObject(configRaw.toString())
                config.put("ingress", ingress)
                api.putTunnelConfig(accountId, tunnelId, config)
                append("Ingress updated.")

                var dnsErrors = 0
                for (route in _state.value.routes) {
                    val zone = zoneFor(route.hostname)
                    if (zone == null) {
                        dnsErrors++
                        append("No zone for ${route.hostname}.")
                        continue
                    }
                    try {
                        syncDns(api, zone, route.hostname, tunnelId)
                    } catch (e: Exception) {
                        dnsErrors++
                        append("DNS failed for ${route.hostname}: ${e.message}")
                    }
                }

                val stillRemoved = mutableListOf<String>()
                for (hostname in removedHostnames.toList()) {
                    val zone = zoneFor(hostname)
                    if (zone == null) {
                        stillRemoved += hostname
                        continue
                    }
                    val ok = runCatching { removeDns(api, zone, hostname, tunnelId) }.isSuccess
                    if (!ok) stillRemoved += hostname
                }
                removedHostnames = stillRemoved
                saveRemoved()

                _state.update {
                    it.copy(
                        busy = null,
                        error = if (dnsErrors > 0) "$dnsErrors DNS record(s) failed. Check the log." else null,
                    )
                }
                append(if (dnsErrors == 0) "Routes applied." else "Routes applied with errors.")
                onApplied?.invoke()
            } catch (e: Exception) {
                _state.update { it.copy(busy = null, error = friendly(e)) }
            }
        }
    }

    private fun syncDns(api: CloudflareApi, zone: CfZone, hostname: String, tunnelId: String) {
        val target = "$tunnelId.cfargotunnel.com"
        val existing = api.dnsRecords(zone.id, hostname)
            .firstOrNull { it.optString("type") == "CNAME" }
        if (existing == null) {
            api.createDns(zone.id, hostname, tunnelId)
            append("Created DNS $hostname.")
        } else {
            val content = existing.optString("content").trimEnd('.')
            val proxied = existing.optBoolean("proxied", false)
            if (content != target || !proxied) {
                api.updateDns(zone.id, existing.optString("id"), hostname, tunnelId)
                append("Updated DNS $hostname.")
            } else {
                append("DNS $hostname already points at the tunnel.")
            }
        }
    }

    private fun removeDns(api: CloudflareApi, zone: CfZone, hostname: String, tunnelId: String) {
        val target = "$tunnelId.cfargotunnel.com"
        for (record in api.dnsRecords(zone.id, hostname)) {
            if (record.optString("type") != "CNAME") continue
            if (record.optString("content").trimEnd('.') != target) continue
            api.deleteDns(zone.id, record.optString("id"))
            append("Removed DNS $hostname.")
        }
    }

    fun test(route: TunnelRoute) {
        if (_state.value.tests[route.hostname] == "Testing…") return
        _state.update { it.copy(tests = it.tests + (route.hostname to "Testing…")) }
        scope.launch {
            val client = OkHttpClient.Builder()
                .connectTimeout(5, TimeUnit.SECONDS)
                .readTimeout(10, TimeUnit.SECONDS)
                .callTimeout(15, TimeUnit.SECONDS)
                .build()
            val local = probe(client, "http://127.0.0.1:${route.port}/")
            val public = probe(client, "https://${route.hostname}/")
            _state.update {
                it.copy(tests = it.tests + (route.hostname to "Local $local · Public $public"))
            }
        }
    }

    private fun probe(client: OkHttpClient, url: String): String = runCatching {
        client.newCall(Request.Builder().url(url).build()).execute().use { response ->
            "HTTP ${response.code}"
        }
    }.getOrElse { error ->
        error.message?.take(40) ?: "failed"
    }

    fun disconnect() {
        connectJob?.cancel()
        connectJob = null
        runCatching { secrets.edit().remove("cf_api_token").apply() }
        prefs.edit()
            .remove("account_id")
            .remove("tunnel_id")
            .remove("routes")
            .remove("removed")
            .apply()
        removedHostnames = emptyList()
        configRaw = JSONObject()
        preserved.clear()
        _state.update {
            TunnelState(apiTokenSet = false, log = listOf("Disconnected from Cloudflare."))
        }
    }

    fun zoneFor(hostname: String): CfZone? = _state.value.zones
        .filter { hostname == it.name || hostname.endsWith(".${it.name}") }
        .maxByOrNull { it.name.length }

    // ------------------------------------------------------------------ helpers

    private fun localPort(service: String?): Int? {
        if (service == null) return null
        val match = Regex("^https?://(?:localhost|127\\.0\\.0\\.1):(\\d+)(?:/.*)?$")
            .find(service.trim()) ?: return null
        return match.groupValues[1].toIntOrNull()?.takeIf { it in 1024..65535 }
    }

    private fun validateHostname(hostname: String): String? {
        if (hostname.isBlank()) return "Enter a hostname."
        if (hostname.contains("://") || hostname.contains('/') || hostname.contains(' ')) {
            return "Use a bare hostname, for example app.example.com."
        }
        val valid = Regex("^(?=.{4,253}$)([a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?\\.)+[a-z]{2,63}$")
        if (!valid.matches(hostname)) return "That does not look like a valid hostname."
        return null
    }

    private fun validatePort(port: Int): String? {
        if (port !in 1024..65535) return "Port must be between 1024 and 65535."
        if (port in BLOCKED_PORTS) return "Port $port is a database/admin port and is never published."
        return null
    }

    private fun friendly(error: Throwable): String {
        val message = error.message ?: "Cloudflare request failed."
        return when {
            message.contains("Invalid request headers", true) ||
                message.contains("Invalid API Token", true) ||
                message.contains("Authentication error", true) ->
                "Cloudflare rejected the API token. Check that it is active and copied in full."
            message.contains("Unauthorized", true) ||
                message.contains("not authorized", true) ||
                message.contains("permission", true) ->
                "The token is missing a permission. It needs Account → Cloudflare Tunnel → Edit, " +
                    "Zone → DNS → Edit, Zone → Zone → Read, and Account → Account Settings → Read."
            else -> message
        }
    }

    private fun append(line: String) {
        val clean = line.trimEnd()
        if (clean.isEmpty()) return
        _state.update { it.copy(log = (it.log + clean.take(300)).takeLast(200)) }
    }

    private fun loadRoutes(): List<TunnelRoute> {
        val raw = prefs.getString("routes", null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val item = array.optJSONObject(i) ?: continue
                    val hostname = item.optString("hostname")
                    val port = item.optInt("port")
                    if (hostname.isNotBlank() && port in 1024..65535) {
                        add(TunnelRoute(hostname, port))
                    }
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun saveRoutes(routes: List<TunnelRoute>) {
        val array = JSONArray()
        for (route in routes) {
            array.put(JSONObject().put("hostname", route.hostname).put("port", route.port))
        }
        prefs.edit().putString("routes", array.toString()).apply()
    }

    private fun loadRemoved(): List<String> {
        val raw = prefs.getString("removed", null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val hostname = array.optString(i)
                    if (hostname.isNotBlank()) add(hostname)
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun saveRemoved() {
        val array = JSONArray()
        removedHostnames.forEach(array::put)
        prefs.edit().putString("removed", array.toString()).apply()
    }

    companion object {
        /** Database and admin ports are intentionally blocked from the tunnel UI. */
        private val BLOCKED_PORTS = setOf(2019, 3306, 5432)
    }
}
