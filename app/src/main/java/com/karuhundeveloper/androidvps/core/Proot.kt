package com.karuhundeveloper.androidvps.core

import android.content.Context
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Runs a Debian userland through proot.
 *
 * proot's loader lives in nativeLibraryDir; guest binaries in app storage are mapped with
 * mmap(PROT_EXEC), which SDK 29+ still allows (only execve() of app data is blocked).
 */
class Proot(private val ctx: Context, private val paths: Paths) {

    /**
     * Extra `-b host:guest` mounts appended after the shared folder mounts. The project
     * manager uses this to keep symlink-heavy dependency folders on app storage while the
     * project itself stays on shared storage.
     */
    @Volatile
    var extraBinds: (() -> List<String>)? = null

    fun command(
        argv: List<String>,
        env: Map<String, String> = emptyMap(),
        workdir: String = "/root",
    ): List<String> = buildList {
        add(paths.exe("proot"))
        addAll(
            listOf(
                "-0", "--link2symlink", "--kill-on-exit", "--sysvipc",
                "-r", paths.rootfs.path, "-w", workdir,
            ),
        )
        for (bind in BINDS) addAll(listOf("-b", bind))
        addAll(listOf("-b", "${paths.shared.path}:/mnt/shared"))
        if (paths.sharedProjects.isDirectory) {
            addAll(listOf("-b", "${paths.sharedProjects.path}:/mnt/projects"))
        }
        extraBinds?.invoke()?.forEach { addAll(listOf("-b", it)) }
        add("/usr/bin/env")
        add("-i")
        for ((k, v) in BASE_ENV + env) add("$k=$v")
        addAll(argv)
    }

    fun tunnelCommand(args: List<String>, resolvConf: File): List<String> = buildList {
        add(paths.exe("proot"))
        add("--kill-on-exit")
        add("-b")
        add("${resolvConf.path}:/etc/resolv.conf")
        addAll(args)
    }

    fun processEnv(): Map<String, String> = buildMap {
        put("PROOT_LOADER", paths.exe("proot-loader"))
        put("PROOT_TMP_DIR", paths.tmp.path)
        if (!seccompWorks()) put("PROOT_NO_SECCOMP", "1")
    }

    fun startTunnel(
        args: List<String>,
        resolvConf: File,
        env: Map<String, String> = emptyMap(),
    ): Process {
        val pb = ProcessBuilder(tunnelCommand(args, resolvConf))
            .directory(paths.files)
            .redirectErrorStream(true)
        pb.environment().putAll(processEnv())
        pb.environment().putAll(env)
        return pb.start()
    }

    fun start(
        argv: List<String>,
        env: Map<String, String> = emptyMap(),
        workdir: String = "/root",
    ): Process {
        val pb = ProcessBuilder(command(argv, env, workdir))
            .directory(paths.files)
            .redirectErrorStream(true)
        pb.environment().putAll(processEnv())
        return pb.start()
    }

    /** Runs a command and streams its merged output line by line. Returns the exit code. */
    fun run(
        argv: List<String>,
        env: Map<String, String> = emptyMap(),
        workdir: String = "/root",
        onLine: (String) -> Unit,
    ): Int {
        val p = start(argv, env, workdir)
        p.outputStream.close()
        p.inputStream.bufferedReader().useLines { lines -> lines.forEach(onLine) }
        return p.waitFor()
    }

    /** Runs a guest shell script. */
    fun shell(script: String, onLine: (String) -> Unit): Int =
        run(listOf("/bin/sh", "-c", script), onLine = onLine)

    /**
     * Android's app seccomp policy rejects fork(2) on some ABIs; proot rewrites it into
     * clone(2), but only in plain ptrace mode. Probe whether the faster seccomp mode can fork.
     */
    private fun seccompWorks(): Boolean {
        cachedSeccomp?.let { return it }
        val probeCmd = if (File(paths.rootfs, "bin/sh").exists()) {
            command(listOf("/bin/sh", "-c", "/bin/true; /bin/true"))
        } else {
            listOf(
                paths.exe("proot"),
                "--kill-on-exit",
                "/system/bin/sh",
                "-c",
                "/system/bin/sh -c :; /system/bin/sh -c :",
            )
        }
        val ok = try {
            val pb = ProcessBuilder(probeCmd)
                .directory(paths.files)
                .redirectErrorStream(true)
            pb.environment()["PROOT_LOADER"] = paths.exe("proot-loader")
            pb.environment()["PROOT_TMP_DIR"] = paths.tmp.path
            val p = pb.start()
            p.inputStream.readBytes()
            p.waitFor(20, TimeUnit.SECONDS) && p.exitValue() == 0
        } catch (_: IOException) {
            false
        } catch (_: IllegalThreadStateException) {
            false
        }
        cachedSeccomp = ok
        return ok
    }

    companion object {
        private val BINDS = listOf("/dev", "/proc", "/sys")

        val BASE_ENV = mapOf(
            "HOME" to "/root",
            "USER" to "root",
            "LOGNAME" to "root",
            "SHELL" to "/bin/bash",
            "LANG" to "C.UTF-8",
            "LC_ALL" to "C.UTF-8",
            "TERM" to "xterm-256color",
            "TMPDIR" to "/tmp",
            "PATH" to "/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin",
        )

        @Volatile
        private var cachedSeccomp: Boolean? = null
    }
}
