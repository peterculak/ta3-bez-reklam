package com.ta3.downloader.player

import com.ta3.downloader.AppLogger
import com.ta3.downloader.Hls
import com.ta3.downloader.Pieces
import com.ta3.downloader.YouTubeScraper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import java.io.File
import java.io.IOException

/**
 * A stream for a TV that plays only the old kind of HLS (Samsung over DLNA): JOJ's and YouTube's come as fragmented MP4 with the
 * sound apart, and the TV stands still at it. Each piece is packed anew as MPEG-TS, picture and sound together, when the TV asks for it.
 * Nothing is encoded again, so it is the original picture, always the largest one.
 */
internal class Repack private constructor(private val dir: File, private val source: Source) {
    /** Where the pieces come from. */
    internal interface Source {
        val hasSound: Boolean
        /** The pieces there are now, of the picture and of the sound. */
        suspend fun list(): Pair<Listing, Listing?>
        suspend fun bytes(url: String, range: String?): ByteArray
    }

    /** [range]: the bytes of [url] it is, all when null. [head], [headRange]: what stands before it to be readable. [start]: in seconds, on the clock both lists share. */
    internal class Part(val number: Long, val url: String, val head: String?, val start: Double, val length: Double, val cut: Boolean, val range: String? = null, val headRange: String? = null)
    internal class Listing(val parts: List<Part>, val ended: Boolean)

    private val pictures = sortedMapOf<Long, Part>()
    private val sounds = sortedMapOf<Long, Part>()
    private val heads = java.util.concurrent.ConcurrentHashMap<String, ByteArray>()
    private val made = linkedMapOf<Long, File>()
    private var ended = false
    private var readAt = 0L

    private fun read() {
        if (ended || System.currentTimeMillis() - readAt < REREAD_MS) return
        val (p, s) = runBlocking(Dispatchers.IO) { source.list() }
        readAt = System.currentTimeMillis()
        ended = p.ended
        for ((all, new) in listOf(pictures to p, sounds to s)) {
            new?.parts?.forEach { all[it.number] = it }
            // live goes on for hours
            if (!ended) while (all.size > KEPT_PARTS) all.remove(all.firstKey())
        }
        newest = p.parts.map { it.number }
    }
    private var newest = listOf<Long>()

    /** The list for the TV; [nameOf] a piece's address. */
    @Synchronized
    fun playlist(nameOf: (Long) -> String): String {
        read()
        return playlistOf(newest.mapNotNull(pictures::get), if (source.hasSound) sounds.values.toList() else null, ended, nameOf)
    }

    /** Piece [number] as the TV takes it. */
    fun piece(number: Long): File? {
        val (part, with) = synchronized(this) {
            made[number]?.takeIf { it.exists() }?.let { return it }
            if (number !in pictures) read()
            val part = pictures[number] ?: return null
            part to soundsFor(part, sounds.values, last = ended && number == pictures.lastKey())
        }
        val out = File(dir, "${System.nanoTime()}_$number.ts")
        val raw = File(dir, "${out.name}.v")
        val rawSound = File(dir, "${out.name}.a")
        try {
            runBlocking(Dispatchers.IO) {
                coroutineScope { listOf(raw to listOf(part), rawSound to with).map { (f, parts) -> async { if (parts.isNotEmpty()) fetch(parts, f) } }.awaitAll() }
            }
            // each keeps its own clock, moved on alike, so that none starts below nought; the pieces follow on from each other
            val session = com.arthenica.ffmpegkit.FFmpegKit.execute(
                "-y -copyts -i \"$raw\" ${if (with.isNotEmpty()) "-copyts -i \"$rawSound\" -map 0:v:0 -map 1:a:0" else "-map 0:v:0 -map 0:a:0?"} " +
                    "-c copy -output_ts_offset 10 -muxdelay 0 -muxpreload 0 -f mpegts \"$out\""
            )
            if (!com.arthenica.ffmpegkit.ReturnCode.isSuccess(session.returnCode)) throw IOException("ffmpeg ${session.returnCode}: ${session.allLogsAsString?.takeLast(200)}")
        } catch (e: Exception) {
            out.delete()
            AppLogger.w("Repack", "Piece $number: ${e.message}")
            throw e
        } finally { raw.delete(); rawSound.delete() }
        synchronized(this) {
            made[number] = out
            while (made.size > KEPT_FILES) made.remove(made.keys.first())?.delete()
        }
        return out
    }

    private suspend fun fetch(parts: List<Part>, into: File) = into.outputStream().use { o ->
        parts.first().head?.let { h -> o.write(heads[h] ?: source.bytes(h, parts.first().headRange).also { b -> heads[h] = b }) }
        parts.forEach { o.write(source.bytes(it.url, it.range)) }
    }

    fun close() { dir.deleteRecursively() }

    companion object {
        private const val REREAD_MS = 900L
        private const val KEPT_PARTS = 60
        private const val KEPT_FILES = 4

        /** The stream at [url] packed anew, or null when the TV can take it as it is, or it can't be done (encrypted). */
        suspend fun of(url: String, http: OkHttpClient, cache: File): Repack? {
            val (base, text) = Pieces.text(url, http)
            val best = Hls.pick(Hls.variants(text, base), 2160)
            val list = if (best == null) text else Pieces.text(best.url, http).second
            if (best?.audioUrl == null && "#EXT-X-MAP" !in list) return null
            if (partsOf(list, base) == null) return null
            AppLogger.i("Repack", "Packing ${best?.height ?: "?"}p anew for the TV")
            return Repack(folder(cache), HlsLists(best?.url ?: url, best?.audioUrl, http))
        }

        /** The YouTube video at [url] in its largest picture; [tracks]: looked up already. Throws when it can't be had. */
        suspend fun ofYoutube(url: String, tracks: YouTubeScraper.TvTracks, http: OkHttpClient, cache: File): Repack {
            val source = YoutubeTracks(url, tracks, http).also { it.list() }
            AppLogger.i("Repack", "Packing YouTube's ${tracks.pictures.first().height}p anew for the TV")
            return Repack(folder(cache), source)
        }

        private fun folder(cache: File) = File(cache, "tv-pieces/${System.nanoTime()}").also { it.mkdirs() }

        /** The pieces an MP4's index ("sidx") names; [from]: where in the file what follows the index begins. */
        internal fun partsOf(index: ByteArray, from: Long, url: String, header: String): Listing {
            val b = java.nio.ByteBuffer.wrap(index)
            b.position(4)
            if (b.int != 0x73696478) throw IOException("No index")
            val version = b.int ushr 24
            b.int // which track
            val scale = b.int.toDouble()
            var clock: Double
            var at = from
            if (version == 0) { clock = (b.int.toLong() and 0xffffffffL) / scale; at += b.int.toLong() and 0xffffffffL } else { clock = b.long / scale; at += b.long }
            b.short
            return Listing(List(b.short.toInt() and 0xffff) { i ->
                val size = b.int and 0x7fffffff
                val length = (b.int.toLong() and 0xffffffffL) / scale
                b.int
                Part(i.toLong(), url, url, clock, length, cut = false, range = "$at-${at + size - 1}", headRange = header).also { clock += length; at += size }
            }, ended = true)
        }

        fun clear(cache: File) { File(cache, "tv-pieces").deleteRecursively() }

        /** The pieces a list names; null when they can't be read one by one (encrypted, parts of one file). */
        internal fun partsOf(playlist: String, base: String): Listing? {
            val lines = playlist.lines().map { it.trim() }
            if (lines.any { it.startsWith("#EXT-X-KEY") && "METHOD=NONE" !in it || it.startsWith("#EXT-X-BYTERANGE") }) return null
            var number = lines.firstOrNull { it.startsWith("#EXT-X-MEDIA-SEQUENCE:") }?.substringAfter(':')?.trim()?.toLongOrNull() ?: 0L
            var head: String? = null
            var clock = 0.0
            var length = 0.0
            var cut = false
            val parts = mutableListOf<Part>()
            for (l in lines) when {
                l.startsWith("#EXT-X-MAP:") -> { val a = Hls.attributes(l); if (a["BYTERANGE"] != null) return null; head = a["URI"]?.let { Hls.resolve(base, it) } }
                l.startsWith("#EXT-X-PROGRAM-DATE-TIME:") -> secondsOf(l.substringAfter(':'))?.let { clock = it }
                l.startsWith("#EXTINF:") -> length = l.substringAfter(':').substringBefore(',').trim().toDoubleOrNull() ?: 0.0
                l == "#EXT-X-DISCONTINUITY" -> cut = true
                l.isNotEmpty() && !l.startsWith("#") -> { parts += Part(number++, Hls.resolve(base, l), head, clock, length, cut); clock += length; cut = false }
            }
            return if (parts.isEmpty()) null else Listing(parts, "#EXT-X-ENDLIST" in lines)
        }

        private fun secondsOf(time: String): Double? = try { java.time.OffsetDateTime.parse(time.trim()).toInstant().toEpochMilli() / 1000.0 } catch (e: java.time.DateTimeException) { null }

        /** The sound that goes with [part]: what begins during it, so each piece of sound is sent once. The [last] one gets the rest. */
        internal fun soundsFor(part: Part, sounds: Collection<Part>, last: Boolean): List<Part> =
            sounds.filter { it.start >= part.start - SLACK && (last || it.start < part.start + part.length - SLACK) }
        /** Lengths are rounded in the lists. */
        private const val SLACK = 0.001

        /** [parts] whose sound is out already, as a list of MPEG-TS pieces. */
        internal fun playlistOf(parts: List<Part>, sounds: List<Part>?, ended: Boolean, nameOf: (Long) -> String): String {
            val soundEnd = sounds?.lastOrNull()?.let { it.start + it.length }
            val ready = if (ended || soundEnd == null) parts else parts.filter { it.start + it.length <= soundEnd }
            return buildString {
                append("#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:${parts.maxOfOrNull { kotlin.math.ceil(it.length).toInt() } ?: 1}\n")
                append("#EXT-X-MEDIA-SEQUENCE:${ready.firstOrNull()?.number ?: 0}\n")
                if (ended) append("#EXT-X-PLAYLIST-TYPE:VOD\n")
                ready.forEach { if (it.cut) append("#EXT-X-DISCONTINUITY\n"); append("#EXTINF:${it.length},\n${nameOf(it.number)}\n") }
                if (ended) append("#EXT-X-ENDLIST\n")
            }
        }
    }
}

private fun bytesAt(url: String, range: String?, http: OkHttpClient, headers: Map<String, String> = emptyMap()): Pair<Int, ByteArray> =
    http.newCall(okhttp3.Request.Builder().url(url).apply { headers.forEach { (k, v) -> header(k, v) }; if (range != null) header("Range", "bytes=$range") }.build())
        .execute().use { it.code to (if (it.isSuccessful) it.body?.bytes() ?: ByteArray(0) else ByteArray(0)) }

/** The two lists of an HLS stream, read again while it is on air. */
private class HlsLists(private val picture: String, private val sound: String?, private val http: OkHttpClient) : Repack.Source {
    override val hasSound = sound != null
    override suspend fun list() = coroutineScope {
        val (p, s) = listOf(picture, sound).map { u -> async(Dispatchers.IO) { u?.let { Pieces.text(it, http).let { (base, text) -> Repack.partsOf(text, base) } } } }.awaitAll()
        (p ?: throw IOException("No pieces in $picture")) to s
    }
    override suspend fun bytes(url: String, range: String?): ByteArray =
        bytesAt(url, range, http).let { (code, b) -> if (code / 100 == 2) b else throw IOException("HTTP $code") }
}

/** A YouTube video's picture and sound, whose files say themselves where each piece is. An address refused is looked up anew. */
private class YoutubeTracks(private val video: String, @Volatile private var tracks: YouTubeScraper.TvTracks, private val http: OkHttpClient) : Repack.Source {
    private val height = tracks.pictures.first().height
    private val index = tracks.pictures.first().index
    private val turn = kotlinx.coroutines.sync.Mutex()
    private var listed: Pair<Repack.Listing, Repack.Listing?>? = null

    override val hasSound = true
    private fun track(name: String) = if (name == SOUND) tracks.sound else
        tracks.pictures.firstOrNull { it.height == height && it.index == index } ?: throw IOException("The picture changed")

    override suspend fun list() = listed ?: coroutineScope {
        val (p, s) = listOf(PICTURE, SOUND).map { n -> async(Dispatchers.IO) {
            val t = track(n)
            Repack.partsOf(bytes(n, t.index), t.index.substringAfter('-').toLong() + 1, n, t.header)
        } }.awaitAll()
        (p to s).also { listed = it }
    }

    override suspend fun bytes(url: String, range: String?): ByteArray {
        var code = 0
        repeat(TRIES) {
            val address = track(url).url
            val got = bytesAt(address, range, http, HEADERS)
            if (got.first / 100 == 2) return got.second
            code = got.first
            if (code != 403 && code != 410) throw IOException("YouTube said $code")
            turn.lock()
            try {
                if (track(url).url == address) {
                    AppLogger.w("Repack", "YouTube said $code, looking the video up again")
                    tracks = YouTubeScraper.resolveTvTracks(video)
                }
            } finally { turn.unlock() }
        }
        throw IOException("YouTube said $code")
    }

    private companion object {
        const val PICTURE = "picture"
        const val SOUND = "sound"
        const val TRIES = 4
        val HEADERS = mapOf(
            "User-Agent" to "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36",
            "Referer" to "https://www.youtube.com/"
        )
    }
}
