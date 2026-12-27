package com.ta3.downloader.ui

import com.ta3.downloader.Episode
import com.ta3.downloader.FoundVideo

/** One place in Home's "Všetko". */
internal sealed interface HomeItem {
    /** The channels' newest and what is downloaded, by time. */
    data class Newest(val episode: Episode) : HomeItem
    /** What YouTube recommends; [last]: near the end of what is read, the next page is needed. */
    data class Tip(val video: FoundVideo, val last: Boolean) : HomeItem
    data class Shorts(val key: String, val shorts: List<FoundVideo>) : HomeItem
}

/** After so many of the newest comes one of YouTube's. */
private const val TIP_EVERY = 2
/** The first row of Shorts comes after so many cards, the next ones after so many more. */
private const val SHORTS_AFTER = 3
private const val SHORTS_EVERY = 12
/** So many tips before the last one the next page is asked for. */
private const val TIPS_AHEAD = 4

/**
 * [newest] with YouTube's home [feed] among them: its videos ([tips]) and its rows of Shorts ([shorts]). The newest keep their order and
 * come first; when there are no more of them, the rest of the feed goes on. A next page of the feed changes nothing before its place.
 */
internal fun mixed(newest: List<Episode>, feed: List<FoundVideo>, tips: Boolean, shorts: Boolean): List<HomeItem> {
    val there = newest.mapTo(HashSet()) { it.url }
    val videos = if (tips) feed.filter { !it.short && there.add(it.episode.url) } else emptyList()
    val rows = if (shorts) feed.filter { it.shorts.isNotEmpty() } else emptyList()
    val out = ArrayList<HomeItem>(newest.size + videos.size + rows.size)
    var tip = 0; var row = 0; var cards = 0
    fun card(item: HomeItem) {
        out += item
        cards++
        if (cards >= SHORTS_AFTER && (cards - SHORTS_AFTER) % SHORTS_EVERY == 0) rows.getOrNull(row++)?.let { out += HomeItem.Shorts(it.episode.url, it.shorts) }
    }
    fun tip() { videos.getOrNull(tip)?.let { card(HomeItem.Tip(it, last = tip >= videos.size - TIPS_AHEAD)); tip++ } }
    newest.forEachIndexed { i, e -> card(HomeItem.Newest(e)); if ((i + 1) % TIP_EVERY == 0) tip() }
    while (tip < videos.size) tip()
    return out
}
