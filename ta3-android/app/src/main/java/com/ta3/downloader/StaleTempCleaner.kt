package com.ta3.downloader

import android.content.Context
import java.io.File

/**
 * Downloads are written to "<name>.tmp" files (and "<name>_v.tmp" / "_a.tmp" for YouTube video) and renamed or deleted
 * when they finish. A download that was killed midway leaves its .tmp behind and nothing ever resumes it, so remove
 * leftovers. (Videos do carry on, from [PieceStore]: theirs go once the download is no longer wanted.) A live download keeps modifying its file, so anything untouched for [STALE_AFTER_MS] is dead.
 * The folders searched are the download folders the app knows (see DownloadManager.downloadFolders).
 */
object StaleTempCleaner {
    private const val TAG = "StaleTempCleaner"
    const val STALE_AFTER_MS = 2 * 60 * 60 * 1000L

    fun isStale(fileName: String, lastModifiedMs: Long, nowMs: Long): Boolean =
        fileName.endsWith(".tmp") && lastModifiedMs > 0 && nowMs - lastModifiedMs >= STALE_AFTER_MS

    fun run(context: Context, nowMs: Long = System.currentTimeMillis()): Int {
        val downloads = DownloadManager(context)
        return cleanFolders(downloads.downloadFolders(), nowMs) { AppLogger.i(TAG, it) } +
            PieceStore(context).clean(downloads.pendingUrls(), nowMs)
    }

    internal fun cleanFolders(folders: List<File>, nowMs: Long, log: (String) -> Unit): Int {
        var removed = 0
        try {
            for (dir in folders) {
                dir.listFiles()?.forEach { f ->
                    if (f.isFile && isStale(f.name, f.lastModified(), nowMs) && f.delete()) {
                        removed++
                        log("Removed abandoned partial download: ${dir.name}/${f.name} (${f.length() / 1024} KB left)")
                    }
                }
            }
        } catch (e: Exception) {
            log("Cleanup failed: ${e.message}")
        }
        return removed
    }
}
