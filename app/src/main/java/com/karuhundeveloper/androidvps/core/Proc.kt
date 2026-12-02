package com.karuhundeveloper.androidvps.core

import android.system.Os
import android.system.OsConstants
import java.io.File

/**
 * Process-tree helpers. Android has no ProcessHandle, and this kernel has no
 * /proc/<pid>/task/<tid>/children, so rebuild the tree from /proc/<pid>/stat.
 */
object Proc {

    fun pidOf(process: Process): Int {
        // Android's ProcessImpl.toString() is "Process[pid=1234, exitValue=...]".
        runCatching {
            Regex("pid=(\\d+)").find(process.toString())?.groupValues?.get(1)?.toIntOrNull()
        }.getOrNull()?.let { if (it > 0) return it }

        // Process.pid() is Java 9 API and is not present on every Android release.
        runCatching {
            Process::class.java.getMethod("pid").invoke(process) as Long
        }.getOrNull()?.let { if (it > 0) return it.toInt() }

        return runCatching {
            val field = process.javaClass.getDeclaredField("pid").apply { isAccessible = true }
            when (field.type) {
                Int::class.javaPrimitiveType -> field.getInt(process)
                Long::class.javaPrimitiveType -> field.getLong(process).toInt()
                else -> -1
            }
        }.getOrDefault(-1)
    }

    /** Parent pid from /proc/<pid>/stat; field 2 is comm, which may contain spaces. */
    private fun parentOf(pid: Int): Int? = runCatching {
        val stat = File("/proc/$pid/stat").readText()
        val rest = stat.substringAfterLast(')').trim()
        rest.split(' ')[1].toInt()
    }.getOrNull()

    /** utime + stime in clock ticks, or null when the process is gone or hidden. */
    fun statTicks(pid: Int): Long? = runCatching {
        val stat = File("/proc/$pid/stat").readText()
        val rest = stat.substringAfterLast(')').trim().split(' ')
        (rest.getOrNull(11)?.toLongOrNull() ?: 0L) + (rest.getOrNull(12)?.toLongOrNull() ?: 0L)
    }.getOrNull()

    private fun tree(root: Int): List<Int> {
        val children = HashMap<Int, MutableList<Int>>()
        val pids = File("/proc").list()?.mapNotNull { it.toIntOrNull() }.orEmpty()
        for (pid in pids) {
            val parent = parentOf(pid) ?: continue
            children.getOrPut(parent) { mutableListOf() } += pid
        }
        val result = mutableListOf<Int>()
        val stack = ArrayDeque<Int>()
        stack.add(root)
        val seen = mutableSetOf<Int>()
        while (stack.isNotEmpty()) {
            val current = stack.removeLast()
            if (!seen.add(current)) continue
            result += current
            children[current]?.forEach { stack.add(it) }
        }
        return result
    }

    /** All roots plus their descendants, using one /proc scan. */
    fun trees(roots: List<Int>): Set<Int> {
        if (roots.isEmpty()) return emptySet()
        val children = HashMap<Int, MutableList<Int>>()
        val pids = File("/proc").list()?.mapNotNull { it.toIntOrNull() }.orEmpty()
        for (pid in pids) {
            val parent = parentOf(pid) ?: continue
            children.getOrPut(parent) { mutableListOf() } += pid
        }
        val result = mutableSetOf<Int>()
        val stack = ArrayDeque<Int>()
        roots.forEach { stack.add(it) }
        while (stack.isNotEmpty()) {
            val current = stack.removeLast()
            if (!result.add(current)) continue
            children[current]?.forEach { stack.add(it) }
        }
        return result
    }

    /** SIGKILL a process and every descendant. Children go first so none are reparented. */
    fun killTree(process: Process): Int {
        val pid = pidOf(process)
        if (pid <= 0) {
            return if (runCatching { process.destroyForcibly() }.isSuccess) 1 else 0
        }
        var killed = 0
        tree(pid).asReversed().forEach {
            if (runCatching { Os.kill(it, OsConstants.SIGKILL) }.isSuccess) killed++
        }
        runCatching { process.destroyForcibly() }
        return killed
    }
}
