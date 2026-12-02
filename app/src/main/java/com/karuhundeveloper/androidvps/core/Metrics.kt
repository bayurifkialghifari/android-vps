package com.karuhundeveloper.androidvps.core

import android.net.TrafficStats
import android.os.StatFs
import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File

data class Metrics(
    val cpuPercent: Float = 0f,
    val cpuHistory: List<Float> = emptyList(),
    val cores: Int = 1,
    val processCount: Int = 0,
    val memUsed: Long = 0,
    val memTotal: Long = 0,
    val swapUsed: Long = 0,
    val swapTotal: Long = 0,
    val diskUsed: Long = 0,
    val diskTotal: Long = 0,
    val rxRate: Long = 0,
    val txRate: Long = 0,
    val rxTotal: Long = 0,
    val txTotal: Long = 0,
    val uptimeSeconds: Long = 0,
)

/**
 * Android 10+ denies apps access to /proc/stat, /proc/loadavg and /proc/net/dev.
 * Per-process /proc/<pid>/stat is still readable for our own uid, so CPU is the
 * server's own usage. Network comes from TrafficStats, which needs no permission.
 */
class MetricsSampler(
    private val paths: Paths,
    private val rootPids: () -> List<Int>,
) {

    private val _state = MutableStateFlow(Metrics(cores = Runtime.getRuntime().availableProcessors()))
    val state: StateFlow<Metrics> = _state.asStateFlow()

    private var lastTicks: Long? = null
    private var lastNet: NetTimes? = null
    private var lastAt = 0L
    private val cpuHistory = ArrayDeque<Float>()

    fun start(scope: CoroutineScope) {
        scope.launch(Dispatchers.IO) {
            while (isActive) {
                runCatching { sample() }
                delay(1000)
            }
        }
    }

    private fun sample() {
        val now = System.currentTimeMillis()
        val elapsed = if (lastAt == 0L) 1f else ((now - lastAt).coerceAtLeast(1) / 1000f)
        lastAt = now

        val pids = Proc.trees(rootPids())
        var ticks = 0L
        for (pid in pids) ticks += Proc.statTicks(pid) ?: 0L
        val cpuPercent = if (lastTicks != null) {
            val delta = (ticks - lastTicks!!).coerceAtLeast(0)
            (delta.toFloat() / (elapsed * 100f * Runtime.getRuntime().availableProcessors()))
                .coerceIn(0f, 100f) * 100f
        } else 0f
        lastTicks = ticks
        cpuHistory.addLast(cpuPercent)
        while (cpuHistory.size > 60) cpuHistory.removeFirst()

        val mem = readMem()
        val net = readNet()
        val rxRate = if (net != null && lastNet != null) {
            ((net.rx - lastNet!!.rx).coerceAtLeast(0) / elapsed).toLong()
        } else 0L
        val txRate = if (net != null && lastNet != null) {
            ((net.tx - lastNet!!.tx).coerceAtLeast(0) / elapsed).toLong()
        } else 0L
        lastNet = net

        val stat = StatFs(paths.files.path)
        val total = stat.blockCountLong * stat.blockSizeLong
        val available = stat.availableBytes

        _state.value = Metrics(
            cpuPercent = cpuPercent,
            cpuHistory = cpuHistory.toList(),
            cores = Runtime.getRuntime().availableProcessors(),
            processCount = pids.size,
            memUsed = (mem?.total ?: 0L) - (mem?.available ?: 0L),
            memTotal = mem?.total ?: 0L,
            swapUsed = (mem?.swapTotal ?: 0L) - (mem?.swapFree ?: 0L),
            swapTotal = mem?.swapTotal ?: 0L,
            diskUsed = (total - available).coerceAtLeast(0),
            diskTotal = total,
            rxRate = rxRate,
            txRate = txRate,
            rxTotal = net?.rx ?: 0L,
            txTotal = net?.tx ?: 0L,
            uptimeSeconds = SystemClock.elapsedRealtime() / 1000,
        )
    }

    private data class MemInfo(val total: Long, val available: Long, val swapTotal: Long, val swapFree: Long)

    private fun readMem(): MemInfo? = runCatching {
        val values = HashMap<String, Long>()
        File("/proc/meminfo").forEachLine { line ->
            val parts = line.split(':')
            if (parts.size == 2) {
                val value = parts[1].trim().split(Regex("\\s+")).firstOrNull()?.toLongOrNull()
                if (value != null) values[parts[0]] = value * 1024
            }
        }
        MemInfo(
            total = values["MemTotal"] ?: 0L,
            available = values["MemAvailable"] ?: 0L,
            swapTotal = values["SwapTotal"] ?: 0L,
            swapFree = values["SwapFree"] ?: 0L,
        )
    }.getOrNull()

    private data class NetTimes(val rx: Long, val tx: Long)

    private fun readNet(): NetTimes? {
        val rx = TrafficStats.getTotalRxBytes()
        val tx = TrafficStats.getTotalTxBytes()
        if (rx < 0 || tx < 0) return null
        return NetTimes(rx, tx)
    }
}
