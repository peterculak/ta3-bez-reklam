package com.ta3.downloader

/** Finds a URL that an external video/audio player can stream directly for an episode of any tab. */
object PlayResolver {
    /** Whether [episode] is a YouTube video (JOJ24's episodes sit among the YouTube channels but are its own files). */
    fun isYoutube(episode: Episode): Boolean = !Joj24Scraper.isJoj24Url(episode.url) && (
        episode.url.contains("youtube.com") || episode.url.contains("youtu.be") || episode.url.contains("googlevideo.com") ||
            CustomChannelManager.getAllYouTubeChannels().any { it.name == episode.showName })

    suspend fun resolve(episode: Episode): String {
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
            STVR_SHOWS.any { it.name == episode.showName } -> StvScraper.resolveM3u8(episode.url)
            TYZDEN_SHOWS.any { it.name == episode.showName } -> TyzdenScraper.resolveMp3Url(episode.url)
            episode.url.contains("joj.sk") -> JojScraper.resolvePlayableUrl(episode.url)
            else -> Scraper.resolveM3u8(episode.url)
        }
    }
}
