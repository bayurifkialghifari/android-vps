package com.karuhundeveloper.androidvps.core

import android.content.Context
import android.net.ConnectivityManager
import android.os.StatFs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.tukaani.xz.XZInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Debian bookworm arm64 root filesystem. Downloaded once, unpacked into app storage and
 * configured for proot (DNS, apt, shell).
 */
class Rootfs(private val ctx: Context, private val paths: Paths) {

    sealed interface Phase {
        data object Absent : Phase
        data class Downloading(val bytes: Long, val total: Long) : Phase
        data class Extracting(val entries: Int) : Phase
        data object Ready : Phase
        data class Failed(val message: String) : Phase
    }

    val installed: Boolean get() = File(paths.rootfs, ".avps-ready").exists()

    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .build()

    suspend fun install(report: (Phase) -> Unit) = withContext(Dispatchers.IO) {
        val archive = File(paths.tmp, "debian-arm64.tar.xz")
        try {
            requireSpace()
            var last: Exception? = null
            repeat(2) { attempt ->
                try {
                    if (!archive.exists() || archive.length() < MIN_ARCHIVE) {
                        archive.delete()
                        download(archive, report)
                    }
                    unpack(archive, report)
                    archive.delete()
                    report(Phase.Ready)
                    return@withContext
                } catch (e: Exception) {
                    last = e
                    archive.delete()
                    if (attempt == 0) report(Phase.Downloading(0, -1))
                }
            }
            throw last ?: IOException("Install failed")
        } catch (e: Exception) {
            report(Phase.Failed(e.message ?: e.javaClass.simpleName))
            throw e
        }
    }

    private fun requireSpace() {
        val stat = StatFs(paths.files.path)
        val free = stat.availableBytes
        if (free < MIN_FREE) {
            throw IOException("Not enough storage: ${free / 1024 / 1024} MB free, about 900 MB needed")
        }
    }

    private fun download(dest: File, report: (Phase) -> Unit) {
        var lastError: Exception? = null
        for (url in URLS) {
            try {
                val request = Request.Builder()
                    .url(url)
                    .header("User-Agent", "AndroidVPS/0.1")
                    .build()
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
                    val body = response.body ?: throw IOException("Empty response")
                    val total = body.contentLength()
                    var done = 0L
                    var lastReport = 0L
                    report(Phase.Downloading(0, total))
                    body.byteStream().use { input ->
                        dest.outputStream().use { out ->
                            val buf = ByteArray(256 * 1024)
                            while (true) {
                                val n = input.read(buf)
                                if (n < 0) break
                                out.write(buf, 0, n)
                                done += n
                                if (done - lastReport > 1_500_000) {
                                    lastReport = done
                                    report(Phase.Downloading(done, total))
                                }
                            }
                        }
                    }
                    if (dest.length() < MIN_ARCHIVE) throw IOException("Download truncated")
                    report(Phase.Downloading(done, if (total > 0) total else done))
                    return
                }
            } catch (e: Exception) {
                lastError = e
                dest.delete()
            }
        }
        throw IOException("Download failed: ${lastError?.message ?: "no mirror reachable"}")
    }

    private fun unpack(archive: File, report: (Phase) -> Unit) {
        report(Phase.Extracting(0))
        val partial = File(paths.files, "debian.partial")
        removeTree(partial)
        partial.mkdirs()
        try {
            XZInputStream(BufferedInputStream(archive.inputStream(), 1 shl 20)).use { xz ->
                Tar(partial) { n -> report(Phase.Extracting(n)) }.extract(xz)
            }
            configure(partial)
            File(partial, ".avps-ready").writeText("debian-bookworm\n")
            removeTree(paths.rootfs)
            if (!partial.renameTo(paths.rootfs)) throw IOException("Could not move the root filesystem into place")
        } catch (e: Exception) {
            removeTree(partial)
            throw e
        }
    }

    /** Per-boot config that depends on the phone's network. */
    fun refresh() {
        if (!installed) return
        configure(paths.rootfs)
    }

    private fun configure(root: File) {
        for (dir in listOf("dev", "proc", "sys", "tmp", "run", "root", "var/log", "var/www/html", "etc/apt/apt.conf.d", "etc/profile.d")) {
            File(root, dir).mkdirs()
        }
        File(root, "etc/resolv.conf").let {
            it.delete()
            it.writeText(dnsServers().joinToString("") { dns -> "nameserver $dns\n" })
        }
        File(root, "etc/hosts").let {
            it.delete()
            it.writeText("127.0.0.1 localhost\n::1 localhost\n127.0.1.1 androidvps\n")
        }
        File(root, "etc/apt/apt.conf.d/99androidvps").writeText(
            """
            |Acquire::http::Pipeline-Depth "0";
            |Acquire::Retries "3";
            |APT::Install-Recommends "false";
            |APT::Install-Suggests "false";
            |Dpkg::Use-Pty "0";
            |""".trimMargin()
        )
        File(root, "etc/profile.d/avps.sh").writeText(
            """
            |export PS1='\[\e[38;5;215m\]\u@vps\[\e[0m\]:\[\e[38;5;245m\]\w\[\e[0m\]\$ '
            |export EDITOR=nano
            |export PAGER=less
            |alias ll='ls -alF'
            |alias la='ls -A'
            |[ "${'$'}PWD" = "/" ] && cd /root 2>/dev/null || true
            |""".trimMargin()
        )
        val bashrc = File(root, "root/.bashrc")
        val line = "[ -f /etc/profile.d/avps.sh ] && . /etc/profile.d/avps.sh\n"
        if (!bashrc.exists() || !bashrc.readText().contains("avps.sh")) {
            bashrc.appendText(line)
        }
        val profile = File(root, "root/.profile")
        if (!profile.exists() || !profile.readText().contains("avps.sh")) {
            profile.appendText("[ -f /etc/profile.d/avps.sh ] && . /etc/profile.d/avps.sh\n")
        }
    }

    private fun dnsServers(): List<String> {
        val found = runCatching {
            val cm = ctx.getSystemService(ConnectivityManager::class.java)
            val link = cm.activeNetwork?.let { cm.getLinkProperties(it) }
            link?.dnsServers.orEmpty().mapNotNull { it.hostAddress?.substringBefore('%') }
        }.getOrDefault(emptyList())
        return found.ifEmpty { listOf("1.1.1.1", "8.8.8.8") }
    }

    /** rm(1) rather than File.deleteRecursively(), which would follow the rootfs's absolute symlinks. */
    private fun removeTree(dir: File) {
        if (!dir.exists()) return
        try {
            ProcessBuilder("/system/bin/rm", "-rf", "--", dir.path).start().waitFor()
        } catch (_: Exception) {
            dir.deleteRecursively()
        }
    }

    companion object {
        private const val MIN_ARCHIVE = 20_000_000L
        private const val MIN_FREE = 900L * 1024 * 1024

        /** AnLinux's proot-ready Debian 12 (bookworm) arm64 rootfs. */
        private val URLS = listOf(
            "https://raw.githubusercontent.com/EXALAB/Anlinux-Resources/master/Rootfs/Debian/arm64/debian-rootfs-arm64.tar.xz",
            "https://github.com/EXALAB/Anlinux-Resources/raw/master/Rootfs/Debian/arm64/debian-rootfs-arm64.tar.xz",
        )
    }
}
