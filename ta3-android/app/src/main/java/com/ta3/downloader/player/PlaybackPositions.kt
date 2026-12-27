package com.ta3.downloader.player

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Where each item was left, by media id (a downloaded file's path or an online episode's address), so playback
 * resumes there. An item played (almost) to the end counts as finished and starts from the beginning next time.
 */
object PlaybackPositions {
    private const val PREFS = "playback_positions"
    /** Within this much of the end a file counts as heard/watched. */
    private const val END_MARGIN_MS = 30_000L

    private val _changes = MutableStateFlow(0)
    /** Bumped on every change, so lists showing watched/continue marks refresh. */
    val changes: StateFlow<Int> = _changes

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun save(context: Context, path: String, positionMs: Long, durationMs: Long) {
        if (path.isEmpty() || positionMs < 0) return
        if (durationMs > 0 && positionMs >= durationMs - END_MARGIN_MS) { markFinished(context, path); return }
        prefs(context).edit().putLong(path, positionMs).remove("done:$path").putLong("at:$path", System.currentTimeMillis())
            .apply { if (durationMs > 0) putLong("dur:$path", durationMs) }.apply()
        _changes.value++
    }

    fun markFinished(context: Context, path: String) {
        prefs(context).edit().remove(path).putBoolean("done:$path", true).apply()
        _changes.value++
    }

    /** Where to start [path]: the saved position, or 0 for a new or finished file. */
    fun resumeAt(context: Context, path: String): Long = prefs(context).getLong(path, 0L)

    /** Length of [path] as the player last saw it (ms), 0 if never played; for sources that give no length. */
    fun lengthOf(context: Context, path: String): Long = prefs(context).getLong("dur:$path", 0L)

    /** When [path]'s position was last saved (epoch ms), 0 if never or before this was recorded. */
    fun savedAt(context: Context, path: String): Long = prefs(context).getLong("at:$path", 0L)

    /** Of the ids starting with [prefix] (a series' episodes), the one whose position was saved last; null if none. */
    fun latest(context: Context, prefix: String): String? = prefs(context).all.entries
        .filter { it.key.startsWith("at:$prefix") }
        .maxByOrNull { it.value as? Long ?: 0L }?.key?.removePrefix("at:")

    /**
     * Takes [ids] out of Home's "Pokračovať" without forgetting where they were left; one played again afterwards
     * (a newer saved position) comes back.
     */
    fun hide(context: Context, ids: Collection<String>) {
        val now = System.currentTimeMillis()
        prefs(context).edit().apply { ids.forEach { putLong("hidden:$it", now) } }.apply()
        _changes.value++
    }

    fun isHidden(context: Context, path: String): Boolean {
        val hiddenAt = prefs(context).getLong("hidden:$path", 0L)
        return hiddenAt > 0 && hiddenAt >= savedAt(context, path)
    }

    /** The file at [from] is replaced by [to] (a sound copy by its video): it goes on where the old one was left, unless [to] was played since. */
    fun carryOver(context: Context, from: String, to: String) {
        val p = prefs(context)
        if (from == to || p.contains(to) && savedAt(context, to) >= savedAt(context, from)) return
        val done = isFinished(context, from)
        if (!p.contains(from) && !done) return
        p.edit().apply {
            if (done) { remove(to); putBoolean("done:$to", true) } else { putLong(to, resumeAt(context, from)); remove("done:$to") }
            for (k in listOf("at:", "dur:", "hidden:")) if (p.contains("$k$from")) putLong("$k$to", p.getLong("$k$from", 0L)) else remove("$k$to")
        }.apply()
        _changes.value++
    }

    /** [path] was cut anew: what was at a time in it is now [by] ms later, in a file [lengthMs] long. A place that was cut away is its beginning. */
    fun shift(context: Context, path: String, by: Long, lengthMs: Long) {
        val p = prefs(context)
        p.edit().apply {
            if (p.contains(path)) putLong(path, (p.getLong(path, 0L) + by).takeIf { it in 0 until lengthMs - END_MARGIN_MS } ?: 0L)
            if (p.contains("dur:$path")) putLong("dur:$path", lengthMs)
        }.apply()
        _changes.value++
    }

    fun isFinished(context: Context, path: String): Boolean = prefs(context).getBoolean("done:$path", false)
}
