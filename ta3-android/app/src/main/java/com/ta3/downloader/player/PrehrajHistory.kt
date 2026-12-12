package com.ta3.downloader.player

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * Prehraj.to films and series played in the app, with what it takes to start them again from Home's "Pokračovať":
 * Prehraj.to's stream links expire, so each entry keeps the file's page (and a series its season) to look up anew.
 * Positions themselves stay in [PlaybackPositions], under the same ids the player uses.
 */
object PrehrajHistory {
    /**
     * A film ([seriesId] null; its player id is [pageUrl]) or a series ([episodes] = the season played, in order;
     * [pageUrl] = the file picked for episode [pickedCode]).
     */
    data class Entry(
        val title: String,
        val artworkUrl: String?,
        val pageUrl: String,
        val seriesId: Int? = null,
        val episodes: List<Playback.SeriesEpisode> = emptyList(),
        val pickedCode: String? = null,
        /** Tall poster, for Home's "Pokračovať" cards (older entries have none: [artworkUrl] stands in). */
        val posterUrl: String? = null,
        /** The film or series on TMDB, to open its page again (older entries have none: they play straight away). */
        val item: com.ta3.downloader.TmdbItem? = null,
    ) {
        val key get() = seriesId?.let { "series:$it" } ?: pageUrl
        /** Player ids of this entry: the film's, or each episode's in the season. */
        val ids get() = if (seriesId == null) listOf(pageUrl) else episodes.map { Playback.seriesKey(seriesId, it) }
    }

    private const val PREFS = "prehraj_history"
    private const val KEY = "entries"
    /** Older entries drop off; Home only shows started ones anyway. */
    private const val MAX = 40

    fun record(context: Context, entry: Entry) {
        val rest = all(context).filter { it.key != entry.key }
        val list = (listOf(entry) + rest).take(MAX)
        prefs(context).edit().putString(KEY, JSONArray(list.map(::toJson)).toString()).apply()
    }

    fun all(context: Context): List<Entry> = try {
        val arr = JSONArray(prefs(context).getString(KEY, "[]"))
        (0 until arr.length()).map { fromJson(arr.getJSONObject(it)) }
    } catch (e: Exception) { emptyList() }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun toJson(e: Entry) = JSONObject().apply {
        put("title", e.title)
        put("art", e.artworkUrl ?: "")
        put("page", e.pageUrl)
        e.seriesId?.let { put("series", it) }
        e.pickedCode?.let { put("picked", it) }
        e.posterUrl?.let { put("poster", it) }
        e.item?.let { i ->
            put("tmdb", JSONObject().put("id", i.id).put("type", i.mediaType).put("title", i.title)
                .put("original", i.originalTitle).put("year", i.year).put("poster", i.posterPath ?: "")
                .put("backdrop", i.backdropPath ?: "").put("overview", i.overview).put("rating", i.rating))
        }
        put("eps", JSONArray(e.episodes.map { ep ->
            JSONObject().put("s", ep.season).put("e", ep.episode).put("n", ep.name).put("q", JSONArray(ep.queries)).put("m", ep.minutes)
        }))
    }

    private fun fromJson(o: JSONObject): Entry {
        val eps = o.optJSONArray("eps") ?: JSONArray()
        return Entry(
            title = o.getString("title"),
            artworkUrl = o.optString("art").ifBlank { null },
            pageUrl = o.getString("page"),
            seriesId = if (o.has("series")) o.getInt("series") else null,
            pickedCode = o.optString("picked").ifBlank { null },
            posterUrl = o.optString("poster").ifBlank { null },
            item = o.optJSONObject("tmdb")?.let { t ->
                com.ta3.downloader.TmdbItem(
                    id = t.getInt("id"), mediaType = t.getString("type"), title = t.getString("title"),
                    originalTitle = t.optString("original"), year = t.optString("year"),
                    posterPath = t.optString("poster").ifBlank { null }, backdropPath = t.optString("backdrop").ifBlank { null },
                    overview = t.optString("overview"), rating = t.optDouble("rating", 0.0)
                )
            },
            episodes = (0 until eps.length()).map { i ->
                val ep = eps.getJSONObject(i)
                val q = ep.getJSONArray("q")
                Playback.SeriesEpisode(ep.getInt("s"), ep.getInt("e"), ep.getString("n"), (0 until q.length()).map { q.getString(it) }, ep.optInt("m"))
            }
        )
    }
}
