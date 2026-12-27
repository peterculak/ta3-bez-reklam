package com.ta3.downloader

import kotlinx.coroutines.delay
import okhttp3.OkHttpClient
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/** A piece of a live playlist. [key]: the address of its AES-128 key, null when it is plain; [head]: what has to stand before it (MP4 pieces). */
internal class LivePiece(val number: Long, val url: String, val seconds: Double, val key: String?, val iv: ByteArray, val head: String?) {
    /** The same piece under another address of the stream (its path can carry a new token) has the same name. */
    val name get() = "$number ${url.substringBefore('?').substringAfterLast('/')}"
}

/** A live playlist as it is now: the last few pieces, and how long one is at most. */
internal class LiveList(val pieces: List<LivePiece>, val target: Double) {
    companion object {
        /** Throws for a stream locked in a way this can't open. */
        fun parse(playlist: String, base: String): LiveList {
            var number = 0L
            var target = 4.0
            var seconds = 0.0
            var key: String? = null
            var iv: ByteArray? = null
            var head: String? = null
            val pieces = mutableListOf<LivePiece>()
            for (line in playlist.lines().map { it.trim() }) when {
                line.startsWith("#EXT-X-MEDIA-SEQUENCE:") -> number = line.substringAfter(':').toLongOrNull() ?: 0L
                line.startsWith("#EXT-X-TARGETDURATION:") -> target = line.substringAfter(':').toDoubleOrNull() ?: target
                line.startsWith("#EXTINF:") -> seconds = line.substringAfter(':').substringBefore(',').toDoubleOrNull() ?: 0.0
                line.startsWith("#EXT-X-MAP:") -> head = Hls.attributes(line)["URI"]?.let { Hls.resolve(base, it) }
                line.startsWith("#EXT-X-KEY:") -> {
                    val a = Hls.attributes(line)
                    when (a["METHOD"]) {
                        "NONE" -> { key = null; iv = null }
                        "AES-128" -> {
                            key = a["URI"]?.let { Hls.resolve(base, it) } ?: throw IOException("A key without an address")
                            iv = a["IV"]?.let(::hex)
                        }
                        else -> throw IOException("Locked with ${a["METHOD"]}")
                    }
                }
                line.isNotEmpty() && !line.startsWith("#") -> {
                    pieces += LivePiece(number, Hls.resolve(base, line), seconds, key, iv ?: numbered(number), head)
                    number++
                }
            }
            return LiveList(pieces, target)
        }

        private fun hex(text: String): ByteArray {
            val digits = text.removePrefix("0x").removePrefix("0X").padStart(32, '0')
            return ByteArray(16) { digits.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
        }

        /** Without an IV of its own a piece uses its number. */
        private fun numbered(number: Long) = ByteArray(16) { if (it < 8) 0 else (number shr ((15 - it) * 8)).toByte() }
    }
}

/**
 * Records a live HLS stream as it comes, one piece after the other, onto the end of [picture] (with the sound in it, or the
 * sound alone in [sound] where the stream has it apart, as JOJ's). Every piece is on the phone as soon as it is here, so whatever
 * stops the recording, what was recorded stays. The sites keep only the last 12 to 20 seconds: a longer break is a gap.
 */
internal class LiveTape(private val picture: File, private val sound: File, private val maxHeight: Int) {
    /** What is recorded already, also after the app was closed in the middle: nothing is recorded twice. */
    private val note = File(picture.path + ".seen")
    private val seen = LinkedHashSet<String>(runCatching { note.readLines() }.getOrDefault(emptyList()))
    private val keys = HashMap<String, ByteArray>()
    private val heads = HashMap<File, String>()

    /**
     * Records from the stream at [address] while [going]. Throws when it doesn't go on (the address ran out, no connection, no
     * new pieces): call it again with a new address and it carries on. [check] throws to stop; [onPiece] gets the seconds of each.
     */
    suspend fun run(address: String, http: OkHttpClient, going: () -> Boolean, check: () -> Unit = {}, onPiece: (Double) -> Unit) {
        val (base, master) = Pieces.text(address, http)
        val size = Hls.pick(Hls.variants(master, base), maxHeight)
        val tracks = listOfNotNull((size?.url ?: address) to picture, size?.audioUrl?.let { it to sound })
        var last = System.nanoTime()
        while (going()) {
            var pause = 2_000L
            for ((url, file) in tracks) {
                check()
                val list = Pieces.text(url, http).let { (b, t) -> LiveList.parse(t, b) }
                pause = (list.target * 500).toLong().coerceIn(1_000, 3_000)
                for (p in list.pieces) {
                    val name = "${file.name} ${p.name}"
                    if (name in seen) continue
                    val bytes = read(p, http, check)
                    if (bytes != null) {
                        FileOutputStream(file, true).use { out ->
                            if (p.head != null && heads[file] != p.head) {
                                out.write(Pieces.bytes(p.head, http))
                                heads[file] = p.head
                            }
                            out.write(bytes)
                        }
                        last = System.nanoTime()
                        if (file == picture) onPiece(p.seconds)
                    }
                    seen += name
                    if (seen.size > 100) seen.remove(seen.first())
                    runCatching { note.writeText(seen.joinToString("\n")) }
                }
            }
            if (System.nanoTime() - last > QUIET_NS) throw IOException("No new pieces")
            delay(pause)
        }
    }

    /** The piece, open; null when the site no longer has it. */
    private suspend fun read(p: LivePiece, http: OkHttpClient, check: () -> Unit): ByteArray? {
        var tried = 0
        while (true) {
            check()
            try {
                val bytes = Pieces.bytes(p.url, http)
                if (p.key == null) return bytes
                val key = keys[p.key] ?: Pieces.bytes(p.key, http).also { if (keys.size > 20) keys.clear(); keys[p.key] = it }
                return Cipher.getInstance("AES/CBC/PKCS5Padding").run {
                    init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(p.iv))
                    doFinal(bytes)
                }
            } catch (e: Pieces.Refused) {
                if (e.code == 404 || e.code == 410) return null
                throw e
            } catch (e: IOException) {
                check()
                if (++tried >= 3) throw e
                delay(500L * tried)
            } catch (e: java.security.GeneralSecurityException) {
                throw IOException("Can't open a piece: ${e.message}")
            }
        }
    }

    private companion object { const val QUIET_NS = 20_000_000_000L }
}
