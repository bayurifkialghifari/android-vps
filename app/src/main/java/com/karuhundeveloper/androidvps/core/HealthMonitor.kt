package com.karuhundeveloper.androidvps.core

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/** HTTP reachability of a project's local port. `null` means not checked yet. */
data class ProjectHealth(
    val up: Boolean? = null,
    val code: Int? = null,
    val latencyMs: Long? = null,
    val checkedAt: Long = 0L,
    val message: String? = null,
)

/**
 * Probes every enabled project that owns a port. Any HTTP response, even a 404, means the
 * process is listening; connection failures mean it is down.
 */
class HealthMonitor(private val projects: ProjectManager) {

    private val client = OkHttpClient.Builder()
        .connectTimeout(3, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .callTimeout(8, TimeUnit.SECONDS)
        .build()

    private val _state = MutableStateFlow<Map<String, ProjectHealth>>(emptyMap())
    val state: StateFlow<Map<String, ProjectHealth>> = _state.asStateFlow()

    private var job: Job? = null

    fun start(scope: CoroutineScope, serverRunning: () -> Boolean) {
        if (job?.isActive == true) return
        job = scope.launch {
            while (isActive) {
                if (serverRunning()) {
                    checkOnce()
                } else if (_state.value.isNotEmpty()) {
                    _state.value = emptyMap()
                }
                delay(INTERVAL_MS)
            }
        }
    }

    fun clear() {
        _state.value = emptyMap()
    }

    private suspend fun checkOnce() = withContext(Dispatchers.IO) {
        val targets = projects.state.value.filter { it.enabled && it.urlPort != null }
        val result = HashMap<String, ProjectHealth>(targets.size)
        for (project in targets) {
            val port = project.urlPort ?: continue
            val startedAt = System.currentTimeMillis()
            val health = runCatching {
                val request = Request.Builder()
                    .url("http://127.0.0.1:$port/")
                    .header("Connection", "close")
                    .header("User-Agent", "AndroidVPS-health")
                    .build()
                client.newCall(request).execute().use { response ->
                    ProjectHealth(
                        up = true,
                        code = response.code,
                        latencyMs = System.currentTimeMillis() - startedAt,
                        checkedAt = System.currentTimeMillis(),
                    )
                }
            }.getOrElse { error ->
                ProjectHealth(
                    up = false,
                    latencyMs = System.currentTimeMillis() - startedAt,
                    checkedAt = System.currentTimeMillis(),
                    message = error.message?.take(120),
                )
            }
            result[project.id] = health
        }
        _state.value = result
    }

    companion object {
        private const val INTERVAL_MS = 12_000L
    }
}
