package com.ta3.downloader

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

/** What a download started by watching is labelled with. It is deleted as the automatic ones are, but is retried like one by hand. */
internal const val SCROLL_SOURCE = "scroll"

/** Watched this long (in total, on screen and playing), an episode is downloaded. */
internal const val WATCH_LIMIT_MS = 30_000L

/** So many are downloaded by watching in one day, so that scrolling doesn't fill the phone. */
internal const val SCROLL_PER_DAY = 10

/** Stiahnuté's pill for what watching saved: not downloads, only kept ready so that playing and downloading are instant. */
internal const val CACHED_LABEL = "Predstiahnuté"

/** An episode saved by watching (see [SCROLL_SOURCE]): it is not shown as downloaded until it is kept. */
internal fun DownloadedFile?.isCached() = this?.source == SCROLL_SOURCE

/** The background downloader's and the watching's: deleted after the days set in Nastavenia, never fetched again once gone. */
internal fun isAutomatic(source: String?) = source == "auto" || source == SCROLL_SOURCE

/** Adds up the time each episode has been watched, and says once when one has been watched long enough. */
internal class WatchTally(private val limitMs: Long = WATCH_LIMIT_MS) {
    private val watched = HashMap<String, Long>()
    private val told = HashSet<String>()

    /** Adds [ms] to [key]; true the one time it reaches the limit. */
    @Synchronized
    fun add(key: String, ms: Long): Boolean {
        if (key in told) return false
        val total = (watched[key] ?: 0L) + ms
        watched[key] = total
        if (total < limitMs) return false
        told.add(key)
        watched.remove(key)
        return true
    }

    /** Lets [key] be counted again from nothing. */
    @Synchronized
    fun forget(key: String) { told.remove(key); watched.remove(key) }

    @Synchronized
    fun of(key: String) = watched[key] ?: 0L
}

/** Why an episode that has been watched is not downloaded; [NONE] when it is. */
internal enum class ScrollSkip { NONE, OFF, NOT_WIFI, LOW_SPACE, HAVE, RUNNING, FORGOTTEN, LIVE, WEEKLY, DAY_LIMIT }

/** The rules, in the order they are looked at. Nothing here reads the phone, so each is tested. */
internal fun scrollSkip(
    wanted: Boolean, unmetered: Boolean, roomy: Boolean, have: Boolean, running: Boolean, forgotten: Boolean,
    live: Boolean, weekly: Boolean, today: Int, perDay: Int = SCROLL_PER_DAY
): ScrollSkip = when {
    !wanted -> ScrollSkip.OFF
    !unmetered -> ScrollSkip.NOT_WIFI
    live -> ScrollSkip.LIVE
    weekly -> ScrollSkip.WEEKLY
    have -> ScrollSkip.HAVE
    running -> ScrollSkip.RUNNING
    forgotten -> ScrollSkip.FORGOTTEN
    !roomy -> ScrollSkip.LOW_SPACE
    today >= perDay -> ScrollSkip.DAY_LIMIT
    else -> ScrollSkip.NONE
}

/**
 * An episode that is watched for a while in a card, in the large card it rises into or in the player is downloaded once, with its
 * video, by the downloader that is there already. Only episodes that cards have named ([name]) count, so Shorts, Odporúčané and
 * search results never do.
 */
internal object ScrollDownload {
    private val tally = WatchTally()
    private val named = ConcurrentHashMap<String, Episode>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** A card shows [episode]: what the player later plays at its address counts too. */
    fun name(episode: Episode) { named[episode.url] = episode }

    fun episodeAt(address: String): Episode? = named[address]

    /** [episode] played [ms] more, on screen; [live] when it is a broadcast with no end. */
    fun watched(context: Context, episode: Episode, ms: Long, live: Boolean = false) {
        if (live) return
        val key = DownloadManager.recordingKey(episode.url)
        if (!tally.add(key, ms)) return
        val app = context.applicationContext
        scope.launch {
            val again = try { consider(app, episode) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
                AppLogger.e(TAG, "Not downloaded after watching: ${episode.title}: ${e.message}"); true
            }
            if (again) tally.forget(key)
        }
    }

    /**
     * A download by hand of an episode watching has saved, or is saving: it is kept as one made by hand. True when that
     * was all there was to do, so nothing is fetched.
     */
    suspend fun keep(context: Context, episode: Episode): Boolean {
        val manager = DownloadManager(context)
        if (DownloadStateTracker.activeDownloads.value[episode.url]?.source == SCROLL_SOURCE) {
            manager.keepWhenSaved(episode.url)
            DownloadStateTracker.promote(episode.url)
            return true
        }
        return keepSaved(manager, episode.url)
    }

    /** [keep] of an episode that is in the registry: the screens that list downloads read it again. */
    suspend fun keepSaved(manager: DownloadManager, episodeUrl: String): Boolean =
        manager.keepCached(episodeUrl).also { if (it) changed.tryEmit(Unit) }

    /** An episode went from saved by watching to kept: the lists of downloads are read again. */
    val changed = kotlinx.coroutines.flow.MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    /** True when it was left because of something that may change (no Wi-Fi, the switch off): watching counts again. */
    private suspend fun consider(context: Context, episode: Episode): Boolean {
        val settings = AppSettings(context)
        val manager = DownloadManager(context)
        val key = DownloadManager.recordingKey(episode.url)
        val skip = scrollSkip(
            wanted = settings.scrollDownload, unmetered = OnWifi.isThere(context, strict = true), roomy = manager.hasRoomForVideo(),
            have = if (PlayResolver.isYoutube(episode)) manager.hasVideo(episode) else manager.isDownloaded(episode),
            running = DownloadStateTracker.activeDownloads.value.keys.any { DownloadManager.recordingKey(it) == key },
            forgotten = manager.loadDeletedUrls().any { DownloadManager.recordingKey(it) == key },
            live = false, weekly = channelOf(episode.showName) === TyzdenChannel && !PlayResolver.isYoutube(episode), today = settings.scrollToday()
        )
        if (skip != ScrollSkip.NONE) {
            AppLogger.d(TAG, "Watched, not downloaded ($skip): ${episode.title}")
            return skip == ScrollSkip.OFF || skip == ScrollSkip.NOT_WIFI
        }
        settings.scrollCounted()
        AppLogger.i(TAG, "Watched for a while, downloads: ${episode.title}")
        DownloadEpisodeWorker.start(context, episode, source = SCROLL_SOURCE)
        return false
    }

    private const val TAG = "ScrollDownload"
}
