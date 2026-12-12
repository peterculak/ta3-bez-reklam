package com.ta3.downloader.player

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.ta3.downloader.AppLogger
import com.ta3.downloader.DownloadManager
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
 * Hands files on the phone to the TV over the Wi-Fi, while casting only. A file's address holds a random code, so
 * nothing else on the network finds it, and nothing but the files given to [share] can be had.
 */
internal class TvFiles(private val context: Context) {
    private var server: ServerSocket? = null
    private val files = ConcurrentHashMap<String, File>()

    /** The address the TV gets [file] at; the one shared before it stays, others are withdrawn. */
    @Synchronized
    fun share(file: File): String {
        val ip = wifiAddress() ?: throw Exception("The phone is not on Wi-Fi")
        val running = server?.takeIf { !it.isClosed && it.inetAddress == ip } ?: start(ip)
        val code = files.entries.firstOrNull { it.value == file }?.key ?: UUID.randomUUID().toString().also { code ->
            while (files.size > 1) files.keys.firstOrNull()?.let(files::remove)
            files[code] = file
        }
        return "http://${ip.hostAddress}:${running.localPort}/$code.${file.extension}"
    }

    @Synchronized
    fun close() {
        try { server?.close() } catch (_: Exception) {}
        server = null
        files.clear()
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
        val file = request.getOrNull(1)?.removePrefix("/")?.substringBefore('?')?.substringBeforeLast('.')?.let { files[it] }
        when {
            file == null || !file.exists() -> head(out, "404 Not Found", listOf("Content-Length: 0"))
            method == "OPTIONS" -> head(out, "204 No Content", emptyList())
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

    private fun head(out: OutputStream, status: String, lines: List<String>) {
        val all = listOf("HTTP/1.1 $status") + lines + listOf(
            "Accept-Ranges: bytes", "Access-Control-Allow-Origin: *", "Access-Control-Allow-Headers: Range, Content-Type",
            "Access-Control-Expose-Headers: Content-Range, Content-Length, Accept-Ranges", "Connection: close"
        )
        out.write((all.joinToString("\r\n") + "\r\n\r\n").toByteArray(Charsets.ISO_8859_1))
    }

    companion object {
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
 * YouTube videos fetched for the TV, which can't get them from YouTube itself. Kept apart from the listener's own
 * downloads (a sound file stays as it is), only the last few, and cleared when the app starts.
 */
internal object TvVideos {
    private const val KEEP = 3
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
