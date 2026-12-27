package com.ta3.downloader

import android.content.Context
import kotlinx.coroutines.CancellationException
import java.util.concurrent.ConcurrentHashMap

/**
 * A large picture for a programme's page: the guide's own, else the show's from its archive, else the film's or series' from TMDB (the
 * guides give none for most foreign ones). Null: there is none anywhere (news, weather, lotteries), and the page has the channel's logo.
 */
object ProgrammePictures {
    /** Markíza's guide gives pictures 200 px high; the same address has them larger. */
    private val SMALL = Regex("""/rx\d+/""")
    internal fun large(address: String): String = address.replace(SMALL, "/rx720/")

    private class Found(val picture: String?)
    private val found = ConcurrentHashMap<String, Found>()
    private fun keyOf(channel: LiveChannel, p: Programme) = "${channel.key}:${p.title}"

    /** What is known without asking anyone. [archive]: pictures of shows by their name in the app ([UiState.showPictures]). */
    fun known(channel: LiveChannel, p: Programme, archive: Map<String, String>): String? =
        p.picture?.let(::large) ?: ofShow(channel, p.title, archive) ?: found[keyOf(channel, p)]?.picture

    /** Whether [known] is all there is to it. */
    fun settled(channel: LiveChannel, p: Programme, archive: Map<String, String>) = known(channel, p, archive) != null || found[keyOf(channel, p)] != null

    internal fun ofShow(channel: LiveChannel, title: String, archive: Map<String, String>): String? {
        val name = TvSubscriptions.bare(title)
        return archive.entries.firstOrNull { it.key.startsWith("${channel.key}:") && TvSubscriptions.bare(it.key.substringAfter(':')) == name }?.value
    }

    /** Looks for one where [known] has none. */
    suspend fun find(context: Context, channel: LiveChannel, p: Programme): String? {
        found[keyOf(channel, p)]?.let { return it.picture }
        val name = TvSubscriptions.bare(p.title)
        if (channel.key == Ta3Channel.key) Ta3ArchiveCache.load(context)?.shows?.firstOrNull { it.posterUrl != null && TvSubscriptions.bare(it.title) == name }
            ?.let { found[keyOf(channel, p)] = Found(it.posterUrl); return it.posterUrl }
        if (channel.key.startsWith("joj")) JojShows.all().firstOrNull { it.posterUrl != null && TvSubscriptions.bare(it.title) == name }
            ?.let { found[keyOf(channel, p)] = Found(it.posterUrl); return it.posterUrl }
        if (!TmdbApi.isConfigured) return null
        return try {
            best(TmdbApi.search(queryOf(p.title), 1).items, p)?.heroUrl.also { found[keyOf(channel, p)] = Found(it) }
        } catch (e: CancellationException) { throw e } catch (e: Exception) { AppLogger.w("ProgrammePictures", "${p.title}: ${e.message}"); null }
    }

    private val SERIES = Regex("""\s+[IVX]+\.?\s*(\(\d+\))?\s*$""")
    private val PART = Regex("""\s*\(\d+\)\s*$""")
    /** "Dva a pol chlapa X." is looked for without the number of its series. */
    internal fun queryOf(title: String) = title.replace(SERIES, "").replace(PART, "").trim().ifEmpty { title }

    /** The one of [items] with the very name of [p]: of several a series for what is short or numbered, else a film. Never a near miss. */
    internal fun best(items: List<TmdbItem>, p: Programme): TmdbItem? {
        val name = TvSubscriptions.bare(p.title)
        val series = queryOf(p.title) != p.title.trim() || p.end - p.start < 70 * 60_000L
        val same = items.filter { it.backdropPath != null && (TvSubscriptions.bare(it.title) == name || TvSubscriptions.bare(it.originalTitle) == name) }
        return same.firstOrNull { it.isTv == series } ?: same.firstOrNull()
    }
}
