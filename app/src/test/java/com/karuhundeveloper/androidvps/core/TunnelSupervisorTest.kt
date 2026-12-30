package com.karuhundeveloper.androidvps.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TunnelSupervisorTest {

    @Test
    fun normalizeProtocol_acceptsValidAndFallsBackToAuto() {
        val cases = listOf(
            "auto" to "auto",
            "AUTO" to "auto",
            "  auto  " to "auto",
            "quic" to "quic",
            " QUIC " to "quic",
            "http2" to "http2",
            "Http2" to "http2",
            "  http2\t" to "http2",
            "" to "auto",
            "   " to "auto",
            "tcp" to "auto",
            "http3" to "auto",
            "wireguard" to "auto",
        )
        for ((input, expected) in cases) {
            assertEquals("input='$input'", expected, TunnelSupervisor.normalizeProtocol(input))
        }
    }

    @Test
    fun buildCloudflaredArgs_autoOmitsProtocolAndNeverLeaksToken() {
        val args = TunnelSupervisor.buildCloudflaredArgs(
            exe = "/data/app/libcloudflared.so",
            protocol = "auto",
        )
        assertEquals(
            listOf("/data/app/libcloudflared.so", "tunnel", "--no-autoupdate", "--retries", "10", "run"),
            args,
        )
        assertFalse(args.contains("--protocol"))
        assertFalse(args.contains("--token"))
    }

    @Test
    fun buildCloudflaredArgs_explicitProtocolsAndRetriesCoercion() {
        val quicArgs = TunnelSupervisor.buildCloudflaredArgs("/bin/cloudflared", " QUIC ", retries = 5)
        assertEquals(
            listOf("/bin/cloudflared", "tunnel", "--no-autoupdate", "--protocol", "quic", "--retries", "5", "run"),
            quicArgs,
        )

        val http2Args = TunnelSupervisor.buildCloudflaredArgs("/bin/cloudflared", "Http2", retries = 0)
        assertEquals(
            listOf("/bin/cloudflared", "tunnel", "--no-autoupdate", "--protocol", "http2", "--retries", "1", "run"),
            http2Args,
        )

        val invalidProtoArgs = TunnelSupervisor.buildCloudflaredArgs("/bin/cloudflared", "bogus", retries = -3)
        assertEquals(
            listOf("/bin/cloudflared", "tunnel", "--no-autoupdate", "--retries", "1", "run"),
            invalidProtoArgs,
        )
        assertFalse(invalidProtoArgs.any { it.contains("token", ignoreCase = true) })
    }

    @Test
    fun formatResolvConf_stripsZoneSuffixTrimsDeduplicatesAndFallsBack() {
        assertEquals(
            "nameserver 1.1.1.1\nnameserver 8.8.8.8\n",
            TunnelSupervisor.formatResolvConf(emptyList()),
        )
        assertEquals(
            "nameserver 1.1.1.1\nnameserver 8.8.8.8\n",
            TunnelSupervisor.formatResolvConf(listOf("", "   ", "%wlan0")),
        )
        assertEquals(
            "nameserver 192.168.1.1\nnameserver fe80::1\nnameserver 2001:4860:4860::8888\n",
            TunnelSupervisor.formatResolvConf(
                listOf(
                    "  192.168.1.1  ",
                    "fe80::1%wlan0",
                    "fe80::1%rmnet0",
                    "192.168.1.1",
                    " 2001:4860:4860::8888%rmnet_data0 ",
                    "",
                ),
            ),
        )
    }

    @Test
    fun classifyLogLine_distinguishesConnectedAuthTransientAndIgnorable() {
        assertEquals(
            TunnelLogEvent.Connected("Connected"),
            TunnelSupervisor.classifyLogLine("2026-12-28T10:00:00Z INF Registered tunnel connection connIndex=0"),
        )

        assertEquals(
            TunnelLogEvent.AuthError("Invalid connector token"),
            TunnelSupervisor.classifyLogLine("ERR Provided Tunnel token is not valid."),
        )
        assertEquals(
            TunnelLogEvent.AuthError("Invalid connector token"),
            TunnelSupervisor.classifyLogLine("ERR invalid tunnel secret provided"),
        )

        // Broad "Unauthorized" alone must NOT permanently halt retries as AuthError.
        val unauthorizedOnly = TunnelSupervisor.classifyLogLine("ERR edge response: 401 Unauthorized")
        assertFalse(unauthorizedOnly is TunnelLogEvent.AuthError)

        val transientLines = listOf(
            "ERR Initiating shutdown error=\"context canceled\"",
            "WRN Connection terminated error=\"EOF\"",
            "ERR failed to connect to origin",
            "ERR Register tunnel error from server side",
        )
        for (line in transientLines) {
            val event = TunnelSupervisor.classifyLogLine(line)
            assertTrue("Expected TransientError for '$line', got $event", event is TunnelLogEvent.TransientError)
        }

        val longTransient = "ERR failed to dial edge " + "x".repeat(250)
        val truncated = TunnelSupervisor.classifyLogLine(longTransient) as TunnelLogEvent.TransientError
        assertEquals(160, truncated.message.length)

        assertNull(TunnelSupervisor.classifyLogLine("   "))
        assertNull(TunnelSupervisor.classifyLogLine("INF Starting tunnel tunnelID=abc"))
    }

    @Test
    fun retryPolicy_exponentialBackoffNeverGivesUpOnTransientErrors() {
        val policy = TunnelRetryPolicy(
            initialMs = 1_000L,
            maxMs = 60_000L,
            stableThresholdMs = 15_000L,
        )

        val expectedDelays = listOf(
            1_000L, 2_000L, 4_000L, 8_000L, 16_000L, 32_000L,
            60_000L, 60_000L, 60_000L, 60_000L, 60_000L, 60_000L,
        )
        expectedDelays.forEachIndexed { idx, expected ->
            val decision = policy.nextDecision(ranForMs = 500L, fatalAuthReason = null)
            assertTrue("Attempt ${idx + 1} must retry", decision.shouldRetry)
            assertEquals("Attempt ${idx + 1} delay", expected, decision.delayMs)
            assertNull(decision.fatalReason)
            assertEquals(idx + 1, policy.consecutiveFailures)
        }
    }

    @Test
    fun retryPolicy_resetsAfterStableThresholdOrManualReset() {
        val policy = TunnelRetryPolicy(
            initialMs = 1_000L,
            maxMs = 60_000L,
            stableThresholdMs = 15_000L,
        )

        assertEquals(1_000L, policy.nextDecision(ranForMs = 1_000L, fatalAuthReason = null).delayMs)
        assertEquals(2_000L, policy.nextDecision(ranForMs = 14_999L, fatalAuthReason = null).delayMs)
        assertEquals(2, policy.consecutiveFailures)

        // Exactly at stableThresholdMs -> resets delay and failure count before computing next delay.
        val afterStable = policy.nextDecision(ranForMs = 15_000L, fatalAuthReason = null)
        assertTrue(afterStable.shouldRetry)
        assertEquals(1_000L, afterStable.delayMs)
        assertEquals(1, policy.consecutiveFailures)

        assertEquals(2_000L, policy.nextDecision(ranForMs = 100L, fatalAuthReason = null).delayMs)
        policy.reset()
        assertEquals(0, policy.consecutiveFailures)
        assertEquals(1_000L, policy.nextDecision(ranForMs = 100L, fatalAuthReason = null).delayMs)

        policy.onRunningStable()
        assertEquals(0, policy.consecutiveFailures)
        assertEquals(1_000L, policy.nextDecision(ranForMs = 100L, fatalAuthReason = null).delayMs)
    }

    @Test
    fun retryPolicy_haltsImmediatelyOnFatalAuthReason() {
        val policy = TunnelRetryPolicy()
        val decision = policy.nextDecision(
            ranForMs = 60_000L,
            fatalAuthReason = "Invalid connector token",
        )
        assertFalse(decision.shouldRetry)
        assertEquals(0L, decision.delayMs)
        assertEquals("Invalid connector token", decision.fatalReason)
    }
}
