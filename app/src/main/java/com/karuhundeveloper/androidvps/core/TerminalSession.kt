package com.karuhundeveloper.androidvps.core

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.File

/**
 * Interactive login shell inside Debian.
 *
 * The shell runs under `script`, which gives it a real PTY even though the app talks to it
 * through pipes. Line editing, colours and curses programs therefore behave normally.
 */
class TerminalSession(private val proot: Proot, private val paths: Paths) {
    private val _lines = MutableStateFlow(listOf("AndroidVPS terminal", ""))
    val lines: StateFlow<List<String>> = _lines.asStateFlow()

    private val _running = MutableStateFlow(false)
    val running: StateFlow<Boolean> = _running.asStateFlow()

    private val lock = Any()
    private val partial = StringBuilder()
    private var process: Process? = null
    private var reader: Thread? = null

    fun pid(): Int? = process?.let { Proc.pidOf(it) }

    fun ensureStarted() {
        synchronized(lock) {
            if (process?.isAlive == true) return
            start()
        }
    }

    fun restart() {
        synchronized(lock) {
            process?.let { p -> Proc.killTree(p) }
            process = null
            _running.value = false
            start()
        }
    }

    private fun start() {
        if (!File(paths.rootfs, "bin/bash").exists()) {
            appendLine("Debian is not installed yet.")
            return
        }
        val script = File(paths.rootfs, "usr/bin/script").exists()
        val argv = if (script) {
            listOf("/usr/bin/script", "-q", "-f", "-c", "bash -l", "/dev/null")
        } else {
            listOf("/bin/bash", "-l")
        }
        val p = try {
            proot.start(argv, mapOf("COLUMNS" to "100", "LINES" to "40"))
        } catch (e: Exception) {
            appendLine("Cannot start the shell: ${e.message}")
            return
        }
        process = p
        _running.value = true
        appendLine("— new session —")
        reader = Thread({ readLoop(p) }, "avps-terminal").apply {
            isDaemon = true
            start()
        }
    }

    private fun readLoop(p: Process) {
        val buf = ByteArray(8192)
        try {
            p.inputStream.use { input ->
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    append(String(buf, 0, n, Charsets.UTF_8))
                }
            }
        } catch (_: Exception) {
        }
        val code = runCatching { p.waitFor() }.getOrDefault(-1)
        append("\n[shell exited: $code]\n")
        _running.value = false
        synchronized(lock) {
            if (process === p) process = null
        }
    }

    private fun appendLine(text: String) = append("$text\n")

    private fun append(chunk: String) {
        synchronized(partial) {
            partial.append(chunk.replace("\r\n", "\n").replace('\r', '\n'))
            val text = partial.toString()
            val cut = text.lastIndexOf('\n')
            if (cut < 0) {
                val tail = stripAnsi(text)
                _lines.update { old ->
                    val base = if (old.isNotEmpty()) old.dropLast(1) else old
                    (base + tail).takeLast(MAX_LINES)
                }
                return
            }
            val completed = text.substring(0, cut).split('\n').map(::stripAnsi)
            partial.setLength(0)
            partial.append(text.substring(cut + 1))
            val tail = stripAnsi(partial.toString())
            _lines.update { old ->
                val base = if (old.isNotEmpty()) old.dropLast(1) else old
                (base + completed + tail).takeLast(MAX_LINES)
            }
        }
    }

    fun sendLine(line: String) = write(line + "\r")

    fun sendRaw(data: String) = write(data)

    fun clear() {
        synchronized(partial) {
            partial.setLength(0)
            _lines.value = listOf("")
        }
    }

    private fun write(data: String) {
        val p = process ?: return
        try {
            p.outputStream.write(data.toByteArray(Charsets.UTF_8))
            p.outputStream.flush()
        } catch (_: Exception) {
        }
    }

    fun close() {
        synchronized(lock) {
            process?.let { p -> Proc.killTree(p) }
            process = null
            _running.value = false
        }
    }

    companion object {
        private const val MAX_LINES = 2000

        private val ANSI = Regex(
            "\u001B\\][^\u0007]*(?:\u0007|\u001B\\\\)" +
                "|\u001B\\[[0-9;?]*[ -/]*[@-~]" +
                "|\u001B[()][A-Za-z0-9]" +
                "|\u001B[=>]"
        )

        fun stripAnsi(text: String): String = ANSI.replace(text, "")
    }
}
