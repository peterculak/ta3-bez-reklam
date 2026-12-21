package com.ta3.downloader

/** A video the user saves to a playlist: its [id] on YouTube, and its [title] and [picture] for the message. */
data class YtSaveVideo(val id: String, val title: String, val picture: String = "https://i.ytimg.com/vi/$id/mqdefault.jpg")

/** The light message after a save: "Uložené do" and the playlist, or that a new one was made; [serial] tells one from the next. */
data class YtSavedNote(val serial: Long, val video: YtSaveVideo, val first: String, val second: String?, val button: String, val playlistId: String?)

/** What the app changed of a video's playlists, and when: [target] as it is now. */
data class YtSaveChange(val target: YtSaveTarget, val atMs: Long)

/** youtube.com's list of a video's playlists says what was changed only after a while (seen 2026-12-21: one read behind). */
internal const val SAVE_RECENT_MS = 120_000L

/**
 * What a video's Save sheet shows: YouTube's [read] answer with the app's own [changes] of the last [SAVE_RECENT_MS] over it.
 * A playlist made just now that the answer doesn't have yet comes right after Pozrieť neskôr, as on YouTube.
 */
internal fun withChanges(read: List<YtSaveTarget>, changes: List<YtSaveChange>, nowMs: Long): List<YtSaveTarget> {
    val recent = changes.filter { nowMs - it.atMs < SAVE_RECENT_MS }.associateBy { it.target.id }
    val known = read.map { t -> recent[t.id]?.let { t.copy(has = it.target.has) } ?: t }
    return recent.values.filter { c -> read.none { it.id == c.target.id } }.sortedBy { it.atMs }
        .fold(known) { list, c -> newInSheet(list, c.target) }
}

/** [list] with [target] put in, or changed where it is. */
internal fun savedIn(list: List<YtSaveTarget>, target: YtSaveTarget): List<YtSaveTarget> =
    if (list.any { it.id == target.id }) list.map { if (it.id == target.id) it.copy(has = target.has) else it } else newInSheet(list, target)

/** A new playlist's place: right after Pozrieť neskôr. */
private fun newInSheet(list: List<YtSaveTarget>, target: YtSaveTarget): List<YtSaveTarget> {
    val at = list.indexOfFirst { it.id == YtPlaylist.WATCH_LATER } + 1
    return list.take(at) + target + list.drop(at)
}
