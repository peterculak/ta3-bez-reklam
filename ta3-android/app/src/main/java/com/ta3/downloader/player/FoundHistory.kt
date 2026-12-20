package com.ta3.downloader.player

import android.content.Context
import com.ta3.downloader.Episode
import com.ta3.downloader.FoundVideo
import org.json.JSONArray
import org.json.JSONObject

/**
 * Videos found in Hľadať and played: they belong to no list the app loads, so Home's "Pokračovať" needs this to show
 * and start them again. Positions themselves stay in [PlaybackPositions], under the video's address.
 */
object FoundHistory {
    private const val PREFS = "found_history"
    private const val KEY = "entries"
    /** Older entries drop off; Home only shows started ones anyway. */
    private const val MAX = 60

    fun record(context: Context, video: FoundVideo) {
        val rest = all(context).filter { it.episode.url != video.episode.url }
        val list = (listOf(video) + rest).take(MAX)
        val times = times(context) + (video.episode.url to System.currentTimeMillis())
        prefs(context).edit().putString(KEY, JSONArray(list.map { toJson(it).put("at", times[it.episode.url] ?: 0L) }).toString()).apply()
    }

    /** When each was played, ms; 0 for one kept before times were. */
    private fun times(context: Context): Map<String, Long> = try {
        val arr = JSONArray(prefs(context).getString(KEY, "[]"))
        (0 until arr.length()).map { arr.getJSONObject(it) }.associate { it.getString("url") to it.optLong("at") }
    } catch (e: Exception) { emptyMap() }

    /** [all] with the time of playing, newest first. */
    fun allWithTime(context: Context): List<Pair<FoundVideo, Long>> {
        val at = times(context)
        return all(context).map { it to (at[it.episode.url] ?: 0L) }
    }

    fun all(context: Context): List<FoundVideo> = try {
        val arr = JSONArray(prefs(context).getString(KEY, "[]"))
        (0 until arr.length()).map { arr.getJSONObject(it) }.filterNot { !it.has("short") && maybeShort(fromJson(it)) }.map(::fromJson)
    } catch (e: Exception) { emptyList() }

    /** Shorts don't belong in "Pokračovať" and aren't kept. An entry from before they were told apart counts as one by its length: they have 3 minutes at most, or none given. */
    internal fun maybeShort(v: FoundVideo) = "youtube.com/" in v.episode.url && v.episode.durationSeconds <= 180

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    // "3 months ago" is not kept: it would be wrong by the time it is shown again
    private fun toJson(v: FoundVideo) = JSONObject()
        .put("url", v.episode.url).put("title", v.episode.title).put("show", v.episode.showName)
        .put("short", v.short).put("seconds", v.episode.durationSeconds).put("thumb", v.episode.thumbnailUrl ?: "").put("channel", v.channel)

    private fun fromJson(o: JSONObject) = FoundVideo(
        Episode(
            title = o.getString("title"), date = "", url = o.getString("url"), showName = o.getString("show"),
            durationSeconds = o.optInt("seconds"), thumbnailUrl = o.optString("thumb").ifBlank { null }
        ),
        channel = o.optString("channel")
    )
}
