package com.ta3.downloader

/**
 * A TV channel of the Naživo page, in the page's order. Built from the channel lists the app already has (TA3, [STVR_CHANNELS],
 * [MARKIZA_CHANNELS]) plus JOJ's two, so a channel added there turns up here; [guideId] is what its programme source calls it,
 * and [stream] where its live address is looked up ([LiveTv]).
 */
class LiveChannel internal constructor(
    /** Its name on the phone: the show channel's key, `ta3`, `joj`, `joj24`. */
    val key: String,
    val label: String,
    /** A drawable resource id. */
    val logo: Any?,
    internal val guide: GuideSource,
    internal val guideId: String,
    internal val stream: LiveSource
)

val LIVE_CHANNELS: List<LiveChannel> =
    listOf(LiveChannel("ta3", Ta3Channel.label, Ta3Channel.logo, Ta3Guide, "ta3", Ta3Live)) +
        STVR_CHANNELS.map { LiveChannel(it.key, it.label, it.logo, StvrGuide, it.siteId, StvrLive) } +
        MARKIZA_CHANNELS.map { LiveChannel(it.key, it.label, it.logo, MarkizaGuide, it.key, MarkizaLive) } +
        listOf(
            LiveChannel("joj", "JOJ", R.drawable.logo_joj, JojGuide, "JOJ", JojLive),
            LiveChannel("joj24", "JOJ24", R.drawable.logo_joj24, JojGuide, "JOJ24", JojLive)
        )

/** The live channel of a channel page in Kanály ([Tab]), or null where that page is no TV channel (YouTube, Prehraj.to). */
fun liveChannelOf(tab: Tab): LiveChannel? {
    val key = when (tab) {
        Tab.TA3_ARCHIVE -> Ta3Channel.key
        Tab.JOJ -> "joj"
        Tab.JOJ24 -> "joj24"
        else -> channelAt(tab)?.key
    }
    return LIVE_CHANNELS.find { it.key == key }
}
