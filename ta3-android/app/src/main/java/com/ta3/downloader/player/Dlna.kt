package com.ta3.downloader.player

import android.content.Context
import com.ta3.downloader.AppLogger
import com.ta3.downloader.Hls
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit

/** DLNA (UPnP AV): how TVs without Google Cast, Samsung's above all, are found and told what to play. */
internal object Dlna {
    /** A TV that plays what it is sent. The two addresses take its commands. */
    data class Renderer(val name: String, val host: String, val transport: String, val rendering: String?)

    private const val RENDERER = "urn:schemas-upnp-org:device:MediaRenderer:1"
    val http: OkHttpClient = OkHttpClient.Builder().connectTimeout(3, TimeUnit.SECONDS).readTimeout(8, TimeUnit.SECONDS).build()

    /** Asks the Wi-Fi who plays videos; gives the addresses of their descriptions. Takes [WAIT_MS]. */
    suspend fun search(context: Context): Set<String> = withContext(Dispatchers.IO) {
        val ip = LanHttp.wifiAddress(context) ?: return@withContext emptySet()
        val ask = "M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\nMAN: \"ssdp:discover\"\r\nMX: 2\r\nST: $RENDERER\r\n\r\n".toByteArray()
        val got = mutableSetOf<String>()
        DatagramSocket(InetSocketAddress(ip, 0)).use { s ->
            val to = InetSocketAddress(InetAddress.getByName("239.255.255.250"), 1900)
            repeat(2) { s.send(DatagramPacket(ask, ask.size, to)) }
            val end = System.nanoTime() + WAIT_MS * 1_000_000
            val buffer = ByteArray(4096)
            while (true) {
                val left = (end - System.nanoTime()) / 1_000_000
                if (left <= 0) break
                s.soTimeout = left.toInt()
                val p = DatagramPacket(buffer, buffer.size)
                try { s.receive(p) } catch (_: SocketTimeoutException) { break }
                locationOf(String(p.data, 0, p.length, Charsets.ISO_8859_1))?.let(got::add)
            }
        }
        got
    }
    private const val WAIT_MS = 3_000L

    /** Where an answer to [search] says its sender is described; null when the sender is something else (a lamp's bridge answers too). */
    internal fun locationOf(answer: String): String? {
        val h = answer.lines().filter { ':' in it }.associate { it.substringBefore(':').trim().lowercase() to it.substringAfter(':').trim() }
        return h["location"]?.takeIf { h["st"] == RENDERER }
    }

    suspend fun describe(location: String): Renderer? = withContext(Dispatchers.IO) {
        try {
            http.newCall(Request.Builder().url(location).build()).execute().use { rendererOf(it.body?.string().orEmpty(), location) }
        } catch (e: IOException) { AppLogger.w("Dlna", "No description at $location: ${e.message}"); null }
    }

    internal fun rendererOf(xml: String, location: String): Renderer? {
        if ("device:MediaRenderer:" !in xml) return null
        fun control(service: String) = Regex("<service>.*?</service>", RegexOption.DOT_MATCHES_ALL).findAll(xml).map { it.value }
            .firstOrNull { "service:$service:" in it }?.let { tag(it, "controlURL") }?.let { Hls.resolve(location, it) }
        return Renderer(tag(xml, "friendlyName") ?: "TV", java.net.URI(location).host, control("AVTransport") ?: return null, control("RenderingControl"))
    }

    /** What stands in the first <[name]>, unescaped; null when there is none. */
    internal fun tag(xml: String, name: String): String? = Regex("<(?:\\w+:)?$name(?:\\s[^>]*)?>(.*?)</(?:\\w+:)?$name>", RegexOption.DOT_MATCHES_ALL).find(xml)
        ?.groupValues?.get(1)?.trim()?.replace("&lt;", "<")?.replace("&gt;", ">")?.replace("&quot;", "\"")?.replace("&apos;", "'")?.replace("&amp;", "&")

    internal fun escape(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    /** "0:01:20.5" in ms; null for "NOT_IMPLEMENTED" and the like. */
    internal fun msOf(time: String?): Long? {
        val p = time?.split(':')?.takeIf { it.size == 3 } ?: return null
        return ((p[0].toLongOrNull() ?: return null) * 3600 + (p[1].toLongOrNull() ?: return null) * 60) * 1000 + ((p[2].toDoubleOrNull() ?: return null) * 1000).toLong()
    }

    internal fun timeOf(ms: Long): String = (ms / 1000).let { "%d:%02d:%02d".format(java.util.Locale.ROOT, it / 3600, it / 60 % 60, it % 60) }

    /** Range requests work, the TV may skip; it is a stream. */
    const val FEATURES = "DLNA.ORG_OP=01;DLNA.ORG_CI=0;DLNA.ORG_FLAGS=01700000000000000000000000000000"

    internal fun aboutOf(title: String, url: String, mime: String, picture: String?): String =
        """<DIDL-Lite xmlns="urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/" xmlns:dc="http://purl.org/dc/elements/1.1/" xmlns:upnp="urn:schemas-upnp-org:metadata-1-0/upnp/">""" +
            """<item id="0" parentID="-1" restricted="1"><dc:title>${escape(title)}</dc:title>""" +
            "<upnp:class>${if (mime.startsWith("audio/")) "object.item.audioItem.musicTrack" else "object.item.videoItem"}</upnp:class>" +
            (picture?.let { "<upnp:albumArtURI>${escape(it)}</upnp:albumArtURI>" } ?: "") +
            """<res protocolInfo="http-get:*:$mime:$FEATURES">${escape(url)}</res></item></DIDL-Lite>"""

    /**
     * The addresses to try a playlist at, best first: its largest picture, as a TV left to choose may stay at the first one
     * listed (TA3 lists 480p first), then the playlist itself. A picture whose sound is apart can't go alone.
     */
    internal fun bestFirst(url: String, playlist: String, base: String): List<String> =
        listOfNotNull(Hls.pick(Hls.variants(playlist, base), 2160)?.takeIf { it.audioUrl == null }?.url, url).distinct()
}

/**
 * A TV over DLNA. It doesn't report by itself, so it is asked every second. [lost]: it stopped answering (switched off, or the
 * phone left the Wi-Fi).
 */
internal class DlnaLink(private val tv: Dlna.Renderer, private val lost: () -> Unit) : TvLink {
    private class Refused(message: String) : IOException(message)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    /** One command at a time, in the order given. */
    private val turn = Mutex()
    private var listener: TvLink.Listener? = null
    private var loading: Job? = null
    private var watching: Job? = null

    private var id: String? = null
    private var now: TvLink.State? = null
    private var at = 0L
    private var atTime = 0L
    private var total = 0L
    /** On air there is no length; this TV goes on giving that of the video before. */
    private var live = false
    /** Until then the TV may still report what was before the last command. */
    private var settled = 0L
    private var loud = 0

    private fun clock() = android.os.SystemClock.elapsedRealtime()

    private suspend fun ask(url: String, service: String, action: String, args: String = "", patience: Long = 8): String = withContext(Dispatchers.IO) {
        val type = "urn:schemas-upnp-org:service:$service:1"
        val body = """<?xml version="1.0" encoding="utf-8"?><s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/"><s:Body><u:$action xmlns:u="$type"><InstanceID>0</InstanceID>$args</u:$action></s:Body></s:Envelope>"""
        val request = Request.Builder().url(url).header("SOAPACTION", "\"$type#$action\"").post(body.toByteArray().toRequestBody("text/xml; charset=\"utf-8\"".toMediaType())).build()
        Dlna.http.newBuilder().readTimeout(patience, TimeUnit.SECONDS).build().newCall(request).execute().use { r ->
            val text = r.body?.string().orEmpty()
            if (!r.isSuccessful) throw Refused("$action: ${Dlna.tag(text, "errorCode") ?: r.code} ${Dlna.tag(text, "errorDescription").orEmpty()}")
            text
        }
    }
    private suspend fun transport(action: String, args: String = "", patience: Long = 8) = ask(tv.transport, "AVTransport", action, args, patience)
    private suspend fun rawState() = Dlna.tag(transport("GetTransportInfo"), "CurrentTransportState")

    /** Whether the TV answers; with it its volume. */
    suspend fun reach(): Boolean = try { rawState(); readVolume(); true } catch (e: IOException) { AppLogger.w(TAG, "${tv.name} doesn't answer: ${e.message}"); false }

    private suspend fun readVolume() {
        val url = tv.rendering ?: return
        try { Dlna.tag(ask(url, "RenderingControl", "GetVolume", "<Channel>Master</Channel>"), "CurrentVolume")?.toIntOrNull()?.let { loud = it } } catch (e: Refused) { AppLogger.w(TAG, "${e.message}") }
    }

    private fun command(what: String, run: suspend () -> Unit) = scope.launch {
        turn.withLock { try { run() } catch (e: IOException) { AppLogger.w(TAG, "$what: ${e.message}") } }
    }

    override fun listen(to: TvLink.Listener) { listener = to }
    override fun unlisten() { listener = null }

    override val speeds = false
    override val fragments = false
    override val needsLeave = true
    override fun speed(times: Float) {}
    override var volume: Int
        get() = loud
        set(v) {
            if (v == loud) return
            loud = v
            listener?.onOther()
            // of several quick presses only the last is sent
            tv.rendering?.let { url -> command("Volume") { if (loud == v) ask(url, "RenderingControl", "SetVolume", "<Channel>Master</Channel><DesiredVolume>$v</DesiredVolume>") } }
        }

    override val position: Long? get() = if (id == null) null else (at + if (now == TvLink.State.PLAYING) clock() - atTime else 0).let { if (total > 0) it.coerceAtMost(total) else it }
    override val duration: Long? get() = total.takeIf { it > 0 }
    override fun state(id: String) = now.takeIf { id == this.id }

    private fun place(ms: Long) { at = ms; atTime = clock() }
    private fun set(state: TvLink.State) { now = state; settled = clock() + SETTLE_MS }

    override fun load(what: TvLink.Load, done: (String?) -> Unit) {
        loading?.cancel()
        watching?.cancel()
        id = null
        now = null
        total = 0
        live = what.live
        loading = scope.launch {
            val problem = turn.withLock {
                try { open(what); null } catch (e: CancellationException) { throw e } catch (e: Exception) { e.message ?: e.javaClass.simpleName }
            }
            if (problem == null) {
                id = what.id
                watching = scope.launch { watch() }
            }
            done(problem)
        }
    }

    private suspend fun open(what: TvLink.Load) {
        val urls = if ("mpegurl" in what.mime.lowercase()) withContext(Dispatchers.IO) {
            try {
                Dlna.http.newCall(Request.Builder().url(what.url).build()).execute().use { Dlna.bestFirst(what.url, it.body?.string().orEmpty(), it.request.url.toString()) }
            } catch (e: IOException) { listOf(what.url) }
        } else listOf(what.url)
        val mime = if ("mpegurl" in what.mime.lowercase()) "application/vnd.apple.mpegurl" else what.mime
        var problem: IOException? = null
        for (url in urls) {
            try { start(url, mime, what); problem = null; break } catch (e: IOException) { AppLogger.w(TAG, "${tv.name}, ${url.take(80)}: ${e.message}"); problem = e }
        }
        problem?.let { throw it }
        place(0)
        if (what.start > 0 && !what.live) { jump(what.start); place(what.start) }
        if (!what.play) transport("Pause")
        set(if (what.play) TvLink.State.PLAYING else TvLink.State.PAUSED)
    }

    /** Has the TV open [url] and waits until it plays. */
    private suspend fun start(url: String, mime: String, what: TvLink.Load) {
        try { transport("Stop") } catch (e: Refused) { /* nothing was playing */ }
        val about = Dlna.aboutOf(what.title, url, mime, what.picture?.toString())
        // the first time the TV may ask its owner whether to let the phone in
        transport("SetAVTransportURI", "<CurrentURI>${Dlna.escape(url)}</CurrentURI><CurrentURIMetaData>${Dlna.escape(about)}</CurrentURIMetaData>", patience = 40)
        try { transport("Play", "<Speed>1</Speed>", patience = 20) } catch (e: Refused) { AppLogger.w(TAG, "${e.message}") } // 701: it began by itself
        val began = clock()
        while (true) {
            val s = rawState()
            if (s == "PLAYING") return
            val waited = clock() - began
            if (waited > OPEN_MS || waited > REFUSE_MS && (s == "STOPPED" || s == "NO_MEDIA_PRESENT")) throw Refused("It doesn't play ($s)")
            delay(400)
        }
    }

    /** Right after it began, the TV may not be ready to move yet; with a long film that takes it several seconds. */
    private suspend fun jump(to: Long) {
        val began = clock()
        while (true) try { transport("Seek", "<Unit>REL_TIME</Unit><Target>${Dlna.timeOf(to)}</Target>"); return } catch (e: Refused) {
            if (clock() - began > MOVE_MS) { AppLogger.w(TAG, "${e.message}"); return }
            delay(500)
        }
    }

    /** Follows the TV, which its own remote controls too. */
    private suspend fun watch() {
        var silent = 0
        var stopped = 0
        var tick = 0
        while (true) {
            delay(1_000)
            try {
                turn.withLock {
                    val s = rawState()
                    val p = transport("GetPositionInfo")
                    if (++tick % 5 == 0) readVolume()
                    silent = 0
                    if (clock() < settled) return@withLock
                    Dlna.msOf(Dlna.tag(p, "TrackDuration"))?.takeIf { it > 0 && !live }?.let { total = it }
                    val over = s == "STOPPED" || s == "NO_MEDIA_PRESENT"
                    stopped = if (over) stopped + 1 else 0
                    if (!over) Dlna.msOf(Dlna.tag(p, "RelTime"))?.let(::place)
                    when {
                        s == "PLAYING" -> now = TvLink.State.PLAYING
                        s == "PAUSED_PLAYBACK" -> now = TvLink.State.PAUSED
                        s == "TRANSITIONING" -> now = TvLink.State.BUFFERING
                        stopped >= 2 -> now = if (total > 0 && at > total - END_MS) TvLink.State.FINISHED else TvLink.State.STOPPED
                    }
                }
            } catch (e: Refused) { AppLogger.w(TAG, "${e.message}") } catch (e: IOException) {
                if (++silent >= SILENT) { AppLogger.w(TAG, "${tv.name} is gone: ${e.message}"); lost(); return }
                continue
            }
            // in this order: at the end the listener loads the next one, which ends this watch
            if (now == TvLink.State.PLAYING) listener?.onProgress(at, total)
            listener?.onStatus()
            if (now == TvLink.State.FINISHED || now == TvLink.State.STOPPED) return
        }
    }

    override fun play() {
        set(TvLink.State.PLAYING); atTime = clock()
        command("Play") { transport("Play", "<Speed>1</Speed>"); settled = clock() + SETTLE_MS }
    }
    override fun pause() {
        place(position ?: at); set(TvLink.State.PAUSED)
        command("Pause") { transport("Pause"); settled = clock() + SETTLE_MS }
    }
    override fun seek(to: Long, done: () -> Unit) {
        settled = clock() + SETTLE_MS
        command("Seek") { jump(to); place(to); settled = clock() + SETTLE_MS }.invokeOnCompletion { if (it == null) done() }
    }
    override fun stop() {
        loading?.cancel()
        watching?.cancel()
        id = null
        now = null
        command("Stop") { transport("Stop") }
    }

    /** The end of it. [stop]: the TV stops, too. */
    fun close(stop: Boolean) {
        listener = null
        loading?.cancel()
        watching?.cancel()
        if (stop) command("Stop") { transport("Stop") }.invokeOnCompletion { scope.cancel() } else scope.cancel()
    }

    private companion object {
        const val TAG = "DlnaLink"
        const val SETTLE_MS = 2_000L
        const val OPEN_MS = 30_000L
        const val MOVE_MS = 15_000L
        /** A TV that still stands this long after being told to play won't. */
        const val REFUSE_MS = 6_000L
        /** It is asked once a second, so it is last seen a little before the end. */
        const val END_MS = 5_000L
        const val SILENT = 5
    }
}
