package com.ta3.downloader

import android.content.Context
import android.os.Environment
import java.io.File

/**
 * YouTube downloads stream into "<name>.tmp" files (or "<name>_v.tmp" / "_a.tmp" for video) and are renamed or deleted
 * when they finish. A download that was killed midway leaves its .tmp behind and nothing ever resumes it, so remove
 * leftovers. A live download keeps modifying its file, so anything untouched for [STALE_AFTER_MS] is dead.
 */
object StaleTempCleaner {
    private const val TAG = "StaleTempCleaner"
    const val STALE_AFTER_MS = 2 * 60 * 60 * 1000L

    fun isStale(fileName: String, lastModifiedMs: Long, nowMs: Long): Boolean =
        fileName.endsWith(".tmp") && lastModifiedMs > 0 && nowMs - lastModifiedMs >= STALE_AFTER_MS

    fun run(context: Context, nowMs: Long = System.currentTimeMillis()): Int {
        val root = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "YouTube")
        return cleanDir(root, nowMs) { AppLogger.i(TAG, it) }
    }

    internal fun cleanDir(root: File, nowMs: Long, log: (String) -> Unit): Int {
        var removed = 0
        try {
            root.listFiles()?.forEach { channelDir ->
                if (!channelDir.isDirectory) return@forEach
                channelDir.listFiles()?.forEach { f ->
                    if (f.isFile && isStale(f.name, f.lastModified(), nowMs) && f.delete()) {
                        removed++
                        log("Removed abandoned partial download: ${channelDir.name}/${f.name} (${f.length() / 1024} KB left)")
                    }
                }
            }
        } catch (e: Exception) {
            log("Cleanup failed: ${e.message}")
        }
        return removed
    }
}
