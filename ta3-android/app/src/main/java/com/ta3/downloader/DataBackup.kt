package com.ta3.downloader

import android.content.Context
import android.os.Environment
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Safety net for the app's own state files (download history, pending queue, deleted-URL list, custom channels).
 * On every process start, copies each file to Downloads/TA3/backup/ when its content changed since the newest
 * backup, keeping the last few. It runs before anything reads those files, so a bad update can never be the only
 * copy of the history. Restore = copy a backup file back over the original name.
 */
object DataBackup {
    private const val TAG = "DataBackup"
    private const val KEEP_PER_FILE = 5
    private val STATE_FILES = listOf(
        "downloads_registry.json", "pending_downloads.json", "deleted_episode_urls.json"
    )

    fun backupDir(): File = File(
        File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "TA3"), "backup"
    )

    fun run(context: Context) {
        try {
            val dir = backupDir().apply { mkdirs() }
            val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
            for (name in STATE_FILES) {
                val src = File(context.filesDir, name)
                if (src.exists()) backupOne(src, dir, name, stamp)
            }
            val channels = File(File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "TA3"), "custom_channels.json")
            if (channels.exists()) backupOne(channels, dir, "custom_channels.json", stamp)
        } catch (e: Exception) {
            AppLogger.w(TAG, "Backup failed: ${e.message}")
        }
    }

    private fun backupOne(src: File, dir: File, name: String, stamp: String) {
        val base = name.removeSuffix(".json")
        val existing = (dir.listFiles { f -> f.name.startsWith("$base.") && f.name.endsWith(".json") } ?: emptyArray())
            .sortedBy { it.name }
        val bytes = src.readBytes()
        if (existing.lastOrNull()?.readBytes()?.contentEquals(bytes) == true) return
        File(dir, "$base.$stamp-v${BuildConfig.VERSION_CODE}.json").writeBytes(bytes)
        val all = (dir.listFiles { f -> f.name.startsWith("$base.") && f.name.endsWith(".json") } ?: emptyArray()).sortedBy { it.name }
        all.dropLast(KEEP_PER_FILE).forEach { it.delete() }
        AppLogger.i(TAG, "Backed up $name (${bytes.size} B)")
    }
}
