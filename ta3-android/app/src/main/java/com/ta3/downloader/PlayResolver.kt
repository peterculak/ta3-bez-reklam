package com.ta3.downloader

/** Finds a URL that an external video/audio player can stream directly for an episode of any tab. */
object PlayResolver {
    /** Whether [episode] is a YouTube video (JOJ24's episodes sit among the YouTube channels but are its own files). */
    fun isYoutube(episode: Episode): Boolean = !Joj24Scraper.isJoj24Url(episode.url) && (
        episode.url.contains("youtube.com") || episode.url.contains("youtu.be") || episode.url.contains("googlevideo.com") ||
            CustomChannelManager.known().any { it.name == episode.showName })

    /** Whether a download of it can have a picture; Prehraj.to's films are whole files anyway, on any network. */
    fun hasPicture(episode: Episode): Boolean = (isYoutube(episode) || channelOf(episode.showName)?.soundOnly != true) &&
        !com.ta3.downloader.player.Playback.isFilmKey(episode.url) && !com.ta3.downloader.player.Playback.isSeriesKey(episode.url)

    private class Found(val address: String, val at: Long)
    private val found = java.util.concurrent.ConcurrentHashMap<String, Found>()
    private val asking = java.util.concurrent.ConcurrentHashMap<String, kotlinx.coroutines.sync.Mutex>()
    /** Addresses of streams stop working after hours; one this old is looked up again. */
    private const val GOOD_MS = 30 * 60_000L

    /** [resolve] for what plays by itself: several places on a page want the same episode, and it is looked up once. */
    suspend fun resolveShared(episode: Episode): String = asking.getOrPut(episode.url) { kotlinx.coroutines.sync.Mutex() }.let { m ->
        m.lock()
        try {
            found[episode.url]?.takeIf { System.currentTimeMillis() - it.at < GOOD_MS }?.address
                ?: System.currentTimeMillis().let { at -> resolve(episode).also { found[episode.url] = Found(it, at) } }
        } finally { m.unlock() }
    }

    /** Its address didn't play. */
    fun forget(episode: Episode) { found.remove(episode.url) }

    /** The stream of an episode of a [ShowChannel] or of JOJ archív, to play or to download. */
    suspend fun resolveShow(episode: Episode): String =
        channelOf(episode.showName)?.resolve(episode.url)
            ?: if (episode.url.contains("joj.sk")) JojScraper.resolvePlayableUrl(episode.url) else Ta3Channel.resolve(episode.url)

    suspend fun resolve(episode: Episode): String {
        LiveTv.channelOf(episode.url)?.let { return LiveTv.address(it) }
        return when {
            // a Prehraj.to series episode queued after the one picked: its search queries ride along in directUrl
            com.ta3.downloader.player.Playback.isSeriesKey(episode.url) -> PrehrajScraper.resolveEpisode(
                episode.directUrl.orEmpty().lines().filter { it.isNotBlank() },
                com.ta3.downloader.player.Playback.codeOf(episode.url),
                episode.durationSeconds / 60
            )
            // a Prehraj.to film: its files ride along, best first
            com.ta3.downloader.player.Playback.isFilmKey(episode.url) -> PrehrajScraper.resolveFirst(
                episode.directUrl.orEmpty().lines().filter { it.isNotBlank() }.ifEmpty { listOf(episode.url) }
            )
            // joj24.noviny.sk episodes already carry a plain MP4 link (not a YouTube video despite living in that list)
            episode.directUrl != null && Joj24Scraper.isJoj24Url(episode.url) -> Joj24Scraper.resolvePlayUrl(episode.directUrl)
            // a JOJ24 episode known by its address only (a download's): its article names the video
            Joj24Scraper.isJoj24Url(episode.url) -> Joj24Scraper.resolvePlayUrl(Joj24Scraper.videoOf(episode.url, episode.showName))
            isYoutube(episode) -> YouTubeScraper.resolvePlayableUrl(episode.url)
            else -> resolveShow(episode)
        }
    }

    /**
     * The web page of [episode], to share: it opens in its site's app or in a browser, and doesn't run out as the stream's address
     * does. Null when it has none (a recording).
     */
    suspend fun pageOf(episode: Episode): String? = when {
        com.ta3.downloader.player.Playback.isSeriesKey(episode.url) -> PrehrajScraper.episodePages(
            episode.directUrl.orEmpty().lines().filter { it.isNotBlank() },
            com.ta3.downloader.player.Playback.codeOf(episode.url),
            episode.durationSeconds / 60
        ).firstOrNull()
        episode.url.startsWith("http") -> episode.url
        else -> null
    }
}
