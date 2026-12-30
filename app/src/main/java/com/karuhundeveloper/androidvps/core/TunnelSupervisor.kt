package com.karuhundeveloper.androidvps.core

sealed interface TunnelLogEvent {
    data class Connected(val message: String) : TunnelLogEvent
    data class AuthError(val message: String) : TunnelLogEvent
    data class TransientError(val message: String) : TunnelLogEvent
}

data class TunnelRetryDecision(
    val shouldRetry: Boolean,
    val delayMs: Long,
    val fatalReason: String?,
)

/**
 * Pure-Kotlin tunnel policy, command construction, DNS formatting, and log classification.
 * Kept free of android.* imports so it runs directly in JVM unit tests and on Android.
 */
object TunnelSupervisor {

    fun normalizeProtocol(raw: String): String = when (raw.trim().lowercase()) {
        "quic" -> "quic"
        "http2" -> "http2"
        else -> "auto"
    }

    fun buildCloudflaredArgs(exe: String, protocol: String, retries: Int = 10): List<String> = buildList {
        add(exe)
        add("tunnel")
        add("--no-autoupdate")
        val normalized = normalizeProtocol(protocol)
        if (normalized != "auto") {
            add("--protocol")
            add(normalized)
        }
        add("--retries")
        add(retries.coerceAtLeast(1).toString())
        add("run")
    }

    fun formatResolvConf(dnsServers: List<String>): String {
        val cleaned = dnsServers
            .map { it.trim().substringBefore('%').trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .ifEmpty { listOf("1.1.1.1", "8.8.8.8") }
        return cleaned.joinToString(separator = "\n", postfix = "\n") { "nameserver $it" }
    }

    fun classifyLogLine(line: String): TunnelLogEvent? {
        val trimmed = line.trim()
        if (trimmed.isEmpty()) return null
        return when {
            trimmed.contains("Registered tunnel connection") ->
                TunnelLogEvent.Connected("Connected")
            trimmed.contains("Provided Tunnel token is not valid", ignoreCase = true) ||
                trimmed.contains("Invalid tunnel secret", ignoreCase = true) ->
                TunnelLogEvent.AuthError("Invalid connector token")
            trimmed.contains("Initiating shutdown") ||
                trimmed.contains("Connection terminated") ||
                trimmed.contains("failed to") ||
                trimmed.contains("ERR Register tunnel error") ->
                TunnelLogEvent.TransientError(trimmed.take(160))
            else -> null
        }
    }
}

class TunnelRetryPolicy(
    val initialMs: Long = 1_000L,
    val maxMs: Long = 60_000L,
    val stableThresholdMs: Long = 15_000L,
) {
    private var currentDelayMs: Long = initialMs
    var consecutiveFailures: Int = 0
        private set

    fun onRunningStable() {
        currentDelayMs = initialMs
        consecutiveFailures = 0
    }

    fun reset() {
        currentDelayMs = initialMs
        consecutiveFailures = 0
    }

    fun nextDecision(ranForMs: Long, fatalAuthReason: String?): TunnelRetryDecision {
        if (fatalAuthReason != null) {
            return TunnelRetryDecision(
                shouldRetry = false,
                delayMs = 0L,
                fatalReason = fatalAuthReason,
            )
        }
        if (ranForMs >= stableThresholdMs) {
            reset()
        }
        consecutiveFailures++
        val delay = currentDelayMs
        currentDelayMs = (currentDelayMs * 2L).coerceAtMost(maxMs)
        return TunnelRetryDecision(
            shouldRetry = true,
            delayMs = delay,
            fatalReason = null,
        )
    }
}
