package com.ta3.downloader

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.media.MediaMetadataRetriever
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * How downloads are organised in music apps (YouTube Music, ...): artist = channel (TA3, STVR, .týždeň, JOJ, JOJ24,
 * YouTube), album = show, and every episode of a show carries the show's cover. Everything is derived from the
 * config (built-in shows, channels the user added, the JOJ show list) and, for files the config doesn't know, from
 * the folder they are in. Nothing per show is listed here.
 */
object MusicLibrary {
    private const val TAG = "MusicLibrary"
    /** Bump when the look of the covers or the tagging changes: every file is then redone once. */
    private const val VERSION = 1
    const val SIZE = 720
    private const val BACKGROUND_COLOR = 0xFF0B1F4D.toInt()

    /** Where a file belongs. [channelLogo]: drawable id (Int) or address (String); [coverUrl]: the show's own picture. */
    data class Placement(val artist: String, val album: String, val channelLogo: Any?, val coverUrl: String?) {
        /** Stored with the download; a different key means the file's tags or cover are out of date. */
        val key get() = "$VERSION|$artist|$album|$coverUrl"
    }

    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    fun isEmbeddable(file: File): Boolean = file.extension.lowercase() in setOf("m4a", "mp3")

    /** Where the episodes of [showName] (as stored with the download) belong. [file] helps for shows the config doesn't know. */
    suspend fun placementFor(context: Context, showName: String, file: File?): Placement {
        configured(context, showName)?.let { return it }
        // Not in the config (a channel since retired or renamed, a recovered file): the show is the album name already in
        // the file; if a show in the config has that name it is that show, otherwise the top download folder is the channel
        val album = file?.let { tag(it, MediaMetadataRetriever.METADATA_KEY_ALBUM) } ?: showName
        configuredShowNames().firstNotNullOfOrNull { (name, display) -> if (display == album) configured(context, name) else null }
            ?.let { return it }
        val downloads = android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS)
        val top = file?.let { generateSequence(it.parentFile) { d -> d.parentFile }.firstOrNull { d -> d.parentFile == downloads }?.name }
        return Placement(top ?: showName, album, null, null)
    }

    private fun configuredShowNames(): List<Pair<String, String>> =
        TA3_SHOWS.map { it.name to it.displayName } + STVR_SHOWS.map { it.name to it.displayName } +
            TYZDEN_SHOWS.map { it.name to it.displayName } +
            CustomChannelManager.getAllYouTubeChannels().map { it.name to it.displayName }

    private suspend fun configured(context: Context, showName: String): Placement? {
        TA3_SHOWS.find { it.name == showName }?.let { return Placement("TA3", it.displayName, R.drawable.logo_ta3, null) }
        STVR_SHOWS.find { it.name == showName }?.let { return Placement("STVR", it.displayName, R.drawable.logo_stvr, null) }
        TYZDEN_SHOWS.find { it.name == showName }?.let { return Placement(".týždeň", it.displayName, ChannelLogos.TYZDEN, null) }
        CustomChannelManager.getAllYouTubeChannels().find { it.name == showName }?.let { ch ->
            return if (Joj24Scraper.handles(ch)) Placement("JOJ24", ch.displayName, R.drawable.logo_joj24, null)
            // on YouTube every channel is its own album, with the channel's picture as the cover
            else Placement("YouTube", ch.displayName, R.drawable.logo_youtube, channelAvatar(context, ch.channelUrl))
        }
        // JOJ shows: episode.showName is the show title from the joj.sk show list, which also has the poster
        JojShowCache.load(context)?.shows?.find { it.title == showName }?.let {
            // the list carries a small resized copy ("/r150x230n/<id>"); the same address without it is the original
            return Placement("JOJ", it.title, null, it.posterUrl?.replace(Regex("""/r\d+x\d+[a-z]?/"""), "/"))
        }
        return null
    }

    private fun tag(file: File, key: Int): String? = try {
        val r = MediaMetadataRetriever()
        try { r.setDataSource(file.absolutePath); r.extractMetadata(key)?.takeIf { it.isNotBlank() } } finally { r.release() }
    } catch (_: Exception) { null }

    fun hasCover(file: File): Boolean = try {
        val r = MediaMetadataRetriever()
        try { r.setDataSource(file.absolutePath); r.embeddedPicture != null } finally { r.release() }
    } catch (_: Exception) { false }

    // ---- channel pictures (YouTube avatars), remembered on disk for a month ----

    private data class Avatar(val url: String?, val fetchedAt: Long)
    private val avatars = ConcurrentHashMap<String, Avatar>()
    private const val AVATAR_MAX_AGE_MS = 30L * 24 * 60 * 60 * 1000

    private fun avatarFile(context: Context) = File(context.filesDir, "channel_avatars.json")

    private suspend fun channelAvatar(context: Context, channelUrl: String): String? = withContext(Dispatchers.IO) {
        if (avatars.isEmpty()) try {
            val type = object : TypeToken<Map<String, Avatar>>() {}.type
            Gson().fromJson<Map<String, Avatar>>(avatarFile(context).readText(), type)?.let { avatars.putAll(it) }
        } catch (_: Exception) {}
        val known = avatars[channelUrl]
        if (known?.url != null && System.currentTimeMillis() - known.fetchedAt < AVATAR_MAX_AGE_MS) return@withContext known.url
        val fresh = try {
            YouTubeScraper.ensureInitialized()
            val info = org.schabi.newpipe.extractor.channel.ChannelInfo.getInfo(
                org.schabi.newpipe.extractor.ServiceList.YouTube, channelUrl)
            // the address ends in a size ("=s160-c-k-..."); YouTube serves any size asked for
            info.avatars.maxByOrNull { it.height }?.url?.replace(Regex("""=s\d+(-[^/]*)?$"""), "=s900")
        } catch (e: Exception) {
            AppLogger.w(TAG, "Channel picture not available for $channelUrl: ${e.message}")
            null
        }
        if (fresh == null) return@withContext known?.url // offline: the old one is still good
        avatars[channelUrl] = Avatar(fresh, System.currentTimeMillis())
        try { avatarFile(context).writeText(Gson().toJson(avatars)) } catch (_: Exception) {}
        fresh
    }

    // ---- covers ----

    private fun download(url: String): Bitmap? = try {
        http.newCall(Request.Builder().url(url).header("User-Agent", "Mozilla/5.0").build()).execute().use { r ->
            if (!r.isSuccessful) null else r.body?.bytes()?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
        }
    } catch (e: Exception) {
        AppLogger.d(TAG, "Picture fetch failed ($url): ${e.message}")
        null
    }

    private fun logoBitmap(context: Context, logo: Any?): Bitmap? = when (logo) {
        is Int -> BitmapFactory.decodeResource(context.resources, logo)
        is String -> download(logo)
        else -> null
    }

    /**
     * The show's cover: its own picture when it has one (a square one as is, any other shape whole over a blurred copy
     * of itself), otherwise the channel logo with the show name, which keeps every show's cover different.
     */
    fun render(picture: Bitmap?, channelLogo: Bitmap?, artist: String, album: String): Bitmap {
        val out = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        val smooth = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        if (picture != null) {
            val ratio = picture.width.toFloat() / picture.height
            if (ratio in 0.9f..1.1f) {
                c.drawBitmap(picture, null, Rect(0, 0, SIZE, SIZE), smooth)
            } else {
                val side = minOf(picture.width, picture.height)
                val square = Bitmap.createBitmap(picture, (picture.width - side) / 2, (picture.height - side) / 2, side, side)
                c.drawBitmap(Bitmap.createScaledBitmap(square, 24, 24, true), null, Rect(0, 0, SIZE, SIZE), smooth)
                c.drawColor(Color.argb(150, 0, 0, 0))
                val w = if (ratio > 1) SIZE else (SIZE * ratio).toInt()
                val h = if (ratio > 1) (SIZE / ratio).toInt() else SIZE
                c.drawBitmap(picture, null, Rect((SIZE - w) / 2, (SIZE - h) / 2, (SIZE + w) / 2, (SIZE + h) / 2), smooth)
            }
            return out
        }
        c.drawColor(BACKGROUND_COLOR)
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; typeface = Typeface.DEFAULT_BOLD; textAlign = Paint.Align.CENTER }
        if (channelLogo != null) {
            val h = 200
            val w = (h.toFloat() * channelLogo.width / channelLogo.height).toInt().coerceAtMost(SIZE - 160)
            val hh = (w.toFloat() * channelLogo.height / channelLogo.width).toInt()
            c.drawBitmap(channelLogo, null, Rect((SIZE - w) / 2, 110, (SIZE + w) / 2, 110 + hh), smooth)
        } else {
            text.color = 0xFFFFC233.toInt()
            fit(text, artist, SIZE - 160f, 110f)
            c.drawText(artist, SIZE / 2f, 240f, text)
            text.color = Color.WHITE
        }
        // the show name, on up to three lines, as large as fits
        val lines = wrap(album, text, SIZE - 80f, 96f)
        val lineH = text.textSize * 1.15f
        var y = 470f - (lines.size - 1) * lineH / 2 + text.textSize / 3
        for (l in lines) { c.drawText(l, SIZE / 2f, y, text); y += lineH }
        return out
    }

    private fun fit(p: Paint, s: String, width: Float, maxSize: Float) {
        p.textSize = maxSize
        val w = p.measureText(s)
        if (w > width) p.textSize = maxSize * width / w
    }

    /** Splits [s] into at most 3 lines that fit [width], shrinking the text from [maxSize] until they do. */
    private fun wrap(s: String, p: Paint, width: Float, maxSize: Float): List<String> {
        var size = maxSize
        while (true) {
            p.textSize = size
            val lines = mutableListOf<String>()
            var cur = ""
            for (word in s.split(' ')) {
                val next = if (cur.isEmpty()) word else "$cur $word"
                if (p.measureText(next) <= width || cur.isEmpty()) cur = next else { lines.add(cur); cur = word }
            }
            if (cur.isNotEmpty()) lines.add(cur)
            if ((lines.size <= 3 && lines.all { p.measureText(it) <= width }) || size < 30f) return lines
            size -= 6f
        }
    }

    /** Rendered covers of this run, by placement key, so a show's picture is fetched and drawn once. */
    private val covers = ConcurrentHashMap<String, File>()

    private fun coverFor(context: Context, p: Placement): File? {
        covers[p.key]?.takeIf { it.isFile }?.let { return it }
        val picture = p.coverUrl?.let { download(it) }
        if (p.coverUrl != null && picture == null) return null // the show has a picture but it's unreachable now: try later
        val bmp = render(picture, if (picture == null) logoBitmap(context, p.channelLogo) else null, p.artist, p.album)
        val f = File(context.cacheDir, "album_${p.key.hashCode()}.jpg")
        f.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        covers[p.key] = f
        return f
    }

    /**
     * Sets the file's artist and album and puts the show's cover in, in place, keeping the modification time.
     * Returns the placement key on success (to store with the download), null when nothing changed. Never throws.
     */
    suspend fun apply(context: Context, audio: File, p: Placement): String? = withContext(Dispatchers.IO) {
        if (!audio.isFile || !isEmbeddable(audio)) return@withContext null
        val tmp = File(audio.parentFile, "${audio.name}.${System.nanoTime()}.cover.tmp")
        try {
            val cover = coverFor(context, p) ?: return@withContext null
            val muxer = if (audio.extension.lowercase() == "mp3") "-f mp3 -id3v2_version 3" else "-f ipod"
            fun q(s: String) = s.replace("\"", "'")
            val modified = audio.lastModified()
            if (tmp.exists()) tmp.delete()
            val session = com.arthenica.ffmpegkit.FFmpegKit.execute(
                "-y -i \"${audio.absolutePath}\" -i \"${cover.absolutePath}\" -map 0:a -map 1:v -c copy -map_metadata 0 " +
                    "-metadata artist=\"${q(p.artist)}\" -metadata album_artist=\"${q(p.artist)}\" -metadata album=\"${q(p.album)}\" " +
                    "-disposition:v:0 attached_pic $muxer \"${tmp.absolutePath}\""
            )
            if (!com.arthenica.ffmpegkit.ReturnCode.isSuccess(session.returnCode) || tmp.length() < audio.length() / 2 ||
                !DownloadManager.isPlayable(tmp)) {
                AppLogger.w(TAG, "Tagging failed for ${audio.name}: ${session.returnCode}, ${tmp.length()} bytes")
                return@withContext null
            }
            // rename replaces the original in one step; if it can't, the original stays as it was (never deleted here)
            if (!tmp.renameTo(audio)) {
                AppLogger.w(TAG, "Tagging failed for ${audio.name}: could not replace the file")
                return@withContext null
            }
            audio.setLastModified(modified)
            p.key
        } catch (e: Exception) {
            AppLogger.w(TAG, "Tagging failed for ${audio.name}: ${e.message}")
            null
        } finally {
            if (tmp.exists()) tmp.delete()
        }
    }
}
