package com.karuhundeveloper.androidvps.core

import java.io.File

/**
 * Size-based rotation for guest log files.
 *
 * The app keeps one previous file (`name.log.1`), so a noisy worker or nginx cannot grow a
 * log without bound. Rotation is cheap: it only renames the file when it is over the limit.
 */
object Logs {
    const val MAX_BYTES: Long = 2L * 1024 * 1024

    fun rotate(file: File, maxBytes: Long = MAX_BYTES) {
        if (!file.isFile || file.length() < maxBytes) return
        val previous = File(file.parentFile, file.name + ".1")
        runCatching {
            if (previous.exists()) previous.delete()
            file.renameTo(previous)
        }
    }

    fun rotateAll(dir: File, maxBytes: Long = MAX_BYTES) {
        dir.listFiles()?.forEach { file ->
            if (file.isFile && file.name.endsWith(".log")) rotate(file, maxBytes)
        }
    }
}
