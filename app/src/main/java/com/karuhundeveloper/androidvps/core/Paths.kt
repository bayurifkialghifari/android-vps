package com.karuhundeveloper.androidvps.core

import android.content.Context
import android.os.Environment
import java.io.File

/**
 * On-device layout.
 *
 * proot, its loader and cloudflared ship inside the APK as lib<name>.so and run from
 * nativeLibraryDir, the only place an app targeting SDK >= 29 may exec from.
 */
class Paths(ctx: Context) {
    val libDir: File = File(ctx.applicationInfo.nativeLibraryDir)
    val files: File = ctx.filesDir
    val resolvConf: File = File(files, "resolv.conf")
    val rootfs: File = File(files, "debian")
    val shared: File = File(files, "shared")
    val sharedProjects: File = File(Environment.getExternalStorageDirectory(), "AndroidVPS/projects")
    val deps: File = File(files, "deps")
    val scripts: File = File(shared, "scripts")
    val logs: File = File(files, "logs")
    val tmp: File = File(ctx.cacheDir, "tmp")

    fun exe(name: String): String = File(libDir, "lib$name.so").path

    fun ensure() {
        for (dir in listOf(shared, deps, scripts, logs, tmp)) dir.mkdirs()
        // Only succeeds after the user grants all-files access; harmless otherwise.
        runCatching { sharedProjects.mkdirs() }
    }
}
