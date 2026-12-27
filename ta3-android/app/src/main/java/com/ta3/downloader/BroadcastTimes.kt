package com.ta3.downloader

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.time.LocalDate
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Broadcast times ("HH:MM", Slovak time) that a source's episode list doesn't give and that have to be read from each
 * episode's own page. Answers are kept on the phone, so a page is asked once. A time is never guessed: an episode
 * whose page has none for its date stays without.
 */
object BroadcastTimes {
    private const val PREFS = "broadcast_times"

    /** Pages about single episodes (times and pictures) are read at most this many at a time, whoever asks. */
    val pages = Semaphore(4)

    /** Episodes whose page had no time, asked by this process; kept for good only once they are [SETTLED_DAYS] old. */
    private val without = ConcurrentHashMap.newKeySet<String>()
    private const val SETTLED_DAYS = 2L

    /** So that a list, a download and the pass over old downloads never ask for the same episode at once. */
    private val asking = ConcurrentHashMap<String, Mutex>()

    /**
     * How an episode's page is asked for its time: "" when the page has none for the episode's date; throws when the
     * page can't be read. Null for sources whose lists give the time, or that have none. YouTube answers with the day
     * too ("2026-12-11 12:54"): the day in its lists comes from "3 days ago" and can be another one from list to list.
     */
    private fun sourceOf(episodeUrl: String): (suspend (Episode) -> String)? = when {
        YouTubeScraper.isVideoUrl(episodeUrl) -> YouTubeScraper::fetchUploaded
        else -> AUTO_CHANNELS.find { it.tellsTime(episodeUrl) }?.let { it::timeOf }
    }

    /**
     * An episode's page for its time; null when it was taken down, so there is nothing to ask again. A download waits
     * for it, so it gets less time than [client]'s other pages.
     */
    internal suspend fun page(client: OkHttpClient, url: String, userAgent: String?): String? = withContext(Dispatchers.IO) {
        val req = Request.Builder().url(url).apply { if (userAgent != null) header("User-Agent", userAgent) }.build()
        client.newBuilder().callTimeout(10, TimeUnit.SECONDS).build().newCall(req).execute().use { resp ->
            if (resp.code == 404 || resp.code == 410) return@use null
            if (!resp.isSuccessful) throw Exception("HTTP ${resp.code}")
            resp.body?.string() ?: ""
        }
    }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** The answer already there: a time, "" for none on the episode's date, or null when its page wasn't asked yet. */
    private fun answer(context: Context, episode: Episode): String? =
        prefs(context).getString(episode.url, null)?.let { timeOn(it, episode.date) } ?: "".takeIf { episode.url in without }

    /** The time in a kept answer, "" when the answer names another day than [date]. */
    internal fun timeOn(answer: String, date: String): String =
        if (' ' !in answer) answer else if (answer.substringBefore(' ') == date) answer.substringAfter(' ') else ""

    @Volatile private var app: Context? = null
    fun init(context: Context) { app = context.applicationContext }

    private val _noted = MutableStateFlow(0)
    /** Changes whenever a video that was looked up for its streams told its time. */
    val noted: StateFlow<Int> = _noted.asStateFlow()

    /** Keeps the day and time ("2026-12-11 12:54") that came along with something else asked about [url]. */
    internal fun note(url: String, uploaded: String) {
        val prefs = prefs(app ?: return)
        if (prefs.getString(url, null) == uploaded) return
        prefs.edit().putString(url, uploaded).apply()
        _noted.update { it + 1 }
    }

    /** The day and time a video is known to have come out, whichever day its list says; null when it isn't known. */
    fun moment(context: Context, url: String): Pair<String, String>? =
        prefs(context).getString(url, null)?.takeIf { ' ' in it }?.let { it.substringBefore(' ') to it.substringAfter(' ') }

    /** The time already known for the episode [url] of [date], or "". */
    fun knownTime(url: String, date: String): String =
        app?.let { answer(it, Episode(title = "", date = date, url = url, showName = "")) } ?: ""

    /** Whether [episode]'s page is still to be asked. */
    fun isMissing(context: Context, episode: Episode): Boolean =
        episode.time.isBlank() && episode.date.isNotBlank() && sourceOf(episode.url) != null && answer(context, episode) == null

    /** [episodes] with the times already known; asks nothing. */
    fun known(context: Context, episodes: List<Episode>): List<Episode> = episodes.map { e ->
        if (e.time.isNotBlank()) e else answer(context, e)?.takeIf { it.isNotEmpty() }?.let { e.copy(time = it) } ?: e
    }

    /** [episodes] with their times, asking the pages of those not known yet. One that can't be read stays without. */
    suspend fun fill(context: Context, episodes: List<Episode>): List<Episode> = withContext(Dispatchers.IO) {
        coroutineScope { episodes.filter { isMissing(context, it) }.map { async { ask(context, it) } }.awaitAll() }
        known(context, episodes)
    }

    /** Asks [episode]'s page unless its answer is there by now; false when the page couldn't be read. */
    suspend fun ask(context: Context, episode: Episode): Boolean = withContext(Dispatchers.IO) {
        val source = sourceOf(episode.url) ?: return@withContext true
        asking.computeIfAbsent(episode.url) { Mutex() }.withLock {
            if (answer(context, episode) != null) return@withLock true
            try {
                val time = pages.withPermit { source(episode) }
                if (time.isEmpty()) without.add(episode.url)
                // a page without a time may still get one while the episode is new
                if (time.isNotEmpty() || isSettled(episode.date)) prefs(context).edit().putString(episode.url, time).apply()
                true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLogger.w("BroadcastTimes", "No time for ${episode.url}: ${e.message}")
                false
            }
        }
    }

    private fun isSettled(date: String): Boolean =
        runCatching { LocalDate.parse(date).isBefore(LocalDate.now().minusDays(SETTLED_DAYS)) }.getOrDefault(false)
}
