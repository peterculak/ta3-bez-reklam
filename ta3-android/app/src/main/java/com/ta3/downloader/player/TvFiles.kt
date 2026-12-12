package com.ta3.downloader.player

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.ta3.downloader.AppLogger
import com.ta3.downloader.DownloadManager
import com.ta3.downloader.YouTubeScraper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import java.io.File
import java.io.OutputStream
import java.io.RandomAccessFile
import java.net.Inet4Address
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.concurrent.thread

/**
 * Hands the TV what it can't get by itself over the Wi-Fi, while casting only: files on the phone, and YouTube videos
 * passed on piece by piece as the TV asks for them. An address holds a random code, so nothing else on the network
 * finds it, and nothing but what is shared here can be had.
 */
internal class TvFiles(private val context: Context) {
    private var server: ServerSocket? = null
    private class Shared(val file: File? = null, val text: String? = null, val track: Track? = null)
    /** A track of a YouTube video; its address runs out after some hours and is then looked up anew. */
    private class Track(val video: String, @Volatile var url: String, val mime: String, val pick: (YouTubeScraper.TvTracks) -> YouTubeScraper.TvTrack?)
    private val shared = ConcurrentHashMap<String, Shared>()
    /** The codes of each thing shared, oldest first: the one before the latest stays, the TV may still be at it. */
    private val given = ArrayDeque<List<String>>()
    private val http = okhttp3.OkHttpClient.Builder().readTimeout(20, java.util.concurrent.TimeUnit.SECONDS).build()

    /** The address the TV gets [file] at. */
    @Synchronized
    fun share(file: File): String {
        val base = base()
        val code = shared.entries.firstOrNull { it.value.file == file }?.key ?: give(listOf(Shared(file = file))).first()
        return "$base/$code.${file.extension}"
    }

    /**
     * The address of a playlist (DASH) of a YouTube video's [tracks], which plays and skips at once: the TV asks for
     * the pieces it wants and the phone passes them on from YouTube, which turns the TV itself away.
     */
    @Synchronized
    fun share(video: String, tracks: YouTubeScraper.TvTracks): String {
        val base = base()
        val codes = give(
            tracks.pictures.map { p -> Shared(track = Track(video, p.url, "video/mp4") { t -> t.pictures.firstOrNull { it.height == p.height && it.index == p.index } }) } +
                Shared(track = Track(video, tracks.sound.url, "audio/mp4") { t -> t.sound.takeIf { it.index == tracks.sound.index } }) + Shared()
        )
        shared[codes.last()] = Shared(text = playlistOf(tracks, codes.dropLast(1).map { "$it.mp4" }))
        return "$base/${codes.last()}.mpd"
    }

    private fun base(): String {
        val ip = wifiAddress() ?: throw Exception("The phone is not on Wi-Fi")
        val running = server?.takeIf { !it.isClosed && it.inetAddress == ip } ?: start(ip)
        return "http://${ip.hostAddress}:${running.localPort}"
    }

    private fun give(things: List<Shared>): List<String> {
        val codes = things.map { t -> UUID.randomUUID().toString().also { shared[it] = t } }
        given.addLast(codes)
        while (given.size > 2) given.removeFirst().forEach(shared::remove)
        return codes
    }

    @Synchronized
    fun close() {
        try { server?.close() } catch (_: Exception) {}
        server = null
        shared.clear()
        given.clear()
    }

    /** The phone's own address on the Wi-Fi (not a VPN's, which the TV can't reach). */
    private fun wifiAddress(): InetAddress? {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        @Suppress("DEPRECATION")
        return cm.allNetworks.firstNotNullOfOrNull { n ->
            val caps = cm.getNetworkCapabilities(n) ?: return@firstNotNullOfOrNull null
            if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) null
            else cm.getLinkProperties(n)?.linkAddresses?.map { it.address }?.firstOrNull { it is Inet4Address }
        }
    }

    private fun start(ip: InetAddress): ServerSocket {
        try { server?.close() } catch (_: Exception) {}
        val s = ServerSocket(0, 16, ip)
        server = s
        thread(name = "tv-files", isDaemon = true) {
            while (!s.isClosed) {
                val client = try { s.accept() } catch (e: Exception) { break }
                thread(name = "tv-file", isDaemon = true) {
                    // the TV hangs up whenever it has enough or moves elsewhere
                    try { client.use { answer(it) } } catch (_: Exception) {}
                }
            }
        }
        return s
    }

    private fun answer(socket: Socket) {
        socket.soTimeout = 15_000
        val reader = socket.getInputStream().bufferedReader(Charsets.ISO_8859_1)
        val request = reader.readLine()?.split(" ") ?: return
        var range: String? = null
        while (true) {
            val line = reader.readLine() ?: break
            if (line.isEmpty()) break
            if (line.startsWith("Range:", ignoreCase = true)) range = line.substringAfter(':').trim()
        }
        val out = socket.getOutputStream()
        val method = request[0]
        val it = request.getOrNull(1)?.removePrefix("/")?.substringBefore('?')?.substringBeforeLast('.')?.let { shared[it] }
        val file = it?.file
        when {
            it?.text != null -> {
                val body = it.text.toByteArray()
                head(out, "200 OK", listOf("Content-Type: application/dash+xml", "Content-Length: ${body.size}"))
                if (method == "GET") out.write(body)
            }
            it?.track != null && (method == "GET" || method == "HEAD") -> pass(it.track, range, method, out)
            method == "OPTIONS" -> head(out, "204 No Content", emptyList())
            file == null || !file.exists() -> head(out, "404 Not Found", listOf("Content-Length: 0"))
            method != "GET" && method != "HEAD" -> head(out, "405 Method Not Allowed", listOf("Content-Length: 0"))
            else -> {
                val size = file.length()
                val span = rangeOf(range, size)
                if (span == null) { head(out, "416 Range Not Satisfiable", listOf("Content-Range: bytes */$size", "Content-Length: 0")); return }
                head(
                    out, if (range != null) "206 Partial Content" else "200 OK",
                    listOfNotNull(
                        "Content-Type: ${mimeOf(file)}", "Content-Length: ${span.last - span.first + 1}",
                        if (range != null) "Content-Range: bytes ${span.first}-${span.last}/$size" else null
                    )
                )
                if (method == "GET") RandomAccessFile(file, "r").use { f ->
                    f.seek(span.first)
                    val buffer = ByteArray(128 * 1024)
                    var left = span.last - span.first + 1
                    while (left > 0) {
                        val n = f.read(buffer, 0, minOf(buffer.size.toLong(), left).toInt())
                        if (n < 0) break
                        out.write(buffer, 0, n)
                        left -= n
                    }
                }
            }
        }
        out.flush()
    }

    /** Passes the bytes asked for on from YouTube as they come. */
    private fun pass(track: Track, range: String?, method: String, out: OutputStream) {
        fun ask(url: String) = http.newCall(
            okhttp3.Request.Builder().url(url).method(method, null)
                .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36")
                .header("Referer", "https://www.youtube.com/").header("Accept-Encoding", "identity")
                .apply { if (range != null) header("Range", range) }.build()
        ).execute()
        var answer = ask(track.url)
        if (answer.code == 403 || answer.code == 410) {
            AppLogger.w("TvFiles", "YouTube said ${answer.code}, looking the video up again")
            answer.close()
            track.pick(kotlinx.coroutines.runBlocking { YouTubeScraper.resolveTvTracks(track.video) })?.let { track.url = it.url }
            answer = ask(track.url)
        }
        answer.use { a ->
            if (!a.isSuccessful) AppLogger.e("TvFiles", "YouTube said ${a.code} for ${track.mime} $range")
            head(out, "${a.code} ${a.message.ifEmpty { "OK" }}", listOfNotNull(
                "Content-Type: ${track.mime}", a.header("Content-Length")?.let { "Content-Length: $it" }, a.header("Content-Range")?.let { "Content-Range: $it" }
            ))
            if (method == "GET") a.body?.byteStream()?.copyTo(out, 64 * 1024)
        }
    }

    private fun head(out: OutputStream, status: String, lines: List<String>) {
        val all = listOf("HTTP/1.1 $status") + lines + listOf(
            "Accept-Ranges: bytes", "Access-Control-Allow-Origin: *", "Access-Control-Allow-Headers: Range, Content-Type",
            "Access-Control-Expose-Headers: Content-Range, Content-Length, Accept-Ranges", "Connection: close"
        )
        out.write((all.joinToString("\r\n") + "\r\n\r\n").toByteArray(Charsets.ISO_8859_1))
    }

    companion object {
        /** A DASH playlist of [tracks], found at [names] beside it (the pictures in order, then the sound). */
        internal fun playlistOf(tracks: YouTubeScraper.TvTracks, names: List<String>): String {
            fun track(t: YouTubeScraper.TvTrack, i: Int, more: String) =
                """<Representation id="$i" codecs="${t.codec}" bandwidth="${t.bitrate.coerceAtLeast(1)}"$more>""" +
                    """<BaseURL>${names[i]}</BaseURL><SegmentBase indexRange="${t.index}"><Initialization range="${t.header}"/></SegmentBase></Representation>"""
            return """<?xml version="1.0" encoding="UTF-8"?>
<MPD xmlns="urn:mpeg:dash:schema:mpd:2011" profiles="urn:mpeg:dash:profile:isoff-on-demand:2011" type="static" mediaPresentationDuration="PT${tracks.seconds}S" minBufferTime="PT2S"><Period>
<AdaptationSet contentType="video" mimeType="video/mp4" subsegmentAlignment="true" subsegmentStartsWithSAP="1">
${tracks.pictures.mapIndexed { i, t -> track(t, i, """ width="${t.width}" height="${t.height}" frameRate="${t.fps.coerceAtLeast(1)}"""") }.joinToString("\n")}
</AdaptationSet>
<AdaptationSet contentType="audio" mimeType="audio/mp4" subsegmentAlignment="true" subsegmentStartsWithSAP="1">
${track(tracks.sound, tracks.pictures.size, "")}
</AdaptationSet>
</Period></MPD>
"""
        }

        fun mimeOf(file: File) = when (file.extension.lowercase()) {
            "mp3" -> "audio/mpeg"
            "m4a" -> "audio/mp4"
            "mkv" -> "video/x-matroska"
            else -> "video/mp4"
        }

        /** The bytes a Range header asks for of [size] ("bytes=5-", "bytes=5-9", "bytes=-5"); null when out of reach. */
        fun rangeOf(header: String?, size: Long): LongRange? {
            if (header == null) return 0 until size
            val m = Regex("""bytes=(\d*)-(\d*)""").find(header) ?: return 0 until size
            val (from, to) = m.destructured
            val span = when {
                from.isEmpty() && to.isEmpty() -> return null
                from.isEmpty() -> (size - to.toLong()).coerceAtLeast(0) until size
                else -> from.toLong()..(to.toLongOrNull() ?: (size - 1)).coerceAtMost(size - 1)
            }
            return span.takeIf { it.first < size && !it.isEmpty() }
        }
    }
}

/**
 * YouTube videos for a TV, which can't get them from YouTube itself: looked up to be passed on as they play ([tracks]),
 * or, for a TV that won't have them that way ([refused]), fetched whole first ([fetch]). Fetched ones are kept apart from the listener's own
 * downloads (a sound file stays as it is), only the last few, and cleared when the app starts.
 */
internal object TvVideos {
    private const val KEEP = 3
    private const val LOOKUP_VALID_MS = 60 * 60 * 1000L

    /** The TV would not play a video passed on piece by piece: whole files from now on. */
    @Volatile var refused = false

    private class Lookup(val tracks: Deferred<YouTubeScraper.TvTracks>, val at: Long = System.currentTimeMillis())
    private val lookups = ConcurrentHashMap<String, Lookup>()

    /** Looks [url]'s tracks up, or gives what was looked up a moment ago. */
    @Synchronized
    fun tracks(url: String): Deferred<YouTubeScraper.TvTracks> {
        lookups.entries.removeAll { System.currentTimeMillis() - it.value.at > LOOKUP_VALID_MS || it.value.tracks.isCancelled }
        return lookups.getOrPut(url) { Lookup(scope.async { YouTubeScraper.resolveTvTracks(url) }) }.tracks
    }

    /** [url] fetched whole already, null when not. */
    fun fetched(context: Context, url: String): File? = fileFor(context, url).takeIf { it.exists() && fetching[url] == null }

    /** Gets [url] ready ahead of time, in the way the TV takes it. */
    fun prepare(context: Context, url: String) { if (refused) fetch(context, url) else tracks(url) }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private class Fetch(val file: Deferred<File>, @Volatile var progress: Float = 0f)
    private val fetching = ConcurrentHashMap<String, Fetch>()

    private fun dir(context: Context) = File(context.cacheDir, "tv").also { it.mkdirs() }
    private fun fileFor(context: Context, url: String) = File(dir(context), UUID.nameUUIDFromBytes(url.toByteArray()).toString() + ".mp4")

    fun clear(context: Context) { if (fetching.isEmpty()) dir(context).listFiles()?.forEach { it.delete() } }

    /** How far the video at [url] has come, 0..1; null when it isn't being fetched. */
    fun progressOf(url: String): Float? = fetching[url]?.progress

    /** Starts fetching [url], or joins a fetch under way; a video fetched already is there at once. */
    @Synchronized
    fun fetch(context: Context, url: String): Deferred<File> {
        fetching[url]?.let { return it.file }
        val app = context.applicationContext
        val out = fileFor(app, url)
        lateinit var f: Fetch
        val job = scope.async(start = kotlinx.coroutines.CoroutineStart.LAZY) {
            if (!out.exists()) {
                AppLogger.i("TvVideos", "Fetching $url for the TV")
                val began = System.currentTimeMillis()
                DownloadManager(app).fetchYouTubeForTv(url, out) { f.progress = it }
                AppLogger.i("TvVideos", "Fetched ${out.length() / 1_000_000} MB in ${(System.currentTimeMillis() - began) / 1000} s")
            }
            out.setLastModified(System.currentTimeMillis())
            dir(app).listFiles { x -> x.extension == "mp4" }?.sortedByDescending { it.lastModified() }?.drop(KEEP)?.forEach { it.delete() }
            out
        }
        f = Fetch(job)
        fetching[url] = f
        job.invokeOnCompletion { fetching.remove(url, f) } // also when given up before it began
        job.start()
        return job
    }

    /** Gives up on fetches for anything but [urls]: the listener picked something else. */
    @Synchronized
    fun only(urls: Set<String>) = fetching.filterKeys { it !in urls }.values.forEach { it.file.cancel() }
}
