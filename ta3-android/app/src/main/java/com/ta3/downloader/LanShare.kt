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
 * and their pictures, on a fixed port of the Wi-Fi address only, behind a 6-digit code typed once on each TV.
 * Nothing else of the phone can be had. The protocol is docs/lan-downloads.md; [LanShareService] keeps it running.
 */
object LanShare {
    const val PORT = 8765
    const val VERSION = 1
    private const val PREFS = "lan_share"
    /** Wrong codes one address may send in [WRONG_WINDOW_MS] before it is turned away until the window ends. */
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
        p.edit().putString("id", id).putString("id_device", device).remove("code").apply()
        return id
    }

    fun name(context: Context): String = prefs(context).getString("name", null)?.takeIf { it.isNotBlank() } ?: defaultName(context)
    fun setName(context: Context, name: String) = prefs(context).edit().putString("name", name.trim().take(40)).apply()

    fun defaultName(context: Context): String =
        android.provider.Settings.Global.getString(context.contentResolver, "device_name")?.takeIf { it.isNotBlank() } ?: android.os.Build.MODEL

    /** The code the TVs must send; made on first use, a new one locks out every TV that had the old one. */
    fun code(context: Context): String {
        id(context) // a restored copy's code goes with its id
        prefs(context).getString("code", null)?.let { return it }
        return newCode(context)
    }

    fun newCode(context: Context): String {
        val code = (SecureRandom().nextInt(900_000) + 100_000).toString()
        prefs(context).edit().putString("code", code).apply()
        return code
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
            parts.firstOrNull() !in setOf("api", "file", "pic") -> json(out, r.method, "404 Not Found", mapOf("error" to "not_found"))
            else -> when (val refused = refusal(context, socket, r)) {
                null -> when {
                    r.path == "/api/downloads" -> json(out, r.method, "200 OK", downloads(context), noStore)
                    parts.size == 2 && parts[0] == "file" -> LanHttp.file(out, r.method, find(context, parts[1])?.let { File(it.localPath) }, r.range)
                    parts.size == 2 && parts[0] == "pic" -> {
                        val pic = find(context, parts[1])?.let { picture(context, parts[1], it) }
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

    /** Why [r] is turned away (status, error), or null when its code is right. */
    private fun refusal(context: Context, socket: Socket, r: LanHttp.Request): Pair<String, String>? {
        val from = socket.inetAddress?.hostAddress ?: "?"
        val now = System.currentTimeMillis()
        val (count, since) = wrong[from]?.takeIf { now - it.second < WRONG_WINDOW_MS } ?: (0 to now)
        if (count >= WRONG_LIMIT) return "429 Too Many Requests" to "too_many"
        if (r.query["code"] == code(context)) return null
        wrong[from] = (count + 1) to since
        AppLogger.w("LanShare", "Wrong code from $from (${count + 1})")
        return "401 Unauthorized" to "code"
    }

    private fun json(out: java.io.OutputStream, method: String, status: String, body: Any, more: List<String> = emptyList()) =
        LanHttp.text(out, method, status, "application/json; charset=utf-8", gson.toJson(body), more)

    private fun info(context: Context) = linkedMapOf(
        "id" to id(context), "name" to name(context), "count" to shared(context).size, "version" to VERSION, "codeRequired" to true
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
                    "pic" to "/pic/$id",
                    "resumeSec" to (resume / 1000).takeIf { it > 0 },
                    "watched" to PlaybackPositions.isFinished(context, f.localPath)
                )
            }
        )
    }

    // ─── Pictures ───────────────────────────────────────────────────────────────

    private val picturing = ConcurrentHashMap<String, Any>()

    /** [f]'s picture, made once: from the app's picture cache, the internet, or the file itself. */
    private fun picture(context: Context, id: String, f: DownloadedFile): File? {
        val dir = File(context.cacheDir, "lan-pics").also { it.mkdirs() }
        val out = File(dir, "$id.pic")
        if (out.length() > 0) return out
        synchronized(picturing.getOrPut(id) { Any() }) {
            if (out.length() > 0) return out
            val tmp = File(dir, "$id.tmp")
            val got = downloadedThumbnail(f)?.let { url -> fromCoil(context, url, tmp) || fromInternet(url, tmp) } == true || fromFile(f, tmp)
            return if (got && tmp.renameTo(out)) out else { tmp.delete(); null }
        }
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
