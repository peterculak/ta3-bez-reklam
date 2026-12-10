package com.ta3.downloader.player

import android.content.Context

/**
 * Where each downloaded file was left, by file path, so playback resumes there. A file played (almost) to the end
 * counts as finished and starts from the beginning next time.
 */
object PlaybackPositions {
    private const val PREFS = "playback_positions"
    /** Within this much of the end a file counts as heard/watched. */
    private const val END_MARGIN_MS = 30_000L

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun save(context: Context, path: String, positionMs: Long, durationMs: Long) {
        if (path.isEmpty() || positionMs < 0) return
        if (durationMs > 0 && positionMs >= durationMs - END_MARGIN_MS) { markFinished(context, path); return }
        prefs(context).edit().putLong(path, positionMs).remove("done:$path").apply()
    }

    fun markFinished(context: Context, path: String) {
        prefs(context).edit().remove(path).putBoolean("done:$path", true).apply()
    }

    /** Where to start [path]: the saved position, or 0 for a new or finished file. */
    fun resumeAt(context: Context, path: String): Long = prefs(context).getLong(path, 0L)

    fun isFinished(context: Context, path: String): Boolean = prefs(context).getBoolean("done:$path", false)
}
