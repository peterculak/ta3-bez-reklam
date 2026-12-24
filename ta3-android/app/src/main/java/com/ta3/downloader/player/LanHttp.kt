package com.ta3.downloader.player

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import java.io.File
import java.io.OutputStream
import java.io.RandomAccessFile
import java.net.Inet4Address
import java.net.InetAddress
import java.net.Socket
import java.net.URLDecoder

/**
 * The few pieces of HTTP the phone speaks to TVs on the home Wi-Fi: casting ([TvFiles]) and the downloads shared with
 * the TV apps ([com.ta3.downloader.LanShare]). One request per connection; files answer Range requests, so they seek.
 */
internal object LanHttp {
    class Request(val method: String, val path: String, val query: Map<String, String>, val range: String?)

    /** The request line and the headers that matter, or null when the other side hung up first. */
    fun read(socket: Socket): Request? {
        val reader = socket.getInputStream().bufferedReader(Charsets.ISO_8859_1)
        val line = reader.readLine()?.split(" ") ?: return null
        var range: String? = null
        while (true) {
            val h = reader.readLine() ?: break
            if (h.isEmpty()) break
            if (h.startsWith("Range:", ignoreCase = true)) range = h.substringAfter(':').trim()
        }
        val target = line.getOrNull(1) ?: "/"
        val query = target.substringAfter('?', "").split('&').filter { '=' in it }.associate {
            fun d(s: String) = try { URLDecoder.decode(s, "UTF-8") } catch (_: Exception) { s }
            d(it.substringBefore('=')) to d(it.substringAfter('='))
        }
        return Request(line[0], target.substringBefore('?'), query, range)
    }

    /** The status line and [lines], plus what every answer carries: ranges, CORS (the LG TV insists on it), one request per connection. */
    fun head(out: OutputStream, status: String, lines: List<String>) {
        val all = listOf("HTTP/1.1 $status") + lines + listOf(
            "Accept-Ranges: bytes", "Access-Control-Allow-Origin: *", "Access-Control-Allow-Methods: GET, HEAD, OPTIONS",
            "Access-Control-Allow-Headers: Range, Content-Type",
            "Access-Control-Expose-Headers: Content-Range, Content-Length, Accept-Ranges", "Connection: close"
        )
        out.write((all.joinToString("\r\n") + "\r\n\r\n").toByteArray(Charsets.ISO_8859_1))
    }

    fun text(out: OutputStream, method: String, status: String, mime: String, body: String, more: List<String> = emptyList()) {
        val bytes = body.toByteArray()
        head(out, status, listOf("Content-Type: $mime", "Content-Length: ${bytes.size}") + more)
        if (method == "GET") out.write(bytes)
    }

    fun empty(out: OutputStream, status: String) = head(out, status, listOf("Content-Length: 0"))

    /** [file] as GET/HEAD asked for it, the part [range] names (206) or whole (200). */
    fun file(out: OutputStream, method: String, file: File?, range: String?, mime: String? = null, more: List<String> = emptyList()) {
        if (file == null || !file.exists()) { empty(out, "404 Not Found"); return }
        if (method != "GET" && method != "HEAD") { empty(out, "405 Method Not Allowed"); return }
        val size = file.length()
        val span = rangeOf(range, size)
        if (span == null) { head(out, "416 Range Not Satisfiable", listOf("Content-Range: bytes */$size", "Content-Length: 0")); return }
        head(
            out, if (range != null) "206 Partial Content" else "200 OK",
            listOfNotNull(
                "Content-Type: ${mime ?: mimeOf(file)}", "Content-Length: ${span.last - span.first + 1}",
                if (range != null) "Content-Range: bytes ${span.first}-${span.last}/$size" else null
            ) + more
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

    /** The phone's own address on the Wi-Fi (not a VPN's, which the TV can't reach); null off Wi-Fi. */
    fun wifiAddress(context: Context): InetAddress? {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        @Suppress("DEPRECATION")
        return cm.allNetworks.firstNotNullOfOrNull { n ->
            val caps = cm.getNetworkCapabilities(n) ?: return@firstNotNullOfOrNull null
            if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) null
            else cm.getLinkProperties(n)?.linkAddresses?.map { it.address }?.firstOrNull { it is Inet4Address }
        }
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
