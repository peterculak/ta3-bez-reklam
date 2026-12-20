package com.ta3.downloader

import com.google.gson.Gson
import com.google.gson.JsonObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/** Where a channel's live address is looked up ([LiveChannel.stream]). */
internal interface LiveSource {
    /** The channel's live HLS address now. Throws when it can't be had. */
    suspend fun find(channel: LiveChannel): String
}

/** TA3: livebox's `live-source.js`, the first `src` (the second is a backup), given without the scheme. Good for 30 days. */
internal object Ta3Live : LiveSource {
    private const val URL = "https://embed.livebox.cz/ta3_v2_test/live-source.js"
    private val SRC = Regex(""""src"\s*:\s*"([^"]+)"""")

    internal fun parse(js: String): String? = SRC.find(js)?.groupValues?.get(1)?.let { if (it.startsWith("//")) "https:$it" else it }

    override suspend fun find(channel: LiveChannel): String = withContext(Dispatchers.IO) {
        parse(TvGuide.get(URL)) ?: throw java.io.IOException("No src in $URL")
    }
}

/** STVR: `live5f.json?c=<siteId>`, the HLS source of the clip (the DASH one answers 404). Good for 2 hours. */
internal object StvrLive : LiveSource {
    internal fun parse(json: String): String? {
        val sources = runCatching { Gson().fromJson(json, JsonObject::class.java).getAsJsonObject("clip").getAsJsonArray("sources") }
            .getOrNull() ?: return null
        val all = sources.mapNotNull { s ->
            val o = s.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
            val src = o.get("src")?.takeIf { it.isJsonPrimitive }?.asString?.takeIf { it.startsWith("http") } ?: return@mapNotNull null
            src to o.get("type")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
        }
        return all.firstOrNull { (src, type) -> "mpegurl" in type.lowercase() || ".m3u8" in src }?.first
    }

    override suspend fun find(channel: LiveChannel): String = withContext(Dispatchers.IO) {
        val url = "https://www.stvr.sk/json/live5f.json?c=${channel.guideId}"
        parse(TvGuide.get(url)) ?: throw java.io.IOException("No HLS source in $url")
    }
}

/**
 * Markíza's channels: the embed page `media.cms.markiza.sk/embed/<key>-live` (no Cloudflare there), the first `.m3u8` in it
 * (the ads come after it). Good for about 5 hours. AES-128 with a key ExoPlayer fetches by itself.
 */
internal object MarkizaLive : LiveSource {
    private val M3U8 = Regex("""https?:(?:\\?/){2}[^"'\s<>]+?\.m3u8[^"'\s<>]*""")

    internal fun parse(html: String): String? = M3U8.find(html)?.value?.replace("\\/", "/")

    override suspend fun find(channel: LiveChannel): String = withContext(Dispatchers.IO) {
        val url = "https://media.cms.markiza.sk/embed/${channel.guideId}-live"
        parse(TvGuide.get(url)) ?: throw java.io.IOException("No .m3u8 in $url")
    }
}

/** JOJ and JOJ24: Tivio's `tvChannel` source ([JojScraper.resolveTivioChannel]) of the stream joj.sk/program names ([JojGuide.streamOf]). */
internal object JojLive : LiveSource {
    override suspend fun find(channel: LiveChannel): String =
        JojScraper.resolveTivioChannel(withContext(Dispatchers.IO) { JojGuide.streamOf(channel.guideId) })
}

/**
 * The live addresses of [LIVE_CHANNELS]. One is kept while it is good (until a little before the expiry it carries), so opening a
 * channel again needs no lookup; [address] with `fresh` looks it up anyway, which the player does when the kept one failed.
 */
object LiveTv {
    private const val PREFIX = "live:"
    /** Not reused for a new start this close to its expiry. */
    internal const val MARGIN_MS = 5 * 60_000L
    /** How long an address with no expiry in it is reused (Tivio's session: still good after 22 min, longer not measured). */
    internal const val UNKNOWN_MS = 10 * 60_000L

    /** The player id of [channel]'s live stream. */
    fun idOf(channel: LiveChannel) = PREFIX + channel.key
    /** The channel a player id belongs to, or null when it is no live channel. */
    fun channelOf(id: String?): LiveChannel? = id?.takeIf { it.startsWith(PREFIX) }?.let { i -> LIVE_CHANNELS.find { idOf(it) == i } }

    private class Found(val url: String, val goodUntil: Long)
    private val found = ConcurrentHashMap<String, Found>()
    private val locks = ConcurrentHashMap<String, Mutex>()

    /** [channel]'s live address: the kept one while it is good, else looked up. Throws when it can't be had. */
    suspend fun address(channel: LiveChannel, fresh: Boolean = false): String =
        locks.getOrPut(channel.key) { Mutex() }.withLock {
            val now = System.currentTimeMillis()
            if (!fresh) found[channel.key]?.takeIf { now < it.goodUntil }?.let { return@withLock it.url }
            val url = channel.stream.find(channel)
            found[channel.key] = Found(url, goodUntil(url, now))
            AppLogger.i("LiveTv", "${channel.key}: ${url.take(80)}")
            url
        }

    /** Looks [channel]'s address up ahead, so it starts at once (task 8's neighbours). Never throws; true when there is one. */
    suspend fun warm(channel: LiveChannel): Boolean = runCatching { address(channel) }.isSuccess

    /** The kept address of [channel] didn't play: the next [address] looks it up. */
    fun forget(channel: LiveChannel) { found.remove(channel.key) }

    private val TA3_OR_STVR = Regex("""[?&]auth=([^&]+)""")
    private val MARKIZA = Regex("""/[A-Za-z0-9_-]+=*,(\d{9,11})/""")

    /**
     * When [url] stops working (epoch ms), from what it carries: TA3's `auth=_any_|<expiry>|<hash>`, STVR's `auth=b64:` with the
     * same inside, Markíza's `/<hash>==,<expiry>/`. Null when it says nothing (Tivio).
     */
    internal fun expiryOf(url: String): Long? {
        TA3_OR_STVR.find(url)?.groupValues?.get(1)?.let { auth ->
            val plain = if (auth.startsWith("b64:")) runCatching { String(java.util.Base64.getDecoder().decode(auth.removePrefix("b64:"))) }.getOrNull() else
                java.net.URLDecoder.decode(auth, "UTF-8")
            plain?.split('|')?.getOrNull(1)?.toLongOrNull()?.let { return it * 1000 }
        }
        return MARKIZA.find(url)?.groupValues?.get(1)?.toLongOrNull()?.let { it * 1000 }
    }

    /** Until when an address found at [foundAt] is reused for a new start. */
    internal fun goodUntil(url: String, foundAt: Long): Long = expiryOf(url)?.let { it - MARGIN_MS } ?: (foundAt + UNKNOWN_MS)

    /** How long to wait before try number [attempt] (0 = the first) of bringing a stream back: at once, then longer, at most 30 s. */
    internal fun retryDelay(attempt: Int): Long = RETRY.getOrElse(attempt) { RETRY.last() }
    private val RETRY = longArrayOf(0, 1_000, 2_000, 4_000, 8_000, 15_000, 30_000).toList()

    /**
     * No picture this long after a start (from when the address was in hand): start again (Markíza once stayed black with no
     * error). Longer after each try in a row, so a slow network still gets there.
     */
    internal const val FIRST_PICTURE_MS = 5_000L
    /** Waiting for data this long once it has played: start again. */
    internal const val STALL_MS = 10_000L

    /**
     * Whether a live stream that is meant to play should be started again. [sinceStart]: since it was started; [shown]: it has
     * shown its first picture (or, with no screen to draw on, is ready to play: then the sound is all there is); [waitingFor]: how
     * long it has been waiting for data, 0 when it isn't; [attempt]: tries in a row without a picture before this one.
     */
    internal fun needsRestart(sinceStart: Long, shown: Boolean, waitingFor: Long, attempt: Int = 0): Boolean =
        if (!shown) sinceStart >= FIRST_PICTURE_MS * (attempt.coerceIn(0, 3) + 1) else waitingFor >= STALL_MS
}
