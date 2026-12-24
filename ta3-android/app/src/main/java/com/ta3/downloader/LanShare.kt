package com.ta3.downloader

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import androidx.core.content.ContextCompat
import com.google.gson.Gson
import com.ta3.downloader.player.LanHttp
import com.ta3.downloader.player.PlaybackPositions
import com.ta3.downloader.ui.MediaDuration
import com.ta3.downloader.ui.channelLabel
import com.ta3.downloader.ui.downloadedThumbnail
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runBlocking
import java.io.File
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/**
 * The phone's downloads for the TV apps on the home Wi-Fi ("Zdieľať stiahnuté s TV"): a list, the files (they seek)
 * and their pictures, on a fixed port of the Wi-Fi address only, to TVs the user allowed on the phone (a TV asks,
 * the phone shows Povoliť / Odmietnuť). Nothing else of the phone can be had. The protocol is docs/lan-downloads.md; [LanShareService] keeps it running.
 */
object LanShare {
    const val PORT = 8765
    const val VERSION = 1
    private const val PREFS = "lan_share"
    /** Unknown keys one address may send in [WRONG_WINDOW_MS] before it is turned away until the window ends. */
    private const val WRONG_LIMIT = 10
    private const val WRONG_WINDOW_MS = 10 * 60 * 1000L

    data class Status(val address: String?, val error: String? = null)
    private val _status = MutableStateFlow(Status(null))
    /** Where the TVs find the phone (ip:port) while it serves, null when it doesn't (off, or no Wi-Fi). */
    val status: StateFlow<Status> = _status

    /** Answers being sent right now, and when the last one began: the service keeps Wi-Fi and the CPU awake meanwhile. */
    val busy = AtomicInteger(0)
    @Volatile var lastRequestAt = 0L
    /** Called on every request as it comes, before anything else: the service takes the locks at once, the CPU may be about to sleep. */
    @Volatile var onRequest: (() -> Unit)? = null

    private var server: ServerSocket? = null
    /** Nulls written out, so a TV sees `"time": null` rather than no field. */
    private val gson = com.google.gson.GsonBuilder().serializeNulls().create()
    private val wrong = ConcurrentHashMap<String, Pair<Int, Long>>()

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isOn(context: Context) = prefs(context).getBoolean("on", false)

    fun setOn(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean("on", on).apply()
        if (on) ensure(context) else context.stopService(Intent(context, LanShareService::class.java))
    }

    /** Starts the service when sharing is on (the app opened, the phone started, the app updated); harmless when it runs. */
    fun ensure(context: Context) {
        if (!isOn(context)) return
        try {
            ContextCompat.startForegroundService(context, Intent(context, LanShareService::class.java))
        } catch (e: Exception) {
            // Android refuses to start it from the background in some cases: the next time the app opens it starts
            AppLogger.w("LanShare", "Could not start the service: ${e.message}")
        }
    }

    /**
     * This install's id: random, made once. Kept with the device's own id, so a copy of the settings restored onto
     * the other phone (Android's backup) makes a new one instead of two phones with one id.
     */
    fun id(context: Context): String {
        val p = prefs(context)
        val device = android.provider.Settings.Secure.getString(context.contentResolver, android.provider.Settings.Secure.ANDROID_ID) ?: ""
        p.getString("id", null)?.takeIf { p.getString("id_device", null) == device }?.let { return it }
        val id = hex(ByteArray(8).also { SecureRandom().nextBytes(it) })
        p.edit().putString("id", id).putString("id_device", device).remove("tvs").apply()
        return id
    }

    fun name(context: Context): String = prefs(context).getString("name", null)?.takeIf { it.isNotBlank() } ?: defaultName(context)
    fun setName(context: Context, name: String) = prefs(context).edit().putString("name", name.trim().take(40)).apply()

    fun defaultName(context: Context): String =
        android.provider.Settings.Global.getString(context.contentResolver, "device_name")?.takeIf { it.isNotBlank() } ?: android.os.Build.MODEL

    // ─── Televisions the user allowed ───────────────────────────────────────────

    /** A TV allowed on this phone: it sends [key] (made by the TV itself) with every request. */
    data class Tv(val id: String, val name: String, val key: String, val at: Long)
    /** A TV asking to be allowed, waiting for Povoliť / Odmietnuť. */
    data class Ask(val tvId: String, val name: String, val key: String, val from: String, val at: Long)

    private const val ASK_VALID_MS = 2 * 60 * 1000L
    private const val DECLINED_MS = 2 * 60 * 1000L
    private val _asking = MutableStateFlow<Ask?>(null)
    /** The TV asking now; the app shows a dialog for it, otherwise a notification does. */
    val asking: StateFlow<Ask?> = _asking
    private val declined = ConcurrentHashMap<String, Long>()
    private val _tvs = MutableStateFlow<List<Tv>?>(null)
    val tvsFlow: StateFlow<List<Tv>?> = _tvs

    fun tvs(context: Context): List<Tv> = _tvs.value ?: run {
        id(context) // a restored copy loses the TVs with its id
        val list = try {
            com.google.gson.Gson().fromJson<List<Tv>>(prefs(context).getString("tvs", "[]"), object : com.google.gson.reflect.TypeToken<List<Tv>>() {}.type) ?: emptyList()
        } catch (_: Exception) { emptyList() }
        list.also { _tvs.value = it }
    }

    private fun saveTvs(context: Context, list: List<Tv>) {
        prefs(context).edit().putString("tvs", com.google.gson.Gson().toJson(list)).apply()
        _tvs.value = list
    }

    fun removeTv(context: Context, id: String) = saveTvs(context, tvs(context).filter { it.id != id })

    /** The user's answer to the TV asking now. */
    fun answerAsk(context: Context, allow: Boolean) {
        val a = _asking.value ?: return
        _asking.value = null
        LanShareService.cancelAsk(context)
        if (allow) {
            saveTvs(context, tvs(context).filter { it.id != a.tvId } + Tv(a.tvId, a.name, a.key, System.currentTimeMillis()))
            AppLogger.i("LanShare", "Allowed ${a.name} (${a.from})")
        } else {
            declined[a.tvId] = System.currentTimeMillis() + DECLINED_MS
            AppLogger.i("LanShare", "Declined ${a.name} (${a.from})")
        }
    }

    /** GET /api/pair?tv=&name=&key=: a TV asks to be allowed; it asks again every few seconds until it is answered. */
    private fun pair(context: Context, r: LanHttp.Request, from: String): Pair<String, Map<String, Any>> {
        val tv = r.query["tv"].orEmpty()
        val key = r.query["key"].orEmpty()
        val name = r.query["name"].orEmpty().trim().take(40).ifEmpty { "Televízor" }
        if (!Regex("[0-9a-f]{8,64}").matches(tv) || !Regex("[0-9a-f]{32,128}").matches(key)) return "400 Bad Request" to mapOf("error" to "bad_request")
        if (tvs(context).any { it.id == tv && it.key == key }) return "200 OK" to mapOf("status" to "ok")
        val now = System.currentTimeMillis()
        if ((declined[tv] ?: 0) > now) return "200 OK" to mapOf("status" to "declined")
        synchronized(this) {
            val cur = _asking.value?.takeIf { now - it.at < ASK_VALID_MS }
            if (cur == null || cur.tvId == tv) {
                val ask = Ask(tv, name, key, from, cur?.at ?: now)
                _asking.value = ask
                if (cur == null) { AppLogger.i("LanShare", "$name ($from) asks to connect"); LanShareService.showAsk(context, ask) }
            }
        }
        return "200 OK" to mapOf("status" to "pending")
    }

    // ─── Server ─────────────────────────────────────────────────────────────────

    /** Serves on [ip] (the Wi-Fi address), or stops serving when null. */
    @Synchronized
    fun serve(context: Context, ip: InetAddress?) {
        val app = context.applicationContext
        if (ip != null && server?.let { !it.isClosed && it.inetAddress == ip } == true) return
        stop()
        if (ip == null) return
        try {
            val s = ServerSocket().apply { reuseAddress = true; bind(InetSocketAddress(ip, PORT), 32) }
            server = s
            _status.value = Status("${ip.hostAddress}:$PORT")
            AppLogger.i("LanShare", "Serving on ${ip.hostAddress}:$PORT")
            thread(name = "lan-share", isDaemon = true) {
                while (!s.isClosed) {
                    val client = try { s.accept() } catch (e: Exception) { break }
                    try { onRequest?.invoke() } catch (_: Exception) {}
                    thread(name = "lan-answer", isDaemon = true) {
                        busy.incrementAndGet()
                        lastRequestAt = System.currentTimeMillis()
                        // a TV hangs up whenever it has enough of a file
                        try { client.use { answer(app, it) } } catch (_: Exception) {} finally {
                            busy.decrementAndGet()
                            lastRequestAt = System.currentTimeMillis()
                        }
                    }
                }
            }
        } catch (e: Exception) {
            AppLogger.e("LanShare", "Could not serve on ${ip.hostAddress}:$PORT: ${e.message}")
            _status.value = Status(null, "Port $PORT je obsadený")
        }
    }

    @Synchronized
    fun stop() {
        try { server?.close() } catch (_: Exception) {}
        server = null
        _status.value = Status(null)
    }

    private fun answer(context: Context, socket: Socket) {
        socket.soTimeout = 20_000
        val r = LanHttp.read(socket) ?: return
        val out = socket.getOutputStream()
        val parts = r.path.trim('/').split('/')
        val noStore = listOf("Cache-Control: no-store")
        when {
            r.method == "OPTIONS" -> LanHttp.head(out, "204 No Content", listOf("Access-Control-Max-Age: 86400", "Content-Length: 0"))
            r.method != "GET" && r.method != "HEAD" -> LanHttp.empty(out, "405 Method Not Allowed")
            r.path == "/api/info" -> json(out, r.method, "200 OK", info(context), noStore)
            r.path == "/api/pair" -> pair(context, r, socket.inetAddress?.hostAddress ?: "?").let { (st, body) -> json(out, r.method, st, body, noStore) }
            parts.firstOrNull() !in setOf("api", "file", "pic", "stream", "logo") -> json(out, r.method, "404 Not Found", mapOf("error" to "not_found"))
            else -> when (val refused = refusal(context, socket, r)) {
                null -> when {
                    r.path == "/api/downloads" -> json(out, r.method, "200 OK", downloads(context), noStore)
                    parts.size == 3 && parts[0] == "api" && parts[1] == "stream" -> {
                        val got = find(context, parts[2])?.let { online(context, parts[2], it) }
                        if (got == null) json(out, r.method, "404 Not Found", mapOf("error" to "no_stream"), noStore)
                        else json(out, r.method, "200 OK", linkedMapOf("url" to got.url, "height" to got.height, "kind" to got.kind), noStore)
                    }
                    parts.size == 2 && parts[0] == "stream" -> {
                        // forgotten (the app was restarted): looked up again
                        val sid = parts[1].substringBefore('.')
                        val text = (onlineFound[sid] ?: find(context, sid)?.let { online(context, sid, it) })?.playlist
                        if (text == null) json(out, r.method, "404 Not Found", mapOf("error" to "no_stream"))
                        else LanHttp.text(out, r.method, "200 OK", "application/vnd.apple.mpegurl", text, noStore)
                    }
                    parts.size == 2 && parts[0] == "file" -> LanHttp.file(out, r.method, find(context, parts[1])?.let { File(it.localPath) }, r.range)
                    parts.size == 2 && parts[0] == "logo" -> {
                        val bytes = logoBytes(context, parts[1])
                        if (bytes == null) json(out, r.method, "404 Not Found", mapOf("error" to "no_logo"))
                        else {
                            LanHttp.head(out, "200 OK", listOf("Content-Type: image/png", "Content-Length: ${bytes.size}", "Cache-Control: max-age=86400"))
                            if (r.method == "GET") out.write(bytes)
                        }
                    }
                    parts.size == 2 && parts[0] == "pic" -> {
                        // "<id>-<version>": a new way of making pictures gets new addresses, so TVs don't keep old ones
                        val pid = parts[1].substringBefore('-')
                        val pic = find(context, pid)?.let { picture(context, pid, it) }
                        if (pic == null) json(out, r.method, "404 Not Found", mapOf("error" to "no_picture"))
                        else LanHttp.file(out, r.method, pic, r.range, imageType(pic), listOf("Cache-Control: max-age=86400"))
                    }
                    else -> json(out, r.method, "404 Not Found", mapOf("error" to "not_found"))
                }
                else -> json(out, r.method, refused.first, mapOf("error" to refused.second))
            }
        }
        out.flush()
    }

    /** Why [r] is turned away (status, error), or null when it comes from a TV the user allowed. */
    private fun refusal(context: Context, socket: Socket, r: LanHttp.Request): Pair<String, String>? {
        val from = socket.inetAddress?.hostAddress ?: "?"
        val now = System.currentTimeMillis()
        val (count, since) = wrong[from]?.takeIf { now - it.second < WRONG_WINDOW_MS } ?: (0 to now)
        if (count >= WRONG_LIMIT) return "429 Too Many Requests" to "too_many"
        val key = r.query["key"]
        if (key != null && tvs(context).any { it.key == key }) return null
        if (key != null) wrong[from] = (count + 1) to since // no key at all is a TV that hasn't asked yet, not a guess
        AppLogger.w("LanShare", "Not allowed: $from${if (key != null) " (${count + 1})" else ""}")
        return "401 Unauthorized" to "pair"
    }

    private fun json(out: java.io.OutputStream, method: String, status: String, body: Any, more: List<String> = emptyList()) =
        LanHttp.text(out, method, status, "application/json; charset=utf-8", gson.toJson(body), more)

    private fun info(context: Context) = linkedMapOf(
        "id" to id(context), "name" to name(context), "count" to shared(context).size, "version" to VERSION
    )

    /** The downloads a TV may have: kept ones only, not those fetched ahead of time ("Predstiahnuté"). */
    private fun shared(context: Context): List<DownloadedFile> {
        // a TV seeking sends many requests a second: the list is read again only once it is a few seconds old
        lastList?.takeIf { System.currentTimeMillis() - it.first < 3_000 }?.let { return it.second }
        return com.ta3.downloader.ui.sortByBroadcast(runBlocking { DownloadManager(context).loadRegistry() }.filter { !it.isCached() })
            .also { lastList = System.currentTimeMillis() to it }
    }
    @Volatile private var lastList: Pair<Long, List<DownloadedFile>>? = null

    private fun find(context: Context, id: String) = shared(context).firstOrNull { idOf(it) == id }

    /** The same episode has the same id on every phone (the episode's address and whether it has a picture), so a TV shows it once. */
    internal fun idOf(f: DownloadedFile): String = hex(MessageDigest.getInstance("SHA-1").digest("${f.episodeUrl}|${if (isVideo(f)) "v" else "a"}".toByteArray())).take(16)

    internal fun isVideo(f: DownloadedFile) = File(f.localPath).extension.equals("mp4", ignoreCase = true)

    private fun downloads(context: Context): Map<String, Any> {
        val files = shared(context)
        val unknown = files.filter { MediaDuration.cached(it.localPath, it.fileSizeBytes) == null }
        if (unknown.isNotEmpty()) thread(isDaemon = true) { runBlocking { unknown.forEach { MediaDuration.of(it.localPath, it.fileSizeBytes) } } }
        return linkedMapOf(
            "id" to id(context), "name" to name(context), "version" to VERSION,
            "downloads" to files.map { f ->
                val id = idOf(f)
                val label = channelLabel(f)
                val resume = PlaybackPositions.resumeAt(context, f.localPath)
                linkedMapOf(
                    "id" to id,
                    "title" to f.title,
                    "channel" to label.substringBefore(" • "),
                    "channelKey" to channelOf(f.showName)?.key,
                    "logo" to logoKeyOf(f)?.takeIf { logoBytes(context, it) != null }?.let { "/logo/$it" },
                    "show" to label.substringAfter(" • ", label),
                    "date" to f.date,
                    "time" to f.time,
                    "downloadedAt" to f.downloadedAt,
                    "durationSec" to (MediaDuration.cached(f.localPath, f.fileSizeBytes)
                        ?: (PlaybackPositions.lengthOf(context, f.localPath) / 1000).toInt().takeIf { it > 0 }),
                    "sizeBytes" to File(f.localPath).length(),
                    "video" to isVideo(f),
                    "mime" to LanHttp.mimeOf(File(f.localPath)),
                    "file" to "/file/$id",
                    "pic" to "/pic/$id-$PICTURE_VERSION",
                    "resumeSec" to (resume / 1000).takeIf { it > 0 },
                    "watched" to PlaybackPositions.isFinished(context, f.localPath)
                )
            }
        )
    }

    // ─── Channel logos, for TVs that have none of their own (YouTube) ───────────

    /** "youtube" or the channel's key; null when the app has no logo for it. */
    private fun logoKeyOf(f: DownloadedFile): String? = channelOf(f.showName)?.key
        ?: "youtube".takeIf { PlayResolver.isYoutube(Episode(title = f.title, date = f.date, url = f.episodeUrl, showName = f.showName)) }

    private val logos = ConcurrentHashMap<String, ByteArray>()
    /** The app's own logo picture as PNG; null when there is none or it isn't a plain picture (a drawn one). */
    private fun logoBytes(context: Context, key: String): ByteArray? = logos[key] ?: run {
        val res = if (key == "youtube") R.drawable.logo_youtube else SHOW_CHANNELS.find { it.key == key }?.logo as? Int ?: return null
        val bytes = try { context.resources.openRawResource(res).use { it.readBytes() } } catch (_: Exception) { return null }
        if (bytes.size < 8 || bytes[1] != 'P'.code.toByte() || bytes[2] != 'N'.code.toByte()) return null
        bytes.also { logos[key] = it }
    }

    // ─── The episode online, sharper than the download ─────────────────────────

    /** Where a TV plays an episode online: [url] is the phone's own playlist ("/stream/…") or the site's file. */
    private class Online(val url: String, val height: Int, val kind: String, val playlist: String?, val at: Long = System.currentTimeMillis())
    private val onlineFound = ConcurrentHashMap<String, Online>()
    private val onlineNone = ConcurrentHashMap<String, Long>()
    /** Stream addresses stop working after some hours; one found this long ago is looked up again. */
    private const val ONLINE_GOOD_MS = 20 * 60 * 1000L
    private val heights = ConcurrentHashMap<String, Int>()

    /** The height of [f]'s picture; 0 for a sound-only file. */
    private fun heightOf(f: DownloadedFile): Int = heights.getOrPut(f.localPath) {
        if (!isVideo(f)) 0 else try {
            val r = MediaMetadataRetriever()
            try { r.setDataSource(f.localPath); r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0 } finally { r.release() }
        } catch (_: Exception) { 0 }
    }

    /**
     * [f] online in the largest size the site has, when that is sharper than the download (or the download is sound
     * only); null otherwise. HLS: a playlist of the phone's own naming only the largest size, so the TV can't settle on
     * a small one. JOJ24: its 1080p file. YouTube is left out: its downloads are 720p already and its streams need the phone.
     */
    private fun online(context: Context, id: String, f: DownloadedFile): Online? {
        val now = System.currentTimeMillis()
        onlineFound[id]?.takeIf { now - it.at < ONLINE_GOOD_MS }?.let { return it }
        if ((onlineNone[id] ?: 0) > now) return null
        val episode = Episode(title = f.title, date = f.date, url = f.episodeUrl, showName = f.showName, thumbnailUrl = f.thumbnailUrl)
        val have = heightOf(f)
        val got = try {
            if (f.episodeUrl.startsWith("file:") || PlayResolver.isYoutube(episode)) null
            else runBlocking { kotlinx.coroutines.withTimeout(20_000) { PlayResolver.resolve(episode) } }.let { url ->
                when {
                    Joj24Scraper.isJoj24Url(f.episodeUrl) -> joj24Best(url)
                    url.contains(".m3u8") -> hlsBest(id, url)
                    else -> null
                }
            }?.takeIf { it.height > have || (have == 0 && isVideo(f).not()) }
        } catch (e: Exception) { AppLogger.w("LanShare", "No online stream for ${f.title}: ${e.message}"); null }
        if (got == null) onlineNone[id] = now + 10 * 60 * 1000L else onlineFound[id] = got
        AppLogger.i("LanShare", "Online for ${f.title}: ${got?.let { "${it.kind} ${it.height}p" } ?: "none"} (download ${have}p)")
        return got
    }

    private fun joj24Best(url: String): Online? {
        val m = Regex("""-(\d{3,4})p\.mp4""").find(url) ?: return null
        for (h in listOf(1080, 720)) {
            val u = url.replaceRange(m.groups[1]!!.range, "$h")
            val ok = try { http.newCall(okhttp3.Request.Builder().url(u).head().build()).execute().use { it.isSuccessful } } catch (_: Exception) { false }
            if (ok) return Online(u, h, "mp4", null)
        }
        return Online(url, m.groupValues[1].toInt(), "mp4", null)
    }

    /** The master playlist at [url] cut down to its largest size (with its sound), addresses made whole. */
    private fun hlsBest(id: String, url: String): Online? {
        val (base, master) = http.newCall(okhttp3.Request.Builder().url(url).build()).execute().use { a ->
            if (!a.isSuccessful) return null
            a.request.url.toString() to (a.body?.string() ?: return null)
        }
        val variants = Hls.variants(master, base)
        val best = variants.maxWithOrNull(compareBy({ it.height }, { it.bandwidth })) ?: return null
        if (best.height <= 0) return null
        fun whole(link: String) = base.toHttpUrl().resolve(link)?.toString() ?: link
        val lines = master.lines().map { it.trim() }
        val out = StringBuilder()
        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            when {
                line.startsWith("#EXT-X-STREAM-INF:") -> {
                    val j = (i + 1 until lines.size).firstOrNull { lines[it].isNotEmpty() && !lines[it].startsWith("#") }
                    if (j != null && whole(lines[j]) == best.url) out.append(line).append('\n').append(best.url).append('\n')
                    i = (j ?: i) + 1
                    continue
                }
                line.startsWith("#EXT-X-I-FRAME-STREAM-INF") -> {}
                line.startsWith("#EXT-X-MEDIA:") -> out.append(Regex("""URI="([^"]*)"""").replace(line) { "URI=\"${whole(it.groupValues[1])}\"" }).append('\n')
                line.startsWith("#") -> out.append(line).append('\n')
            }
            i++
        }
        return Online("/stream/$id.m3u8", best.height, "hls", out.toString())
    }

    // ─── Pictures ───────────────────────────────────────────────────────────────

    private val picturing = ConcurrentHashMap<String, Any>()

    /**
     * [f]'s picture, made once, sharp enough for a TV: YouTube's 1280×720 one where it has it; else the stored picture
     * when it is large; else, for a video, a frame of the file itself (720p); else the stored picture as it is, or the
     * cover inside a sound file.
     */
    private fun picture(context: Context, id: String, f: DownloadedFile): File? {
        val dir = File(context.cacheDir, "lan-pics3").also { it.mkdirs() }
        val out = File(dir, "$id.pic")
        if (out.length() > 0) return out
        synchronized(picturing.getOrPut(id) { Any() }) {
            if (out.length() > 0) return out
            val tmp = File(dir, "$id.tmp")
            val url = downloadedThumbnail(f)
            var got = url != null && sharper(url).any { fromInternet(it, tmp) && widthOf(tmp) >= 1000 }
            if (!got && url != null) got = fromCoil(context, url, tmp) || fromInternet(url, tmp)
            if (isVideo(f) && (!got || widthOf(tmp) < SHARP_WIDTH)) {
                val frame = File(dir, "$id.frame")
                if (frameOf(f, frame)) { tmp.delete(); got = frame.renameTo(tmp) } else frame.delete()
            }
            if (!got) got = fromFile(f, tmp)
            return if (got && tmp.renameTo(out)) out else { tmp.delete(); null }
        }
    }

    /** Raised when pictures are made differently: part of their address, see /pic. */
    private const val PICTURE_VERSION = 3

    /** Below this width a stored picture looks soft on a TV tile; a frame of the video is sharper. */
    private const val SHARP_WIDTH = 900

    /**
     * Larger versions of a stored picture, best first, by the sizes the sites name in their addresses (measured
     * 2026-12-24): YouTube's 1280×720 (hqdefault has black bars), JOJ's and Markíza's resized ones at 1280×720, TA3's
     * "16x9-big" instead of "16x9-medium". Empty when the address names no size.
     */
    internal fun sharper(url: String): List<String> = when {
        url.contains("ytimg.com/vi") -> url.substringBeforeLast('/').let { listOf("$it/maxresdefault.jpg", "$it/hq720.jpg") }
        url.contains("img.joj.sk/r") || url.contains("cdn.cra.cz/r") ->
            listOf(url.replace(Regex("""/r\d+x\d+n?/"""), "/r1280x720n/")).filter { it != url }
        url.contains("ta3.com/cdn/") && url.contains("/16x9-medium/") -> listOf(url.replace("/16x9-medium/", "/16x9-big/"))
        else -> emptyList()
    }

    private fun widthOf(f: File): Int = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        .also { android.graphics.BitmapFactory.decodeFile(f.path, it) }.outWidth

    /** A frame of the video, 720p at most: a fifth of the way in, later when that one is (nearly) black. */
    private fun frameOf(f: DownloadedFile, to: File): Boolean = try {
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(f.localPath)
            val ms = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val times = if (ms > 0) listOf(0.2, 0.35, 0.5).map { (ms * it).toLong() * 1000 } else listOf(10_000_000L)
            val frame = times.asSequence().mapNotNull { t ->
                val b = if (android.os.Build.VERSION.SDK_INT >= 27) r.getScaledFrameAtTime(t, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 1280, 720)
                    else r.getFrameAtTime(t, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                b?.takeIf { brightness(it) > 0.08 } ?: run { b?.recycle(); null }
            }.firstOrNull()
            if (frame == null) false else {
                to.outputStream().use { frame.compress(Bitmap.CompressFormat.JPEG, 88, it) }
                frame.recycle()
                true
            }
        } finally { r.release() }
    } catch (e: Exception) { AppLogger.w("LanShare", "No frame of ${f.title}: ${e.message}"); false }

    /** How light a picture is on average, 0..1. */
    private fun brightness(b: Bitmap): Double {
        val small = Bitmap.createScaledBitmap(b, 16, 9, true)
        var sum = 0.0
        for (y in 0 until 9) for (x in 0 until 16) {
            val c = small.getPixel(x, y)
            sum += (0.299 * ((c shr 16) and 255) + 0.587 * ((c shr 8) and 255) + 0.114 * (c and 255)) / 255
        }
        if (small !== b) small.recycle()
        return sum / (16 * 9)
    }

    private fun fromCoil(context: Context, url: String, to: File): Boolean = try {
        coil.Coil.imageLoader(context).diskCache?.openSnapshot(url)?.use { s -> s.data.toFile().copyTo(to, overwrite = true); true } ?: false
    } catch (_: Exception) { false }

    private val http by lazy { okhttp3.OkHttpClient.Builder().callTimeout(15, java.util.concurrent.TimeUnit.SECONDS).build() }

    private fun fromInternet(url: String, to: File): Boolean = try {
        http.newCall(okhttp3.Request.Builder().url(url).build()).execute().use { a ->
            val body = a.body
            if (!a.isSuccessful || body == null) false else { to.outputStream().use { body.byteStream().copyTo(it) }; to.length() > 0 }
        }
    } catch (e: Exception) { AppLogger.w("LanShare", "Picture not fetched: ${e.message}"); false }

    /** The cover inside a sound file, or a frame of a video a little way in. */
    private fun fromFile(f: DownloadedFile, to: File): Boolean = try {
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(f.localPath)
            val cover = r.embeddedPicture
            if (cover != null) { to.writeBytes(cover); true }
            else r.getFrameAtTime(10_000_000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)?.let { b ->
                to.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 85, it) }; b.recycle(); true
            } ?: false
        } finally { r.release() }
    } catch (_: Exception) { false }

    /** What the picture is by its first bytes (sites give PNG and WebP too). */
    private fun imageType(f: File): String {
        val b = ByteArray(12).also { f.inputStream().use { s -> s.read(it) } }
        return when {
            b[0] == 0x89.toByte() && b[1] == 'P'.code.toByte() -> "image/png"
            b[0] == 'R'.code.toByte() && b[8] == 'W'.code.toByte() -> "image/webp"
            b[0] == 'G'.code.toByte() && b[1] == 'I'.code.toByte() -> "image/gif"
            else -> "image/jpeg"
        }
    }

    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }
}
