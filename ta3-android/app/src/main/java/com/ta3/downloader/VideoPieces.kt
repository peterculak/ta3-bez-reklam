package com.ta3.downloader

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.work.NetworkType
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** A video waits: there is no Wi-Fi, or it was lost on the way. */
class NoWifiException : Exception("Waiting for Wi-Fi")

/**
 * Whether a network is good enough for a video: one that isn't paid by the megabyte, or, when the user has allowed videos on
 * mobile data ([mobileAllowed]), any network outside roaming.
 */
internal fun goodForVideo(notMetered: Boolean, notRoaming: Boolean, mobileAllowed: Boolean): Boolean =
    notMetered || mobileAllowed && notRoaming

/**
 * Wi-Fi (any network that isn't paid by the megabyte) for one video: [http]'s connections belong to that network, so
 * they end with it and never carry on over mobile data.
 */
internal class OnWifi private constructor(
    private val cm: ConnectivityManager, private val network: Network, private val mobile: Boolean, base: OkHttpClient
) : Closeable {
    @Volatile private var lost = false
    private val calls = Dispatcher().apply { maxRequests = 16; maxRequestsPerHost = 8 }
    private val pool = ConnectionPool()
    val http: OkHttpClient = base.newBuilder()
        .socketFactory(network.socketFactory)
        .dns(object : Dns { override fun lookup(hostname: String) = network.getAllByName(hostname).toList() })
        .dispatcher(calls).connectionPool(pool)
        .build()

    // a VPN stays the same network when what is under it changes from Wi-Fi to mobile data
    private val watch = object : ConnectivityManager.NetworkCallback() {
        override fun onCapabilitiesChanged(n: Network, c: NetworkCapabilities) { if (n == network && !good(c, mobile)) lose() }
        override fun onLost(n: Network) { if (n == network) lose() }
    }

    private fun lose() { lost = true; calls.cancelAll() }

    /** Throws [NoWifiException] when the network is gone or is paid for now. */
    fun check() {
        if (!lost && !good(cm.getNetworkCapabilities(network), mobile)) lose()
        if (lost) throw NoWifiException()
    }

    override fun close() {
        runCatching { cm.unregisterNetworkCallback(watch) }
        pool.evictAll()
        calls.executorService.shutdown()
    }

    companion object {
        private fun good(c: NetworkCapabilities?, mobile: Boolean) = c != null && goodForVideo(
            c.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED), c.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_ROAMING), mobile
        )

        /** Whether videos may be downloaded now. [strict]: on Wi-Fi only, whatever the switch for mobile data says. */
        fun isThere(context: Context, strict: Boolean = false): Boolean {
            val cm = context.getSystemService(ConnectivityManager::class.java)
            return good(cm.getNetworkCapabilities(cm.activeNetwork), !strict && AppSettings(context).videoOnMobileEffective)
        }

        /** What a video that is queued waits for: Wi-Fi, or any connection when mobile data is allowed for it. */
        fun networkType(context: Context): NetworkType =
            if (AppSettings(context).videoOnMobileEffective) NetworkType.CONNECTED else NetworkType.UNMETERED

        fun open(context: Context, base: OkHttpClient): OnWifi {
            val cm = context.getSystemService(ConnectivityManager::class.java)
            val mobile = AppSettings(context).videoOnMobileEffective
            val network = cm.activeNetwork?.takeIf { good(cm.getNetworkCapabilities(it), mobile) } ?: throw NoWifiException()
            return OnWifi(cm, network, mobile, base).also { cm.registerDefaultNetworkCallback(it.watch) }
        }
    }
}

/** A part of a stream: the whole of [url], or its bytes [from]..[to]. */
internal class Piece(val url: String, val from: Long = -1, val to: Long = -1)

/** A video to fetch: its picture (with the sound in it when [sound] is null). [key] stays the same when it is looked up again. */
internal class VideoParts(val picture: List<Piece>, val sound: List<Piece>?, val key: String, val seconds: Double)

/**
 * Fetches a file piece by piece, in order, and remembers how far it got in a note beside it, so that the next try
 * carries on from there.
 */
internal object Pieces {
    private const val TRIES = 4

    fun ofBytes(url: String, size: Long, step: Long = 2L * 1024 * 1024): List<Piece> =
        (0 until size step step).map { Piece(url, it, minOf(it + step, size) - 1) }

    fun noteOf(file: File) = File(file.path + ".done")
    fun forget(file: File) { file.delete(); noteOf(file).delete() }

    /**
     * [check] is asked before each piece and after each failure, and throws to stop. What is there already is kept
     * whatever stops it, as long as [key] and the number of [pieces] are the same next time.
     */
    suspend fun fetch(
        pieces: List<Piece>, file: File, key: String, http: OkHttpClient, headers: Map<String, String> = emptyMap(),
        parallel: Int = 4, check: () -> Unit = {}, onProgress: (Float) -> Unit
    ) = withContext(Dispatchers.IO) {
        val note = noteOf(file)
        val mark = "${pieces.size} $key"
        val was = runCatching { note.readText().split(' ', limit = 3) }.getOrNull()
            ?.takeIf { it.size == 3 && it[2] == mark && file.length() >= (it[1].toLongOrNull() ?: Long.MAX_VALUE) }
        var done = was?.get(0)?.toIntOrNull() ?: 0
        var bytes = if (done > 0) was!![1].toLong() else 0L
        RandomAccessFile(file, "rw").use { out ->
            out.setLength(bytes)
            out.seek(bytes)
            if (done > 0) onProgress(done.toFloat() / pieces.size)
            coroutineScope {
                val coming = ArrayDeque<Deferred<ByteArray>>()
                var next = done
                while (done < pieces.size) {
                    while (next < pieces.size && coming.size < parallel) {
                        val p = pieces[next++]
                        coming.add(async { get(p, http, headers, check) })
                    }
                    val b = coming.removeFirst().await()
                    out.write(b)
                    bytes += b.size
                    done++
                    val fresh = File(note.path + ".new")
                    fresh.writeText("$done $bytes $mark")
                    fresh.renameTo(note)
                    onProgress(done.toFloat() / pieces.size)
                }
            }
        }
    }

    private suspend fun get(p: Piece, http: OkHttpClient, headers: Map<String, String>, check: () -> Unit): ByteArray {
        var tried = 0
        while (true) {
            check()
            try {
                return http.read(request(p, headers)) { r ->
                    if (r.code != (if (p.from >= 0) 206 else 200)) throw Refused(r.code)
                    val b = r.body!!.bytes()
                    if (p.from >= 0 && b.size.toLong() != p.to - p.from + 1) throw IOException("Got ${b.size} bytes of ${p.to - p.from + 1}")
                    b
                }
            } catch (e: IOException) {
                check()
                // an address that is refused stays refused: the next try looks it up again
                if (++tried >= TRIES || e is Refused && e.code in 400..499) throw e
                delay(1000L * tried * tried)
            }
        }
    }

    /** The site answered, but not with the piece. */
    class Refused(val code: Int) : IOException("HTTP $code")

    private fun request(p: Piece, headers: Map<String, String>) = Request.Builder().url(p.url)
        .apply { headers.forEach { (k, v) -> header(k, v) }; if (p.from >= 0) header("Range", "bytes=${p.from}-${p.to}") }.build()

    /** How long the file at [url] is. */
    suspend fun sizeOf(url: String, http: OkHttpClient, headers: Map<String, String> = emptyMap()): Long =
        http.read(request(Piece(url, 0, 0), headers)) { r ->
            r.header("Content-Range")?.substringAfterLast('/')?.toLongOrNull()?.takeIf { r.code == 206 && it > 0 }
                ?: throw IOException("HTTP ${r.code}: size unknown")
        }

    suspend fun text(url: String, http: OkHttpClient): Pair<String, String> =
        http.read(Request.Builder().url(url).build()) { r ->
            if (!r.isSuccessful) throw IOException("HTTP ${r.code} for a playlist")
            r.request.url.toString() to r.body!!.string()
        }

    suspend fun bytes(url: String, http: OkHttpClient): ByteArray =
        http.read(Request.Builder().url(url).build()) { r -> if (!r.isSuccessful) throw Refused(r.code); r.body!!.bytes() }

    /** Like execute(), but ends at once when the download is cancelled. */
    private suspend fun <T> OkHttpClient.read(request: Request, use: (Response) -> T): T =
        suspendCancellableCoroutine { c: CancellableContinuation<T> ->
            val call = newCall(request)
            c.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) { c.resumeWithException(e) }
                override fun onResponse(call: Call, response: Response) {
                    val got = try { response.use(use) } catch (e: Throwable) { c.resumeWithException(e); return }
                    c.resume(got)
                }
            })
        }
}

/** HLS playlists, read as far as the sites here use them. */
internal object Hls {
    class Variant(val url: String, val height: Int, val bandwidth: Long, val audioUrl: String?)

    private val ATTRIBUTE = Regex("""([A-Z0-9-]+)=("[^"]*"|[^,]*)""")
    internal fun attributes(line: String) = ATTRIBUTE.findAll(line.substringAfter(':')).associate { it.groupValues[1] to it.groupValues[2].trim('"') }
    internal fun resolve(base: String, link: String) = base.toHttpUrl().resolve(link)?.toString() ?: link

    /** The sizes a master playlist offers; empty when it is a list of pieces itself. */
    fun variants(playlist: String, base: String): List<Variant> {
        val lines = playlist.lines().map { it.trim() }
        val sounds = lines.filter { it.startsWith("#EXT-X-MEDIA:") }.map(::attributes).filter { it["TYPE"] == "AUDIO" && it["URI"] != null }
        return lines.mapIndexedNotNull { i, line ->
            if (!line.startsWith("#EXT-X-STREAM-INF:")) return@mapIndexedNotNull null
            val link = lines.drop(i + 1).firstOrNull { it.isNotEmpty() && !it.startsWith("#") } ?: return@mapIndexedNotNull null
            val a = attributes(line)
            val group = sounds.filter { it["GROUP-ID"] == a["AUDIO"] }
            Variant(
                resolve(base, link), a["RESOLUTION"]?.substringAfter('x')?.toIntOrNull() ?: 0, a["BANDWIDTH"]?.toLongOrNull() ?: 0,
                (group.find { it["DEFAULT"] == "YES" } ?: group.firstOrNull())?.let { resolve(base, it.getValue("URI")) }
            )
        }
    }

    /** The largest picture up to [maxHeight], else the smallest there is. */
    fun pick(variants: List<Variant>, maxHeight: Int): Variant? {
        val pictures = variants.filter { it.height > 0 }.ifEmpty { variants }
        return pictures.filter { it.height <= maxHeight }.maxWithOrNull(compareBy({ it.height }, { -it.bandwidth }))
            ?: pictures.minWithOrNull(compareBy({ it.height }, { it.bandwidth }))
    }

    class Track(val pieces: List<Piece>, val seconds: Double)

    /** The pieces of one size, or null when they can't simply be put one after the other (encrypted, live, cut together). */
    fun track(playlist: String, base: String): Track? {
        val lines = playlist.lines().map { it.trim() }
        if ("#EXT-X-ENDLIST" !in lines || lines.any {
                it.startsWith("#EXT-X-KEY") && "METHOD=NONE" !in it || it.startsWith("#EXT-X-BYTERANGE") || it == "#EXT-X-DISCONTINUITY"
            }) return null
        val head = lines.filter { it.startsWith("#EXT-X-MAP:") }.map(::attributes)
        if (head.size > 1 || head.any { it["URI"] == null || it["BYTERANGE"] != null }) return null
        val links = head.map { it.getValue("URI") } + lines.filter { it.isNotEmpty() && !it.startsWith("#") }
        if (links.size == head.size) return null
        return Track(
            links.map { Piece(resolve(base, it)) },
            lines.filter { it.startsWith("#EXTINF:") }.sumOf { it.substringAfter(':').substringBefore(',').toDoubleOrNull() ?: 0.0 }
        )
    }

    /** The video behind [url] up to [maxHeight], or null when [track] can't read it. */
    suspend fun video(url: String, maxHeight: Int, http: OkHttpClient): VideoParts? {
        val (base, master) = Pieces.text(url, http)
        val all = variants(master, base)
        if (all.isEmpty()) return track(master, base)?.let { VideoParts(it.pieces, null, "hls", it.seconds) }
        val v = pick(all, maxHeight)!!
        val picture = Pieces.text(v.url, http).let { (b, t) -> track(t, b) } ?: return null
        val sound = v.audioUrl?.let { a -> Pieces.text(a, http).let { (b, t) -> track(t, b) } ?: return null }
        return VideoParts(picture.pieces, sound?.pieces, "hls${v.height}-${v.bandwidth}", picture.seconds)
    }
}

/**
 * Where videos are put together: in the app's own folder, named by the episode's address, so that the next try finds
 * what an interrupted one has got.
 */
internal class PieceStore(context: Context) {
    private val dir = File(context.getExternalFilesDir(null) ?: context.filesDir, "pieces")

    fun picture(url: String) = File(dir.apply { mkdirs() }, nameOf(url) + ".v")
    fun sound(url: String) = File(dir.apply { mkdirs() }, nameOf(url) + ".a")

    fun forget(url: String) { dir.listFiles { f -> f.name.startsWith(nameOf(url) + ".") }?.forEach { it.delete() } }

    /** Removes what belongs to none of the downloads still [wanted]; a running one keeps writing to its files. */
    fun clean(wanted: Collection<String>, nowMs: Long): Int {
        val names = wanted.map(::nameOf).toSet()
        return dir.listFiles().orEmpty().count { f ->
            f.name.substringBefore('.') !in names && nowMs - f.lastModified() >= StaleTempCleaner.STALE_AFTER_MS && f.delete()
        }
    }

    companion object {
        internal fun nameOf(url: String): String = java.util.UUID.nameUUIDFromBytes(url.toByteArray()).toString()
    }
}

/** How an episode is to be downloaded now. */
enum class Take {
    VIDEO, SOUND, WAIT;

    companion object {
        /** Automatic videos are saved as sound when less than this is free. */
        const val LOW_SPACE_BYTES = 10_000_000_000L

        /**
         * [byHand]: the user asked for it, [video]: as a video, or it has been started as one. A video waits for Wi-Fi;
         * an automatic download that hasn't started yet is sound on mobile data.
         */
        fun of(byHand: Boolean, video: Boolean, wanted: Boolean, wifi: Boolean, roomy: Boolean): Take = when {
            byHand -> if (!video) SOUND else if (wifi) VIDEO else WAIT
            !wanted || !roomy -> SOUND
            wifi -> VIDEO
            video -> WAIT
            else -> SOUND
        }
    }
}
