package com.ta3.downloader

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.withLock
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

class DownloadManager(private val context: Context) {

    private val gson = Gson()
    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(120, TimeUnit.SECONDS)
        .build()

    companion object {
        const val MAX_MANUAL_ATTEMPTS = 5

        /**
         * Whether an interrupted download should be retried. Downloads the user asked for are retried (a few times)
         * whatever the date, because the user wants that exact episode. Background downloads only fetch episodes from
         * the catch-up window (see AutoDownloadWorker.catchUpDates), so a leftover older than that is dropped. A video
         * may have waited for Wi-Fi longer, while the checks went on over mobile data: those since [videosSince] stay.
         */
        fun shouldRetryPending(p: PendingDownload, acceptedDates: Set<String>, videosSince: String? = null): Boolean =
            if (p.source == "manual" || p.source == SCROLL_SOURCE) p.attemptCount < MAX_MANUAL_ATTEMPTS
            else p.date in acceptedDates || p.video && videosSince != null && p.date >= videosSince

        /** The same for every address of one episode: Markíza lists some under two, with the same number in both. */
        internal fun recordingKey(url: String): String =
            if (MarkizaScraper.isEpisodeUrl(url)) episodeIdOf(url).takeIf { it > 0 }?.let { "markiza:$it" } ?: url else url

        /** The video of [episode] is among [registry]: a sound-only copy (an mp3 of the same recording) doesn't count. [want]: its file-name form. */
        internal fun hasVideoIn(registry: List<DownloadedFile>, episode: Episode, want: String): Boolean {
            val key = recordingKey(episode.url)
            return registry.any {
                it.localPath.endsWith(".mp4", ignoreCase = true) &&
                    (recordingKey(it.episodeUrl) == key || (it.showName == episode.showName && File(it.localPath).nameWithoutExtension == want))
            }
        }

        /** The file is sound (m4a, mp3), not a video. */
        internal fun isSound(entry: DownloadedFile) = !entry.localPath.endsWith(".mp4", ignoreCase = true)

        /** A file recovered from disk after a reinstall: the registry knows no address for it. */
        private fun isRecovered(entry: DownloadedFile) = entry.episodeUrl.startsWith("file://")

        /** The names a file of [episode] can have: sound and videos are named alike, YouTube's by their own rule. */
        internal fun fileNamesOf(episode: Episode): Set<String> = setOf(
            safeFileTitle(episode.title), youtubeFileName(episode.title, episode.url), "${youtubeFileName(episode.title, episode.url)}_${youtubeId(episode.url)}"
        )

        /** File-name form of a title, shared by every downloader so a file can be matched back to its episode. */
        internal fun safeFileTitle(title: String) = title
            .replace(Regex("[^a-zA-Z0-9áäčďéíľĺňóôŕšťúýžÁÄČĎÉÍĽĹŇÓÔŔŠŤÚÝŽ ._-]"), "")
            .trim().replace(" ", "_").take(80)

        /** A download as the episode it is of. */
        internal fun episodeOf(entry: DownloadedFile) =
            Episode(title = entry.title, date = entry.date, time = entry.time.orEmpty(), url = entry.episodeUrl, showName = entry.showName, thumbnailUrl = entry.thumbnailUrl)

        /**
         * A recovered file is an episode's sound only when it is an m4a (what a video's source saves as sound; an mp3 is a
         * podcast of its own, as .týždeň's) of the same show and name.
         */
        private fun sameRecovered(sound: DownloadedFile, show: String, names: Set<String>) =
            sound.localPath.endsWith(".m4a", ignoreCase = true) && sound.showName == show && File(sound.localPath).nameWithoutExtension in names

        /** The sound copy of [episode] in [registry]: saved under its address, or recovered from disk by show and file name. */
        internal fun soundCopyOf(registry: List<DownloadedFile>, episode: Episode): DownloadedFile? {
            val key = recordingKey(episode.url)
            val names = fileNamesOf(episode)
            return registry.firstOrNull { isSound(it) && recordingKey(it.episodeUrl) == key }
                ?: registry.firstOrNull { isSound(it) && isRecovered(it) && sameRecovered(it, episode.showName, names) }
        }

        /** The sound copy a recovered file is of [episode], for matching a feed's episode with it. */
        internal fun recoveredCopyOf(registry: List<DownloadedFile>, episode: Episode): DownloadedFile? {
            val names = fileNamesOf(episode)
            return registry.firstOrNull { isSound(it) && isRecovered(it) && sameRecovered(it, episode.showName, names) }
        }

        /**
         * The sound copies that [video] replaces: of the same recording, or recovered from disk (on either side) with the same
         * show and file name. Another address with the same name is another thing, as .týždeň's mp3 and its YouTube video.
         */
        internal fun soundCopiesOf(registry: List<DownloadedFile>, video: DownloadedFile): List<DownloadedFile> {
            val key = recordingKey(video.episodeUrl)
            val names = setOf(File(video.localPath).nameWithoutExtension)
            return registry.filter { s ->
                s.localPath != video.localPath && isSound(s) &&
                    (recordingKey(s.episodeUrl) == key || (isRecovered(s) || isRecovered(video)) && sameRecovered(s, video.showName, names))
            }
        }

        /** The sound copies in [registry] whose episode has its video there too: nothing is lost by removing them. */
        internal fun supersededSound(registry: List<DownloadedFile>): List<DownloadedFile> {
            val videos = registry.filter { !isSound(it) }
            return registry.filter { s -> isSound(s) && videos.any { v -> soundCopiesOf(listOf(s), v).isNotEmpty() } }
        }

        /** The source a video keeps from the sound copies it replaces: one made by hand stays so, one of unknown origin stays kept. */
        internal fun inheritedSource(replaced: List<DownloadedFile>, own: String?): String? = when {
            replaced.any { it.source == "manual" } -> "manual"
            replaced.any { it.source == null } -> null
            else -> own
        }

        /** The first day whose sound-only downloads get their video: as far back as videos are kept, at most [AutoDownloadWorker.MAX_CATCH_UP_DAYS]. */
        internal fun upgradeSince(today: String, autoDelete: Boolean, videoDays: Int): String {
            val days = if (autoDelete) videoDays.coerceIn(0, AutoDownloadWorker.MAX_CATCH_UP_DAYS) else AutoDownloadWorker.MAX_CATCH_UP_DAYS
            return java.time.LocalDate.parse(today).minusDays(days.toLong()).toString()
        }

        /**
         * Whether [sound], a sound-only download of [episode] (its own, or the feed's when it is a recovered file), should get its
         * video now. Reads nothing from the phone: [hasPicture] says whether the episode can have one, [noVideo] and [deleted] are
         * keys of episodes that have none or were removed.
         */
        internal fun shouldUpgrade(
            sound: DownloadedFile, episode: Episode, registry: List<DownloadedFile>, since: String, today: String,
            hasPicture: Boolean, noVideo: Set<String>, deleted: Set<String>
        ): Boolean {
            if (!isSound(sound)) return false
            // chosen as sound by hand: left alone
            if (!(sound.source == null || sound.source == "auto" || sound.wantsVideo == true)) return false
            if (episode.date < since || episode.date > today) return false
            if (!hasPicture) return false
            val key = recordingKey(episode.url)
            if (key in noVideo || key in deleted) return false
            return !hasVideoIn(registry, episode, File(sound.localPath).nameWithoutExtension)
        }

        /** After how many days an automatic download goes. */
        internal fun daysToKeep(entry: DownloadedFile, days: Int, videoDays: Int): Int =
            if (entry.localPath.endsWith(".mp4", ignoreCase = true)) videoDays else days

        /** Pictures are no larger than this: plenty on a phone, a fraction of the size. YouTube's are small at 720p. */
        private const val VIDEO_HEIGHT = 480
        private const val YOUTUBE_VIDEO_HEIGHT = 720

        /** One download of an episode at a time, whoever starts it. */
        private val underWay = java.util.concurrent.ConcurrentHashMap<String, kotlinx.coroutines.sync.Mutex>()

        /** A channel's name as a folder: without what a file system refuses. The app's own shows keep theirs unchanged. */
        internal fun folderName(show: String): String =
            show.replace(Regex("""[\\/:*?"<>|\p{Cntrl}]"""), " ").replace(Regex("""\s+"""), " ").trim(' ', '.').take(60).trim().ifBlank { ROOT_YOUTUBE }

        internal fun youtubeId(url: String) = url.substringAfter("v=", url.substringAfterLast('/')).takeWhile { it.isLetterOrDigit() || it == '-' || it == '_' }

        /** A video's title as a file name, in any alphabet; the video's id when nothing of the title can be used. */
        internal fun youtubeFileName(title: String, url: String): String =
            title.replace(Regex("""[^\p{L}\p{M}\p{N} ._-]"""), "").trim().replace(" ", "_").take(80)
                .takeIf { name -> name.any { it.isLetterOrDigit() } } ?: youtubeId(url)

        /**
         * True when auto-delete must leave [entry] alone. Auto-delete only ever removes downloads the app itself
         * labelled "auto". Everything the user downloaded by hand ("manual"), and everything of unknown origin
         * (no label: older entries, recovered files, retried pending downloads), is kept. With [keepYoutube] even
         * auto-downloaded YouTube videos are kept.
         */
        internal fun isProtectedFromAutoDelete(entry: DownloadedFile, keepYoutube: Boolean): Boolean {
            if (!isAutomatic(entry.source)) return true
            val isYouTube = entry.episodeUrl.contains("youtube.com") || entry.episodeUrl.contains("youtu.be") ||
                entry.localPath.contains("/YouTube/")
            return keepYoutube && isYouTube
        }

        /** True when the file is a readable audio or video file with a length (a killed download has none). */
        fun isPlayable(file: File): Boolean = try {
            val d = com.arthenica.ffmpegkit.FFprobeKit.getMediaInformation(file.absolutePath).mediaInformation?.duration
            (d?.toDoubleOrNull() ?: 0.0) > 0.0
        } catch (_: Exception) { false }

        // Where new downloads are written, under the public Download directory. Nothing scans these names: the folders
        // to look in come from the show config and the tracked downloads, see [knownFolders].
        /** Shared by every DownloadManager in the process (the app and the background workers each make their own). */
        private val musicTagMutex = kotlinx.coroutines.sync.Mutex()
        private val timesMutex = kotlinx.coroutines.sync.Mutex()

        /** Episodes being saved by watching that the user has since kept (by [recordingKey]). */
        private val keepWhenSaved = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

        const val ROOT_JOJ = "JOJ"
        const val ROOT_JOJ24 = "JOJ24"
        const val ROOT_YOUTUBE = "YouTube"
        const val ROOT_RECORDINGS = "Nahrávky"

        private const val TAG = "DownloadManager"
        // YouTube DASH init segment / bogus Content-Length when range metadata is wrong
        private const val YOUTUBE_INIT_SEGMENT_BYTES = 65536L
        private const val YOUTUBE_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"
        private val YOUTUBE_HEADERS = mapOf("User-Agent" to YOUTUBE_USER_AGENT, "Referer" to "https://www.youtube.com/")

        /** The length of a YouTube stream, which its address names. */
        private fun youtubeSize(url: String): Long? = Regex("[?&]clen=(\\d+)").find(url)?.groupValues?.get(1)?.toLongOrNull()
    }

    // Registry lives in internal storage (always accessible to this app)
    private val registryFile: File
        get() = File(context.filesDir, "downloads_registry.json")

    private val pendingRegistryFile: File
        get() = File(context.filesDir, "pending_downloads.json")

    /**
     * Persistent tombstone: URLs that were auto-deleted by cleanupOldDownloads.
     * The auto-downloader checks this set so the same episode is never silently
     * re-downloaded after it has been auto-wiped.
     * Manual downloads from the UI bypass this list intentionally.
     */
    private val deletedUrlsFile: File
        get() = File(context.filesDir, "deleted_episode_urls.json")

    /** Episodes (by [recordingKey]) that were asked for as a video and have none: their sound copy isn't tried again and again. */
    private val noVideoFile: File
        get() = File(context.filesDir, "no_video_episodes.json")

    private fun showDownloadDir(channel: ShowChannel, showName: String): File {
        val base = downloadsDir()
        return File(base, channel.show(showName)?.let(channel::folderOf) ?: "${channel.folder}/$showName").also { it.mkdirs() }
    }

    private fun jojDownloadDir(showName: String): File {
        val base = downloadsDir()
        return File(base, "$ROOT_JOJ/$showName").also { it.mkdirs() }
    }

    private fun prehrajDownloadDir(): File {
        val base = downloadsDir()
        return File(base, "Prehraj").also { it.mkdirs() }
    }

    private fun joj24DownloadDir(): File {
        val base = downloadsDir()
        return File(base, ROOT_JOJ24).also { it.mkdirs() }
    }

    private fun youtubeDownloadDir(showName: String): File {
        val base = downloadsDir()
        return File(base, "$ROOT_YOUTUBE/${folderName(showName)}").also { it.mkdirs() }
    }

    /** Where a YouTube video is saved; a channel's second video of the same name gets its id added. */
    private fun youtubeFile(episode: Episode, extension: String): File {
        val dir = youtubeDownloadDir(episode.showName)
        val name = youtubeFileName(episode.title, episode.url)
        val file = File(dir, "$name.$extension")
        val taken = loadRegistryInternal().any { it.localPath == file.absolutePath && it.episodeUrl != episode.url }
        return if (taken) File(dir, "${name}_${youtubeId(episode.url)}.$extension") else file
    }

    /**
     * A video with what looking its streams up has told: its time, and its date when it has none (one found in
     * Hľadať). Asks nothing.
     */
    private fun dated(e: Episode): Episode {
        val day = if (e.date.isNotBlank()) e else e.copy(date = YouTubeScraper.publishedOn(e.url) ?: java.time.LocalDate.now().toString())
        return BroadcastTimes.known(context, listOf(day)).single().also { if (it != e) DownloadStateTracker.whenFound(it) }
    }

    /** An episode whose list gave no broadcast time gets it from its page; without one it downloads all the same. */
    private suspend fun timed(e: Episode): Episode =
        if (!e.time.isBlank()) e
        else BroadcastTimes.fill(context, listOf(e)).single().also { if (it.time.isNotBlank()) DownloadStateTracker.whenFound(it) }

    private val registryMutex = kotlinx.coroutines.sync.Mutex()

    // ─── Registry ──────────────────────────────────────────────────────────────

    suspend fun loadRegistry(): List<DownloadedFile> = withContext(Dispatchers.IO) {
        registryMutex.withLock {
            loadRegistryInternal()
        }
    }

    private fun loadRegistryInternal(): List<DownloadedFile> {
        try {
            if (!registryFile.exists()) return emptyList()
            val type = object : TypeToken<List<DownloadedFile>>() {}.type
            return gson.fromJson<List<DownloadedFile>>(registryFile.readText(), type)
                ?.filter { File(it.localPath).exists() }  // auto-prune stale entries
                ?.sortedBy { it.episodeUrl.startsWith("file://") }  // real URL wins over a recovered stand-in
                ?.distinctBy { it.localPath }
                ?.sortedByDescending { it.downloadedAt }
                ?: emptyList()
        } catch (e: Exception) {
            return emptyList()
        }
    }

    /** Where downloads of a show from the config are saved (not created); null for a show the config doesn't list. */
    private fun configuredFolder(showName: String): File? {
        val base = downloadsDir()
        return when {
            channelOf(showName) != null -> channelOf(showName)!!.let { File(base, it.folderOf(it.show(showName)!!)) }
            else -> CustomChannelManager.known().find { it.name == showName }?.let {
                if (Joj24Scraper.handles(it)) File(base, ROOT_JOJ24) else File(base, "$ROOT_YOUTUBE/$showName")
            }
        }
    }

    /**
     * Every folder downloads live in, with the show they belong to (null when several shows share it): the folders
     * of every show in the config (built-in shows and channels, and channels the user added) plus the folders of
     * every tracked download (manual ones, JOJ shows, movies). No other place is looked at.
     */
    private fun knownFolders(registry: List<DownloadedFile>): List<Pair<File, String?>> {
        val shows = LinkedHashMap<String, MutableSet<String>>()
        val configured = SHOW_CHANNELS.flatMap { it.shows }.map { it.name } +
            CustomChannelManager.known().map { it.name }
        for (name in configured) configuredFolder(name)?.let { shows.getOrPut(it.path) { mutableSetOf() }.add(name) }
        for (f in registry) File(f.localPath).parentFile?.let { shows.getOrPut(it.path) { mutableSetOf() }.add(f.showName) }
        return shows.map { (path, names) -> File(path) to names.singleOrNull() }
    }

    /** The folders downloads live in (see [knownFolders]); StaleTempCleaner looks for abandoned partial files there. */
    fun downloadFolders(): List<File> = knownFolders(loadRegistryInternal()).map { it.first }

    /**
     * Where a download is written until it is complete: the same folder under a ".part.tmp" name (distinct from the ".tmp" the
     * YouTube download itself streams into), so a download that is
     * killed midway never looks like a finished file (StaleTempCleaner removes what is left).
     */
    private fun partFile(outFile: File) = File(outFile.parentFile, outFile.name + ".part.tmp")

    /** ffmpeg picks the format from the file name, which a ".tmp" name doesn't give. */
    private fun muxerFor(outFile: File) = when (outFile.extension.lowercase()) {
        "mp3" -> "-f mp3"
        "mp4" -> "-f mp4"
        else -> "-f ipod"
    }

    /**
     * Moves a finished download [part] into place as [outFile]. A file that can't be played is deleted and the download
     * fails, so it stays pending and is retried instead of being taken for a finished download.
     */
    private fun finish(part: File, outFile: File) {
        if (!isPlayable(part)) {
            val size = part.length()
            part.delete()
            throw Exception("Download produced an unreadable file ($size bytes)")
        }
        if (outFile.exists()) outFile.delete()
        if (part.renameTo(outFile)) return
        // renameTo fails on scoped storage when the part file's owner uid differs from the app's (the app was
        // reinstalled under a new uid, and "all files access" isn't granted): creating a new file works where
        // renaming doesn't, so copy the bytes across instead and leave the part for the stale-temp cleaner.
        try {
            part.inputStream().use { input ->
                java.io.FileOutputStream(outFile).use { output -> input.copyTo(output) }
            }
        } catch (e: Exception) {
            // The target may be a playable file from before a reinstall (owned by the old uid: undeletable and
            // unopenable for writing). It is this same episode by name, so keeping it beats failing forever.
            if (outFile.exists() && isPlayable(outFile)) {
                part.delete() // best effort, as above
                return
            }
            throw Exception("Could not move the finished download into place: ${e.message}")
        }
        if (!isPlayable(outFile)) {
            outFile.delete()
            throw Exception("Download produced an unreadable file (${outFile.length()} bytes after copying into place)")
        }
        part.delete() // best effort: on the same scoped-storage restriction this may fail too, and that is fine
    }

    /**
     * The registry lives in the app's private storage, so it is lost when the app is uninstalled, while the
     * audio files in Download/ survive. Re-register every audio file in the download folders (see [knownFolders])
     * that the registry doesn't know about. The original episode URL isn't recoverable, so a file:// URL stands in.
     * Returns how many files were added.
     */
    suspend fun recoverUntrackedFiles(): Int = withContext(Dispatchers.IO) {
        registryMutex.withLock {
            val registry = loadRegistryInternal().toMutableList()
            val known = registry.map { it.localPath }.toHashSet()
            val dateRegex = Regex("""\d{4}-\d{2}-\d{2}""")
            val fmt = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)
            var added = 0
            for ((dir, show) in knownFolders(registry)) {
                for (f in dir.listFiles { f -> f.isFile }.orEmpty()) {
                    if (f.extension.lowercase() !in setOf("m4a", "mp3", "mp4")) continue
                    if (f.absolutePath in known) continue
                    if (!isPlayable(f)) {
                        // left behind by a download that was killed midway: nothing can play it, so don't adopt it
                        AppLogger.w("DownloadManager", "Deleted unreadable leftover ${f.name} (${f.length()} bytes)")
                        f.delete()
                        continue
                    }
                    registry.add(DownloadedFile(
                        episodeUrl = "file://" + f.absolutePath,
                        title = f.nameWithoutExtension.replace('_', ' ').trim(),
                        date = dateRegex.find(f.name)?.value ?: fmt.format(java.util.Date(f.lastModified())),
                        showName = show ?: dir.name,
                        localPath = f.absolutePath,
                        fileSizeBytes = f.length(),
                        downloadedAt = f.lastModified()
                    ))
                    added++
                }
            }
            if (added > 0) {
                saveRegistryInternal(registry.sortedByDescending { it.downloadedAt })
                Log.i("DownloadManager", "Recovered $added untracked files from disk")
            }
            added
        }
    }

    private suspend fun saveRegistry(list: List<DownloadedFile>) = withContext(Dispatchers.IO) {
        registryMutex.withLock {
            saveRegistryInternal(list)
        }
    }

    private fun saveRegistryInternal(list: List<DownloadedFile>) {
        // an episode kept while watching was still saving it: it is saved as one made by hand
        val kept = if (keepWhenSaved.isEmpty()) list else list.map {
            if (it.source == SCROLL_SOURCE && keepWhenSaved.remove(recordingKey(it.episodeUrl))) it.copy(source = "manual") else it
        }
        registryFile.writeText(gson.toJson(kept))
        runCatching { com.ta3.downloader.widget.Widgets.refresh(context) }
    }

    /** Turns an episode saved by watching into a download by hand, with no fetching. False when there is none saved. */
    suspend fun keepCached(episodeUrl: String): Boolean = withContext(Dispatchers.IO) {
        registryMutex.withLock {
            val key = recordingKey(episodeUrl)
            val registry = loadRegistryInternal()
            if (registry.none { it.source == SCROLL_SOURCE && recordingKey(it.episodeUrl) == key }) return@withLock false
            saveRegistryInternal(registry.map { if (it.source == SCROLL_SOURCE && recordingKey(it.episodeUrl) == key) it.copy(source = "manual") else it })
            true
        }
    }

    /** The episode is still being saved by watching: keep it as one made by hand once it is in the registry. */
    fun keepWhenSaved(episodeUrl: String) { keepWhenSaved.add(recordingKey(episodeUrl)) }

    /**
     * True if the episode is registered by URL, or a file with its name already exists for the show
     * (covers files recovered from disk after a reinstall, whose original URL is unknown).
     */
    suspend fun isDownloaded(episode: Episode): Boolean {
        val want = safeFileTitle(episode.title)
        val key = recordingKey(episode.url)
        if (loadRegistry().any {
                recordingKey(it.episodeUrl) == key ||
                    (it.showName == episode.showName && File(it.localPath).nameWithoutExtension == want)
            }) return true
        // Registry lost (reinstall) and the files themselves unreadable to this uid, so recovery couldn't adopt
        // them: a finished file with this episode's name in a download folder still counts as downloaded, or the
        // worker would re-download it every run and fail overwriting it. Only a final name counts, never .part.tmp.
        return knownFolders(loadRegistryInternal()).any { (dir, _) ->
            dir.listFiles { f -> f.isFile && f.nameWithoutExtension == want && f.extension.lowercase() in setOf("m4a", "mp3", "mp4") }
                .orEmpty().any { it.length() > 0 }
        }
    }

    /** [episode]'s video is downloaded (see [hasVideoIn]). */
    suspend fun hasVideo(episode: Episode): Boolean = hasVideoIn(loadRegistry(), episode, safeFileTitle(episode.title))

    suspend fun isDownloaded(episodeUrl: String): Boolean {
        val entry = loadRegistry().find { it.episodeUrl == episodeUrl } ?: return false
        return File(entry.localPath).exists()
    }

    suspend fun deleteDownload(episodeUrl: String) = withContext(Dispatchers.IO) {
        registryMutex.withLock {
            val registry = loadRegistryInternal().toMutableList()
            val entry = registry.find { it.episodeUrl == episodeUrl } ?: return@withLock
            deletePhysicalFile(entry.localPath)
            Recordings.forgetFrame(context, episodeUrl)
            Cuts.forget(episodeUrl)
            registry.remove(entry)
            saveRegistryInternal(registry)
            // The user removed it on purpose: the auto-downloader (which now also looks back over missed days)
            // must not fetch it again. A manual download of the same episode still works.
            saveDeletedUrlsInternal(loadDeletedUrlsInternal() + episodeUrl)
        }
    }

    /**
     * Downloads made before pictures were stored get theirs from any freshly fetched episode list that shows the same
     * episode. Returns how many entries were updated.
     */
    suspend fun backfillThumbnails(episodes: List<Episode>): Int = withContext(Dispatchers.IO) {
        val thumbs = episodes.mapNotNull { e -> e.thumbnailUrl?.let { e.url to it } }.toMap()
        // broadcast times too: downloads saved before times were stored get theirs from the episode list
        // (of the same date: a YouTube list can put a video on another day than the download has)
        val times = episodes.mapNotNull { e -> e.time.takeIf { it.isNotBlank() }?.let { (e.url to e.date) to it } }.toMap()
        if (thumbs.isEmpty() && times.isEmpty()) return@withContext 0
        // Recovered entries (after a reinstall lost the registry) have a file:// URL instead of the episode's, so
        // they can only be matched back by show and file name: the name on disk is safeFileTitle(episode title).
        val thumbsByShowTitle = episodes.mapNotNull { e -> e.thumbnailUrl?.let { (e.showName to safeFileTitle(e.title)) to it } }.toMap()
        val thumbsByTitle = episodes.groupBy { safeFileTitle(it.title) }
            .mapNotNull { (title, list) -> list.singleOrNull()?.thumbnailUrl?.let { title to it } }.toMap()
        registryMutex.withLock {
            val registry = loadRegistryInternal()
            var changed = 0
            val updated = registry.map { f ->
                val recoveredThumb = if (f.episodeUrl.startsWith("file://")) {
                    val name = File(f.localPath).nameWithoutExtension
                    thumbsByShowTitle[f.showName to name] ?: thumbsByTitle[name]
                } else null
                val t = if (f.thumbnailUrl == null) thumbs[f.episodeUrl] ?: recoveredThumb else null
                val time = if (f.time == null) times[f.episodeUrl to f.date] else null
                if (t != null || time != null) {
                    changed++
                    f.copy(thumbnailUrl = t ?: f.thumbnailUrl, time = time ?: f.time)
                } else f
            }
            if (changed > 0) saveRegistryInternal(updated)
            changed
        }
    }

    /**
     * Downloads without a broadcast time, too old for the lists to bring it, get it from their episode's page: slowly,
     * one after the other, each asked once (see [BroadcastTimes]). Returns how many entries were updated.
     */
    suspend fun fillMissingTimes(): Int = withContext(Dispatchers.IO) {
        // the app and the background downloader both start this; the second waits and finds it done
        timesMutex.withLock {
            val without = loadRegistry().filter { it.time == null }
                .map {
                    Episode(
                        title = it.title,
                        date = it.date.ifBlank { java.time.Instant.ofEpochMilli(it.downloadedAt).atZone(java.time.ZoneId.systemDefault()).toLocalDate().toString() },
                        url = it.episodeUrl, showName = it.showName
                    )
                }
                .sortedByDescending { it.date }
            // newest first, a bounded number per pass: failures (offline, a site down) just leave that one for the next launch
            var asked = 0
            for (e in without.filter { BroadcastTimes.isMissing(context, it) }) {
                if (asked >= 60) break
                asked++
                BroadcastTimes.ask(context, e)
                kotlinx.coroutines.delay(200)
            }
            // saved together, so the list is put in its new order once
            backfillThumbnails(BroadcastTimes.known(context, without))
        }
    }

    /** The episodes among [episodes] that are downloaded but have no stored picture yet. */
    suspend fun episodesNeedingThumbnails(episodes: List<Episode>): List<Episode> = withContext(Dispatchers.IO) {
        val missing = registryMutex.withLock { loadRegistryInternal() }.filter { it.thumbnailUrl == null }
        val missingUrls = missing.map { it.episodeUrl }.toHashSet()
        // recovered entries match by show + file name (their episodeUrl is a file:// stand-in, see backfillThumbnails)
        episodes.filter { e -> e.url in missingUrls || missing.any { it.episodeUrl.startsWith("file://") &&
            (it.showName == e.showName || episodes.map { o -> safeFileTitle(o.title) }.count { t -> t == safeFileTitle(e.title) } == 1) &&
            File(it.localPath).nameWithoutExtension == safeFileTitle(e.title) } }
    }

    /** Tags a freshly downloaded file for music apps (see [MusicLibrary]); the key to store with it, or null. */
    private suspend fun tagForMusicApps(file: File, showName: String): String? =
        MusicLibrary.apply(context, file, MusicLibrary.placementFor(context, showName, file))

    /**
     * Brings every tracked audio file's artist, album and cover up to date (see [MusicLibrary]): older downloads, files
     * whose show picture was unreachable at the time, and all files after the tagging changes. Files missed by
     * recovery are adopted at app start, so the registry covers everything. A run stops after [budgetMs] (the next
     * run carries on) so a big library never keeps a background worker busy for long. Returns how many files changed.
     */
    suspend fun updateMusicTags(budgetMs: Long = 5 * 60 * 1000L): Int = withContext(Dispatchers.IO) {
        // the app and the background downloader both start this; one pass at a time, the other just skips
        if (!musicTagMutex.tryLock()) return@withContext 0
        try { updateMusicTagsLocked(budgetMs) } finally { musicTagMutex.unlock() }
    }

    private suspend fun updateMusicTagsLocked(budgetMs: Long): Int {
        var done = 0
        val deadline = System.currentTimeMillis() + budgetMs
        for (f in loadRegistryInternal()) {
            if (System.currentTimeMillis() > deadline) break
            val file = File(f.localPath)
            if (!MusicLibrary.isEmbeddable(file) || !file.isFile) continue
            val placement = MusicLibrary.placementFor(context, f.showName, file)
            if (f.coverKey == placement.key) continue
            if (!isPlayable(file)) {
                // a download killed midway that was taken for a finished one: remove it so the episode can come again
                AppLogger.w("DownloadManager", "Removed unreadable download ${file.name} (${file.length()} bytes)")
                file.delete()
                registryMutex.withLock { saveRegistryInternal(loadRegistryInternal().filter { it.localPath != f.localPath }) }
                continue
            }
            val key = MusicLibrary.apply(context, file, placement) ?: continue
            registryMutex.withLock {
                saveRegistryInternal(loadRegistryInternal().map { if (it.localPath == f.localPath) it.copy(coverKey = key) else it })
            }
            notifyMediaStore(file)
            done++
        }
        return done
    }

    suspend fun cleanupOldDownloads(days: Int, videoDays: Int): Int = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val keepYoutube = AppSettings(context).keepYoutubeDownloads
        registryMutex.withLock {
            val registry = loadRegistryInternal().toMutableList()
            val toRemove = registry.filter { entry ->
                // Only entries the app auto-downloaded can expire. Purged URLs are tombstoned, so the auto-downloader
                // won't fetch them again.
                if (isProtectedFromAutoDelete(entry, keepYoutube)) return@filter false
                val file = File(entry.localPath)
                if (!file.exists()) return@filter true // Cleanup orphaned registry entries
                val timeToCompare = if (entry.downloadedAt > 0) entry.downloadedAt else file.lastModified()
                timeToCompare in 1..<(now - daysToKeep(entry, days, videoDays) * 24L * 60L * 60L * 1000L)
            }
            if (toRemove.isEmpty()) return@withLock 0

            Log.d(TAG, "Cleaning up ${toRemove.size} old downloads older than $days days (videos $videoDays)")
            purgeLocked(registry, toRemove)
        }
    }

    /** Deletes [entries] with their files, takes them off [registry] and tombstones them. Call with the registry lock held. */
    private fun purgeLocked(registry: MutableList<DownloadedFile>, entries: List<DownloadedFile>): Int {
        val tombstone = loadDeletedUrlsInternal().toMutableSet()
        entries.forEach { entry ->
            deletePhysicalFile(entry.localPath)
            registry.remove(entry)
            tombstone.add(entry.episodeUrl)   // remember forever — never auto-re-download
            Log.d(TAG, "  deleted + tombstoned: ${entry.title} (${entry.episodeUrl.takeLast(60)})")
        }
        saveRegistryInternal(registry)
        saveDeletedUrlsInternal(tombstone)
        return entries.size
    }

    /**
     * "Uvoľniť miesto": removes the videos [urls] name, with the same deleter and tombstone as the automatic clean-up.
     * Looks again at each: only an automatic video still in the registry goes, never sound or a download by hand.
     */
    suspend fun removeVideos(urls: Set<String>): Int = withContext(Dispatchers.IO) {
        registryMutex.withLock {
            val registry = loadRegistryInternal().toMutableList()
            val picked = registry.filter { it.episodeUrl in urls && FreeSpace.isVideo(it) && isAutomatic(it.source) }
            if (picked.isEmpty()) 0 else purgeLocked(registry, picked)
        }
    }

    // ─── Tombstone (auto-deleted URLs) ────────────────────────────────────────

    /** Load the set of episode URLs that were previously auto-deleted. */
    suspend fun loadDeletedUrls(): Set<String> = withContext(Dispatchers.IO) {
        registryMutex.withLock { loadDeletedUrlsInternal() }
    }

    /** Never auto-download this URL again (e.g. members-only videos that can't succeed). */
    suspend fun tombstone(url: String) = withContext(Dispatchers.IO) {
        registryMutex.withLock { saveDeletedUrlsInternal(loadDeletedUrlsInternal() + url) }
    }

    private fun loadDeletedUrlsInternal(): Set<String> {
        return try {
            if (!deletedUrlsFile.exists()) return emptySet()
            val type = object : com.google.gson.reflect.TypeToken<Set<String>>() {}.type
            gson.fromJson<Set<String>>(deletedUrlsFile.readText(), type) ?: emptySet()
        } catch (e: Exception) {
            emptySet()
        }
    }

    private fun saveDeletedUrlsInternal(urls: Set<String>) {
        deletedUrlsFile.writeText(gson.toJson(urls))
    }


    /** The episodes that have no video to give (see [noVideoFile]). */
    suspend fun loadNoVideo(): Set<String> = withContext(Dispatchers.IO) {
        registryMutex.withLock { loadNoVideoInternal() }
    }

    private fun loadNoVideoInternal(): Set<String> = try {
        if (!noVideoFile.exists()) emptySet()
        else gson.fromJson<Set<String>>(noVideoFile.readText(), object : TypeToken<Set<String>>() {}.type) ?: emptySet()
    } catch (e: Exception) { emptySet() }

    private suspend fun rememberNoVideo(episodeUrl: String) = withContext(Dispatchers.IO) {
        registryMutex.withLock { noVideoFile.writeText(gson.toJson(loadNoVideoInternal() + recordingKey(episodeUrl))) }
    }

    /** Delete every downloaded file and clear the registry. Useful for testing. */
    suspend fun clearAllDownloads() = withContext(Dispatchers.IO) {
        registryMutex.withLock {
            val registry = loadRegistryInternal()
            registry.forEach { deletePhysicalFile(it.localPath); Cuts.forget(it.episodeUrl) }
            saveRegistryInternal(emptyList())
            savePendingDownloadsInternal(emptyList())

            // Also aggressively clean up the physical directories in case of orphaned files
            for (channel in SHOW_CHANNELS) {
                File(downloadsDir(), channel.folder)
                    .takeIf { it.exists() }?.walkBottomUp()?.forEach { if (it.isFile) deletePhysicalFile(it.absolutePath) }
            }
            val prehrajBase = File(downloadsDir(), "Prehraj")
            if (prehrajBase.exists()) {
                prehrajBase.walkBottomUp().forEach { if (it.isFile) deletePhysicalFile(it.absolutePath) }
            }
            val ytBase = File(downloadsDir(), "YouTube")
            if (ytBase.exists()) {
                ytBase.walkBottomUp().forEach { if (it.isFile) deletePhysicalFile(it.absolutePath) }
            }
        }
    }

    private fun deletePhysicalFile(path: String) {
        val f = File(path)
        if (f.exists()) f.delete()
        
        // Scan the deleted path to forcefully purge it from the system's Music database
        try {
            android.media.MediaScannerConnection.scanFile(context, arrayOf(path), null, null)
        } catch (_: Exception) {}
        
        // If File.delete() failed (e.g. Scoped Storage), try via ContentResolver
        if (f.exists()) {
            try {
                val selection = MediaStore.MediaColumns.DATA + "=?"
                val selectionArgs = arrayOf(path)
                val uri = MediaStore.Files.getContentUri("external")
                context.contentResolver.delete(uri, selection, selectionArgs)
            } catch (_: Exception) {}
        }
    }

    // ─── Pending Downloads ─────────────────────────────────────────────────────

    suspend fun loadPendingDownloads(): List<PendingDownload> = withContext(Dispatchers.IO) {
        registryMutex.withLock {
            loadPendingDownloadsInternal()
        }
    }

    private fun loadPendingDownloadsInternal(): List<PendingDownload> {
        try {
            if (!pendingRegistryFile.exists()) return emptyList()
            val type = object : TypeToken<List<PendingDownload>>() {}.type
            return gson.fromJson(pendingRegistryFile.readText(), type) ?: emptyList()
        } catch (e: Exception) {
            return emptyList()
        }
    }

    private fun savePendingDownloadsInternal(list: List<PendingDownload>) {
        pendingRegistryFile.writeText(gson.toJson(list))
    }

    suspend fun markPending(episode: Episode, directUrl: String? = null, source: String? = null, video: Boolean = false, wantsVideo: Boolean = false) = withContext(Dispatchers.IO) {
        registryMutex.withLock {
            val list = loadPendingDownloadsInternal().toMutableList()
            val existing = list.find { it.episodeUrl == episode.url }
            if (existing != null) {
                list.remove(existing)
                list.add(existing.copy(
                    attemptCount = existing.attemptCount + 1,
                    directUrl = directUrl ?: existing.directUrl,
                    source = source ?: existing.source,
                    video = video,
                    thumbnailUrl = episode.thumbnailUrl ?: existing.thumbnailUrl,
                    wantsVideo = wantsVideo || existing.wantsVideo
                ))
            } else {
                list.add(PendingDownload(
                    episodeUrl = episode.url,
                    title = episode.title,
                    date = episode.date,
                    time = episode.time,
                    showName = episode.showName,
                    directUrl = directUrl,
                    attemptCount = 1,
                    source = source,
                    video = video,
                    thumbnailUrl = episode.thumbnailUrl,
                    wantsVideo = wantsVideo
                ))
            }
            savePendingDownloadsInternal(list)
        }
    }

    suspend fun clearPending(episodeUrl: String) = withContext(Dispatchers.IO) {
        registryMutex.withLock {
            val list = loadPendingDownloadsInternal().toMutableList()
            val existing = list.find { it.episodeUrl == episodeUrl }
            if (existing != null) {
                list.remove(existing)
                savePendingDownloadsInternal(list)
            }
        }
        PieceStore(context).forget(episodeUrl)
    }

    suspend fun markComplete(episodeUrl: String) = clearPending(episodeUrl)

    /** The attempt ended for want of Wi-Fi only: it doesn't count. */
    suspend fun attemptDoesNotCount(episodeUrl: String) = withContext(Dispatchers.IO) {
        registryMutex.withLock {
            savePendingDownloadsInternal(loadPendingDownloadsInternal().map {
                if (it.episodeUrl == episodeUrl) it.copy(attemptCount = (it.attemptCount - 1).coerceAtLeast(0)) else it
            })
        }
    }

    /** What is still to be downloaded; [StaleTempCleaner] leaves their pieces alone. */
    internal fun pendingUrls(): List<String> = loadPendingDownloadsInternal().map { it.episodeUrl }

    /** Enough is free to save videos by itself. */
    fun hasRoomForVideo(): Boolean = try {
        android.os.StatFs(downloadsDir().path).availableBytes >= Take.LOW_SPACE_BYTES
    } catch (_: Exception) { true }
    
    suspend fun markFailed(episodeUrl: String) {
        // No-op. attemptCount is incremented in markPending when the attempt begins,
        // ensuring it gets counted even if the process crashes during download.
    }

    // ─── Downloading ───────────────────────────────────────────────────────────

    /** A video was asked for as the sound copy's upgrade, and the source has none. */
    private class NothingToUpgrade : Exception("No video to save")

    /**
     * Downloads an episode of any source, as a [video] (only on Wi-Fi: throws [NoWifiException] without, and carries on
     * from there next time) or as sound. A source without pictures, or whose video can't be read, gives sound.
     * A [video] of an episode that is saved as sound already replaces that sound once it is complete, and until then the
     * sound stays as it was; a source without a video leaves the sound and is remembered ([loadNoVideo]).
     */
    suspend fun fetch(
        episode: Episode, directUrl: String?, source: String?, video: Boolean, onProgress: (Float) -> Unit
    ): DownloadedFile = underWay.getOrPut(episode.url) { kotlinx.coroutines.sync.Mutex() }.withLock {
        val before = loadRegistry()
        val existing = before.find { it.episodeUrl == episode.url }
        val sound = if (video) existing?.takeIf { isSound(it) } ?: soundCopyOf(before, episode) else null
        val upgrading = sound != null && !hasVideoIn(before, episode, File(sound.localPath).nameWithoutExtension)
        // another download of it has just finished
        if (existing != null && !upgrading) return@withLock existing
        // JOJ24's registry entries know their address only: the article names the video
        val direct = directUrl ?: if (video && Joj24Scraper.isJoj24Url(episode.url)) Joj24Scraper.videoOf(episode.url, episode.showName) else null
        val file = try {
            when {
                direct != null && !Joj24Scraper.isJoj24Url(episode.url) -> downloadDirectMp4(episode, direct, source, onProgress)
                PlayResolver.isYoutube(episode) && video -> downloadYouTubeVideo(episode, source, onProgress)
                PlayResolver.isYoutube(episode) -> downloadYouTubeAudio(episode, source, onProgress)
                else -> download(episode, source, direct, video, upgrading, onProgress)
            }
        } catch (e: NothingToUpgrade) {
            AppLogger.i(TAG, "No video to give, the sound stays: ${episode.title}")
            rememberNoVideo(episode.url)
            return@withLock sound!!
        }
        Subtitles.keep(context, episode.url)
        if (isSound(file)) file else retireSoundCopies(before, file)
    }

    /**
     * A video is registered: the sound copies of its episode go (files and entries, no tombstone). One that plays now stays
     * until [removeSupersededSound] finds it free. The video keeps the origin of what it replaces ([inheritedSource]).
     */
    private suspend fun retireSoundCopies(before: List<DownloadedFile>, video: DownloadedFile): DownloadedFile = withContext(Dispatchers.IO) {
        registryMutex.withLock {
            val replaced = soundCopiesOf(before, video)
            if (replaced.isEmpty()) return@withLock video
            replaced.forEach { com.ta3.downloader.player.PlaybackPositions.carryOver(context, it.localPath, video.localPath) }
            val gone = replaced.filter { !isPlayingNow(it.localPath) }.onEach { deletePhysicalFile(it.localPath) }.map { it.localPath }.toSet()
            val source = inheritedSource(replaced, video.source)
            saveRegistryInternal(loadRegistryInternal().filter { it.localPath !in gone }.map { if (it.localPath == video.localPath) it.copy(source = source) else it })
            video.copy(source = source)
        }
    }

    /** What the player has open now: its file must not vanish under it. */
    private fun isPlayingNow(path: String) = com.ta3.downloader.player.Playback.nowPlaying.value?.id == File(path).absolutePath

    /** Removes the sound copies whose episode has its video registered too: what a playing one kept back. Returns how many went. */
    suspend fun removeSupersededSound(): Int = withContext(Dispatchers.IO) {
        registryMutex.withLock {
            val registry = loadRegistryInternal()
            val gone = supersededSound(registry).filter { !isPlayingNow(it.localPath) }
            if (gone.isEmpty()) return@withLock 0
            gone.forEach { s ->
                registry.firstOrNull { !isSound(it) && soundCopiesOf(listOf(s), it).isNotEmpty() }
                    ?.let { com.ta3.downloader.player.PlaybackPositions.carryOver(context, s.localPath, it.localPath) }
                deletePhysicalFile(s.localPath)
            }
            val paths = gone.map { it.localPath }.toSet()
            saveRegistryInternal(registry.filter { it.localPath !in paths })
            gone.size
        }
    }

    /** A video was wanted but [episodeUrl] was saved as sound: it gets the video when there is Wi-Fi (see [DownloadedFile.wantsVideo]). */
    suspend fun markWantsVideo(episodeUrl: String) = withContext(Dispatchers.IO) {
        registryMutex.withLock {
            val registry = loadRegistryInternal()
            if (registry.none { it.episodeUrl == episodeUrl && isSound(it) && it.wantsVideo != true }) return@withLock
            saveRegistryInternal(registry.map { if (it.episodeUrl == episodeUrl && isSound(it)) it.copy(wantsVideo = true) else it })
        }
    }

    /** Fetches a video on Wi-Fi and joins it into [outFile]; what it has got stays for the next try if it is stopped. */
    private suspend fun fetchVideo(
        episodeUrl: String, parts: VideoParts, net: OnWifi, outFile: File, options: String,
        headers: Map<String, String> = emptyMap(), parallel: Int = 4, onProgress: (Float) -> Unit
    ) {
        val store = PieceStore(context)
        val picture = store.picture(episodeUrl)
        val sound = parts.sound?.let { store.sound(episodeUrl) }
        val share = if (sound == null) 0.92f else 0.82f
        Pieces.fetch(parts.picture, picture, parts.key, net.http, headers, parallel, net::check) { onProgress(0.03f + it * share) }
        if (sound != null) Pieces.fetch(parts.sound, sound, parts.key, net.http, headers, parallel, net::check) { onProgress(0.03f + share + it * 0.1f) }
        onProgress(0.96f)
        // joined or not, the pieces have done their part: if they don't fit together, the next try needs new ones
        try { join(picture, sound, outFile, options + "-movflags +faststart ") } finally { store.forget(episodeUrl) }
    }

    /** [block] on Wi-Fi; a connection that broke because Wi-Fi is gone waits for it instead of failing. */
    private suspend fun <T> onWifi(block: suspend (OnWifi) -> T): T = OnWifi.open(context, client).use { net ->
        try { block(net) } catch (e: java.io.IOException) { net.check(); throw e }
    }

    /**
     * Download an episode to the public Downloads/TA3/<show>/ folder.
     * Sound is saved as m4a (or the source's mp3), a [video] as mp4.
     */
    private suspend fun download(
        episode: Episode,
        source: String?,
        directUrl: String?,
        video: Boolean,
        upgrading: Boolean,
        onProgress: (Float) -> Unit
    ): DownloadedFile = withContext(Dispatchers.IO) {
        onProgress(0f)
        @Suppress("NAME_SHADOWING")
        val episode = timed(episode)

        val isJoj24 = directUrl != null && Joj24Scraper.isJoj24Url(episode.url)
        // JOJ archív's shows have no channel here: their name is their title already
        val channel = if (isJoj24) null else channelOf(episode.showName) ?: Ta3Channel.takeUnless { episode.url.contains("joj.sk") }

        // 1. Resolve the m3u8 URL
        val m3u8Url = if (isJoj24) {
            // plain MP4 file; the smallest rendition (360p): the next one is twice the size
            Joj24Scraper.resolveDownloadUrl(directUrl!!)
        } else PlayResolver.resolveShow(episode)
        onProgress(0.05f)

        // 2. Look up the display name for the show (e.g. "Tlačové besedy")
        val showDisplayName = (if (isJoj24) JOJ24_SHOWS.find { it.name == episode.showName }?.displayName
            else channel?.show(episode.showName)?.displayName) ?: episode.showName

        // 3. Build output path — we don't need date/time in the filename anymore
        //    because it's properly embedded in the metadata for music apps to sort by.
        val safeTitle = (channel?.fileTitle(episode) ?: episode.title)
            .replace(Regex("[^a-zA-Z0-9áäčďéíľĺňóôŕšťúýžÁÄČĎÉÍĽĹŇÓÔŔŠŤÚÝŽ ._-]"), "")
            .trim()
            .replace(" ", "_")
            .take(80)
        val isMp3 = m3u8Url.contains(".mp3", ignoreCase = true)
        // before anything is fetched: without Wi-Fi this stops here
        val parts = if (video && !isMp3) onWifi { net ->
            if (isJoj24) Pieces.sizeOf(m3u8Url, net.http).let { VideoParts(Pieces.ofBytes(m3u8Url, it), null, "mp4-$it", 0.0) }
            else Hls.video(m3u8Url, VIDEO_HEIGHT, net.http)
        } else null
        // the sound copy is in the place of the sound this would save: it stays
        if (video && parts == null && upgrading) throw NothingToUpgrade()
        if (video && parts == null) AppLogger.i(TAG, "No video to save, only sound: ${episode.title}")
        val ext = if (parts != null) "mp4" else if (isMp3) "mp3" else "m4a"
        val fileName = "${safeTitle}.$ext"

        val outFile = if (isJoj24) File(joj24DownloadDir(), fileName)
            else if (channel != null) File(showDownloadDir(channel, episode.showName), fileName)
            else File(jojDownloadDir(episode.showName), fileName)

        if (outFile.exists()) outFile.delete()

        // 4. Build full ISO datetime string for the date metadata tag
        val isoDateTime = if (episode.time.isNotEmpty())
            "${episode.date}T${episode.time}:00"
        else
            episode.date

        // Escape quotes in title for shell safety, and prepend date/time so it's visible
        val displayTitle = "${episode.date}${if (episode.time.isNotEmpty()) " ${episode.time}" else ""} - ${episode.title}"
        val safeMetaTitle = displayTitle.replace("\"", "'")
        val safeMetaArtist = showDisplayName.replace("\"", "'")

        // 5. Download and re-encode to m4a using FFmpegKit, embedding metadata so
        //    music apps show correct artist, title, and can sort by date/time.
        val tags = "-metadata artist=\"$safeMetaArtist\" " +
            "-metadata album=\"$safeMetaArtist\" " +
            "-metadata title=\"$safeMetaTitle\" " +
            "-metadata date=\"$isoDateTime\" "
        val durationMs = if (parts != null) parts.seconds * 1000.0 else {
            val mediaInfo = com.arthenica.ffmpegkit.FFprobeKit.getMediaInformation(m3u8Url)
            (mediaInfo.mediaInformation?.duration?.toDoubleOrNull() ?: 0.0) * 1000.0
        }

        if (parts != null) onWifi { net -> fetchVideo(episode.url, parts, net, outFile, tags, onProgress = onProgress) }
        else {
        val part = partFile(outFile)
        if (part.exists()) part.delete()
        try { kotlinx.coroutines.suspendCancellableCoroutine<Unit> { cont ->
            // Use -map_metadata -1 to discard the 1970 creation_time from the stream
            val session = com.arthenica.ffmpegkit.FFmpegKit.executeAsync(
                "-y -reconnect 1 -reconnect_streamed 1 -reconnect_delay_max 5 -i \"$m3u8Url\" -vn -c:a copy -map_metadata -1 " +
                    tags +
                    "${muxerFor(outFile)} \"${part.absolutePath}\"",
                { session ->
                    if (com.arthenica.ffmpegkit.ReturnCode.isSuccess(session.returnCode)) {
                        cont.resumeWith(Result.success(Unit))
                    } else {
                        val failLog = session.failStackTrace ?: "Unknown error"
                        cont.resumeWith(Result.failure(Exception("FFmpeg failed: ${session.returnCode} - $failLog")))
                    }
                },
                { /* log */ },
                { stat ->
                    if (durationMs > 0) {
                        val progress = (stat.time / durationMs).toFloat().coerceIn(0f, 1f)
                        onProgress(0.05f + progress * 0.95f)
                    } else {
                        // fallback if duration is unknown, just bounce progress
                        onProgress(0.5f)
                    }
                }
            )
            cont.invokeOnCancellation {
                com.arthenica.ffmpegkit.FFmpegKit.cancel(session.sessionId)
            }
        } } catch (e: Throwable) {
            part.delete()
            throw e
        }
        finish(part, outFile)
        }

        // Verify that the output duration matches the expected duration
        if (durationMs > 0 && outFile.exists() && outFile.length() > 0) {
            val outputMediaInfo = com.arthenica.ffmpegkit.FFprobeKit.getMediaInformation(outFile.absolutePath)
            val outputDurationStr = outputMediaInfo.mediaInformation?.duration
            val outputDurationMs = (outputDurationStr?.toDoubleOrNull() ?: 0.0) * 1000.0

            if (outputDurationMs > 0) {
                val difference = durationMs - outputDurationMs
                if (difference > 30000) {
                    outFile.delete()
                    throw Exception("Incomplete download: Stream duration is ${durationMs}ms but output is only ${outputDurationMs}ms (diff: ${difference}ms)")
                }
            }
        }

        // Artist (channel), album (show) and the show's cover for music apps; the backfill retries if this fails
        val coverKey = if (parts != null) null else tagForMusicApps(outFile, episode.showName)

        // Parse date for setting file modification time
        try {
            val format = if (episode.time.isNotEmpty()) {
                java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", java.util.Locale.US)
            } else {
                java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)
            }
            val dateObj = format.parse(isoDateTime)
            if (dateObj != null) {
                outFile.setLastModified(dateObj.time)
            }
        } catch (_: Exception) {}

        // 5. Notify MediaStore so music apps index the new file immediately
        if (parts != null) notifyMediaStoreVideo(outFile) else notifyMediaStore(outFile)

        // 6. Register in registry safely using the mutex
        val record = DownloadedFile(
            episodeUrl = episode.url,
            title = episode.title,
            date = episode.date,
            showName = episode.showName,
            localPath = outFile.absolutePath,
            fileSizeBytes = outFile.length(),
            source = source,
            time = episode.time.takeIf { it.isNotBlank() },
            thumbnailUrl = episode.thumbnailUrl,
            coverKey = coverKey
        )
        registryMutex.withLock {
            val registry = loadRegistryInternal().filter { it.episodeUrl != episode.url }.toMutableList()
            registry.add(0, record)
            saveRegistryInternal(registry)
        }

        record
    }

    /**
     * Download a prehraj.to movie from a direct MP4 URL using plain HTTP streaming.
     * Saves to public Downloads/Prehraj/<title>.mp4
     * No FFmpeg — the file is already a valid MP4, just stream it down directly.
     */
    private suspend fun downloadDirectMp4(
        episode: Episode,
        directUrl: String,
        source: String?,
        onProgress: (Float) -> Unit
    ): DownloadedFile = withContext(Dispatchers.IO) {
        onProgress(0f)

        val safeTitle = episode.title
            .replace(Regex("[^a-zA-Z0-9áäčďéíľĺňóôŕšťúýžÁÄČĎÉÍĽĹŇÓÔŔŠŤÚÝŽ ._-]"), "")
            .trim()
            .replace(" ", "_")
            .take(80)
        val fileName = if (episode.date.isNotEmpty()) "${episode.date}-${safeTitle}.mp4"
                       else "${safeTitle}.mp4"
        val outFile = File(prehrajDownloadDir(), fileName)
        if (outFile.exists()) outFile.delete()

        // Stream directly via OkHttp — same approach as the JS POC
        val request = Request.Builder()
            .url(directUrl)
            .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36")
            .header("Referer", "https://prehraj.to/")
            .build()

        try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw Exception("HTTP ${response.code} downloading video")

                val contentLength = response.body?.contentLength() ?: -1L
                var downloaded = 0L

                var lastReportedProgress = 0f
                val buffer = ByteArray(256 * 1024)  // 256 KB chunks — reduces syscall overhead vs 8 KB
                java.io.BufferedOutputStream(FileOutputStream(partFile(outFile)), 256 * 1024).use { out ->
                    val input = response.body!!.byteStream()
                    var bytes = input.read(buffer)
                    while (bytes >= 0) {
                        ensureActive()   // reading blocks, so a cancelled download has to be noticed here
                        out.write(buffer, 0, bytes)
                        downloaded += bytes
                        if (contentLength > 0) {
                            val currentProgress = (downloaded.toFloat() / contentLength).coerceIn(0f, 0.99f)
                            if (currentProgress - lastReportedProgress >= 0.01f) {
                                onProgress(currentProgress)
                                lastReportedProgress = currentProgress
                            }
                        } else {
                            onProgress(0.5f)
                        }
                        bytes = input.read(buffer)
                    }
                }
            }
        } catch (e: Throwable) {
            partFile(outFile).delete()
            throw e
        }

        finish(partFile(outFile), outFile)
        notifyMediaStoreVideo(outFile)

        val record = DownloadedFile(
            episodeUrl = episode.url,
            title = episode.title,
            date = episode.date,
            showName = episode.showName,
            localPath = outFile.absolutePath,
            fileSizeBytes = outFile.length(),
            source = source,
            time = episode.time.takeIf { it.isNotBlank() },
            thumbnailUrl = episode.thumbnailUrl
        )
        registryMutex.withLock {
            val registry = loadRegistryInternal().filter { it.episodeUrl != episode.url }.toMutableList()
            registry.add(0, record)
            saveRegistryInternal(registry)
        }

        record
    }

    /**
     * Download a YouTube video's audio track to Downloads/YouTube/<showName>/<title>.m4a
     * Uses NewPipeExtractor to resolve the direct audio stream URL, then FFmpeg to download.
     */
    private suspend fun downloadYouTubeAudio(
        wanted: Episode,
        source: String? = null,
        onProgress: (Float) -> Unit
    ): DownloadedFile = withContext(Dispatchers.IO) {
        onProgress(0f)

        // 1. Resolve the direct audio stream URL and duration via NewPipeExtractor
        val (audioUrl, durationMs) = YouTubeScraper.resolveAudioUrlAndDuration(wanted.url)
        val episode = dated(wanted)
        onProgress(0.05f)

        // 2. Look up display name for the channel
        val channel = CustomChannelManager.known().find { it.name == episode.showName }
        val showDisplayName = channel?.displayName ?: episode.showName

        // 3. Build output path
        val outFile = youtubeFile(episode, "m4a")
        if (outFile.exists()) outFile.delete()

        // 4. Build ISO datetime and display title for metadata
        val isoDateTime = if (episode.time.isNotEmpty())
            "${episode.date}T${episode.time}:00"
        else
            episode.date
        val displayTitle = "${episode.date}${if (episode.time.isNotEmpty()) " ${episode.time}" else ""} - ${episode.title}"
        val safeMetaTitle = displayTitle.replace("\"", "'")
        val safeMetaArtist = showDisplayName.replace("\"", "'")

        val tempFile = File(outFile.parentFile, "${outFile.name}.tmp")
        if (tempFile.exists()) tempFile.delete()

        val expectedMinBytes = if (durationMs > 0) (durationMs / 1000.0 * 8000).toLong() else 0L
        val success = downloadChunked(audioUrl, tempFile, expectedMinBytes) { p -> onProgress(0.05f + p * 0.90f) }

        if (!success) {
            Log.d(TAG, "Using FFmpeg fallback for YouTube audio download")
            if (tempFile.exists()) tempFile.delete()
            onProgress(0.5f)
            downloadYouTubeStreamWithFfmpeg(audioUrl, tempFile)
        }

        if (tempFile.length() <= YOUTUBE_INIT_SEGMENT_BYTES) {
            throw Exception(
                "YouTube download produced only ${tempFile.length()} bytes — stream URL may be expired or blocked"
            )
        }

        onProgress(0.95f)

        // 6. Add metadata using FFmpeg (local to local copy)
        val session = com.arthenica.ffmpegkit.FFmpegKit.execute(
            "-y -i \"${tempFile.absolutePath}\" -vn -c:a copy -map_metadata -1 " +
                "-metadata artist=\"$safeMetaArtist\" " +
                "-metadata album=\"$safeMetaArtist\" " +
                "-metadata title=\"$safeMetaTitle\" " +
                "-metadata date=\"$isoDateTime\" " +
                "${muxerFor(outFile)} \"${partFile(outFile).absolutePath}\""
        )
        tempFile.delete()

        if (!com.arthenica.ffmpegkit.ReturnCode.isSuccess(session.returnCode)) {
            partFile(outFile).delete()
            val failLog = session.failStackTrace ?: "Unknown error"
            throw Exception("FFmpeg metadata application failed: ${session.returnCode} - $failLog")
        }
        finish(partFile(outFile), outFile)

        onProgress(1.0f)

        // Artist (channel), album (show) and the show's cover for music apps; the backfill retries if this fails
        val coverKey = tagForMusicApps(outFile, episode.showName)

        // 7. Set file modification time from episode date
        try {
            val format = if (episode.time.isNotEmpty()) {
                java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", java.util.Locale.US)
            } else {
                java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)
            }
            val dateObj = format.parse(isoDateTime)
            if (dateObj != null) outFile.setLastModified(dateObj.time)
        } catch (_: Exception) {}

        // 8. Notify MediaStore and register in registry
        notifyMediaStore(outFile)

        val record = DownloadedFile(
            episodeUrl = episode.url,
            title = episode.title,
            date = episode.date,
            showName = episode.showName,
            localPath = outFile.absolutePath,
            fileSizeBytes = outFile.length(),
            source = source,
            time = episode.time.takeIf { it.isNotBlank() },
            thumbnailUrl = episode.thumbnailUrl,
            coverKey = coverKey
        )
        registryMutex.withLock {
            val registry = loadRegistryInternal().filter { it.episodeUrl != episode.url }.toMutableList()
            registry.add(0, record)
            saveRegistryInternal(registry)
        }

        record
    }

    /** A YouTube video as one file the TV can play from anywhere in it; not one of the listener's downloads. */
    suspend fun fetchYouTubeForTv(url: String, outFile: File, onProgress: (Float) -> Unit) = withContext(Dispatchers.IO) {
        // YouTube refuses some of the addresses it gives; looked up again, the video mostly comes
        for (go in 1..3) try {
            val (videoUrl, audioUrl, durationMs) = YouTubeScraper.resolveVideoAndAudio(url, maxHeight = 1080)
            // faststart: the index at the front, so the TV starts without reading the end first
            muxYouTube(videoUrl, audioUrl, durationMs, outFile, outFile.nameWithoutExtension, "-movflags +faststart ", onProgress)
            break
        } catch (e: Exception) { ensureActive(); if (go == 3) throw e }
    }

    /** Downloads the picture and the sound and joins them into [outFile]; [options] go to ffmpeg. */
    private suspend fun muxYouTube(
        videoUrl: String, audioUrl: String, durationMs: Long, outFile: File, tempName: String, options: String, onProgress: (Float) -> Unit
    ) {
        val tempVideo = File(outFile.parentFile, "${tempName}_v.tmp")
        val tempAudio = File(outFile.parentFile, "${tempName}_a.tmp")
        if (tempVideo.exists()) tempVideo.delete()
        if (tempAudio.exists()) tempAudio.delete()

        val expectedMinAudioBytes = if (durationMs > 0) (durationMs / 1000.0 * 8000).toLong() else 0L
        val expectedMinVideoBytes = if (durationMs > 0) (durationMs / 1000.0 * 50000).toLong() else 0L

        // Download video (allocates 0.05 to 0.75 of progress)
        val vSuccess = downloadChunked(videoUrl, tempVideo, expectedMinVideoBytes) { p -> onProgress(0.05f + p * 0.70f) }
        if (!vSuccess) {
            if (tempVideo.exists()) tempVideo.delete()
            downloadYouTubeStreamWithFfmpeg(videoUrl, tempVideo)
        }

        // Download audio (allocates 0.75 to 0.90 of progress)
        val aSuccess = downloadChunked(audioUrl, tempAudio, expectedMinAudioBytes) { p -> onProgress(0.75f + p * 0.15f) }
        if (!aSuccess) {
            if (tempAudio.exists()) tempAudio.delete()
            downloadYouTubeStreamWithFfmpeg(audioUrl, tempAudio)
        }

        if (tempVideo.length() <= YOUTUBE_INIT_SEGMENT_BYTES || tempAudio.length() <= YOUTUBE_INIT_SEGMENT_BYTES) {
            tempVideo.delete()
            tempAudio.delete()
            throw Exception("YouTube download produced truncated streams.")
        }

        onProgress(0.92f)

        try { join(tempVideo, tempAudio, outFile, options) } finally { tempVideo.delete(); tempAudio.delete() }
    }

    /** Joins a picture and its sound (in [picture] itself when [sound] is null) into [outFile]; [options] go to ffmpeg. */
    private suspend fun join(picture: File, sound: File?, outFile: File, options: String) {
        val inputs = listOfNotNull(picture, sound).joinToString(" ") { "-i \"${it.absolutePath}\"" }
        val session = com.arthenica.ffmpegkit.FFmpegKit.execute(
            "-y $inputs -map 0:v:0 -map ${if (sound == null) 0 else 1}:a:0 -c copy -map_metadata -1 " +
                options + "${muxerFor(outFile)} \"${partFile(outFile).absolutePath}\""
        )

        if (!com.arthenica.ffmpegkit.ReturnCode.isSuccess(session.returnCode)) {
            partFile(outFile).delete()
            throw Exception("FFmpeg muxing failed: ${session.returnCode} - ${session.failStackTrace}")
        }
        finish(partFile(outFile), outFile)
    }

    /**
     * Saves a recording of live TV ([Recordings]) from what was recorded: [picture] with the sound in it, or [sound] apart. By hand,
     * so it is never cleaned up by itself: it can't be fetched again.
     */
    suspend fun saveRecording(episode: Episode, picture: File, sound: File?): DownloadedFile = withContext(Dispatchers.IO) {
        val channel = Recordings.showOf(episode.showName)?.first
        val dir = File(downloadsDir(), "$ROOT_RECORDINGS/${folderName(channel?.label ?: episode.showName)}").also { it.mkdirs() }
        val name = "${safeFileTitle(episode.title).ifBlank { "zaznam" }}_${episode.date}_${episode.time.replace(":", "")}"
        val outFile = generateSequence(1) { it + 1 }.map { File(dir, if (it == 1) "$name.mp4" else "${name}_$it.mp4") }.first { !it.exists() }
        val inputs = listOfNotNull(picture, sound).joinToString(" ") { "-fflags +genpts+discardcorrupt -i \"${it.absolutePath}\"" }
        // apart, the two keep their own clock: one can start a piece before the other
        val clock = if (sound != null) "-copyts -avoid_negative_ts make_zero " else ""
        val title = episode.title.replace("\"", "'")
        val part = partFile(outFile)
        val session = com.arthenica.ffmpegkit.FFmpegKit.execute(
            "-y $inputs -map 0:v:0 -map ${if (sound == null) 0 else 1}:a:0? -c copy $clock-map_metadata -1 " +
                "-metadata artist=\"${channel?.label.orEmpty()}\" -metadata title=\"${episode.date} ${episode.time} - $title\" " +
                "-metadata date=\"${episode.date}T${episode.time}:00\" -movflags +faststart ${muxerFor(outFile)} \"${part.absolutePath}\""
        )
        if (!com.arthenica.ffmpegkit.ReturnCode.isSuccess(session.returnCode)) {
            part.delete()
            throw Exception("FFmpeg: ${session.returnCode} ${session.allLogsAsString?.takeLast(400)}")
        }
        finish(part, outFile)
        notifyMediaStoreVideo(outFile)
        val record = DownloadedFile(
            episodeUrl = episode.url, title = episode.title, date = episode.date, showName = episode.showName, localPath = outFile.absolutePath,
            fileSizeBytes = outFile.length(), source = "manual", time = episode.time, thumbnailUrl = episode.thumbnailUrl
        )
        registryMutex.withLock { saveRegistryInternal(listOf(record) + loadRegistryInternal().filter { it.episodeUrl != episode.url }) }
        record
    }

    /** [whole] from [start] to [end] seconds, not encoded again, as a part file beside [place]. It begins at the picture before [start] that can stand alone. */
    internal fun cutFile(whole: File, place: File, start: Double, end: Double): File {
        val part = partFile(place)
        val session = com.arthenica.ffmpegkit.FFmpegKit.execute(
            "-y -ss $start -i \"${whole.absolutePath}\" -t ${end - start} -map 0:v:0 -map 0:a:0? -c copy -avoid_negative_ts make_zero -map_metadata 0 -movflags +faststart ${muxerFor(place)} \"${part.absolutePath}\""
        )
        if (!com.arthenica.ffmpegkit.ReturnCode.isSuccess(session.returnCode)) {
            part.delete()
            throw Exception("FFmpeg: ${session.returnCode} ${session.allLogsAsString?.takeLast(400)}")
        }
        return part
    }

    /**
     * Puts [with] in the place of the file of [episodeUrl]; returns that place. The file that was there is moved to [aside], if given,
     * and back again when this fails. All under the lock: the registry leaves out files that aren't there.
     */
    internal suspend fun replace(episodeUrl: String, with: File, aside: File? = null): File = withContext(Dispatchers.IO) {
        registryMutex.withLock {
            val registry = loadRegistryInternal()
            val entry = registry.find { it.episodeUrl == episodeUrl } ?: throw Exception("Not in Stiahnuté")
            val place = File(entry.localPath)
            // [finish] throws an unplayable file away, and this one can be the only whole recording
            if (!isPlayable(with)) throw Exception("Unreadable: ${with.name}")
            if (aside != null && !place.renameTo(aside)) throw Exception("Could not move ${place.name} aside")
            try { finish(with, place) } catch (e: Exception) { aside?.renameTo(place); throw e }
            notifyMediaStoreVideo(place)
            saveRegistryInternal(registry.map { if (it.episodeUrl == episodeUrl) it.copy(fileSizeBytes = place.length()) else it })
            place
        }
    }

    /**
     * Download a YouTube video with its picture.
     */
    private suspend fun downloadYouTubeVideo(
        wanted: Episode,
        source: String? = null,
        onProgress: (Float) -> Unit
    ): DownloadedFile = withContext(Dispatchers.IO) {
        onProgress(0f)

        if (!OnWifi.isThere(context)) throw NoWifiException()
        var (videoUrl, audioUrl, _) = YouTubeScraper.resolveVideoAndAudio(wanted.url, YOUTUBE_VIDEO_HEIGHT)
        val episode = dated(wanted)
        onProgress(0.05f)

        val channel = CustomChannelManager.known().find { it.name == episode.showName }
        val showDisplayName = channel?.displayName ?: episode.showName

        val outFile = youtubeFile(episode, "mp4")
        if (outFile.exists()) outFile.delete()

        val isoDateTime = if (episode.time.isNotEmpty()) "${episode.date}T${episode.time}:00" else episode.date
        val displayTitle = "${episode.date}${if (episode.time.isNotEmpty()) " ${episode.time}" else ""} - ${episode.title}"
        val safeMetaTitle = displayTitle.replace("\"", "'")
        val safeMetaArtist = showDisplayName.replace("\"", "'")

        suspend fun fetch() = onWifi { net ->
            val picture = youtubeSize(videoUrl) ?: Pieces.sizeOf(videoUrl, net.http, YOUTUBE_HEADERS)
            val sound = youtubeSize(audioUrl) ?: Pieces.sizeOf(audioUrl, net.http, YOUTUBE_HEADERS)
            fetchVideo(
                wanted.url, VideoParts(Pieces.ofBytes(videoUrl, picture), Pieces.ofBytes(audioUrl, sound), "yt-$picture-$sound", 0.0),
                net, outFile,
                "-metadata artist=\"$safeMetaArtist\" " +
                    "-metadata album=\"$safeMetaArtist\" " +
                    "-metadata title=\"$safeMetaTitle\" " +
                    "-metadata date=\"$isoDateTime\" ",
                YOUTUBE_HEADERS, parallel = 6, onProgress = onProgress
            )
        }
        // YouTube refuses some of the addresses it gives; looked up again, the video mostly comes
        var refused = 0
        while (true) {
            try { fetch(); break } catch (e: Pieces.Refused) {
                if (++refused >= 4) throw e
                AppLogger.i(TAG, "YouTube refused (${e.message}), looking the video up again: ${episode.title}")
                kotlinx.coroutines.delay(2000L * refused)
                YouTubeScraper.resolveVideoAndAudio(wanted.url, YOUTUBE_VIDEO_HEIGHT).let { (v, a, _) -> videoUrl = v; audioUrl = a }
            }
        }

        onProgress(1.0f)

        try {
            val format = if (episode.time.isNotEmpty()) {
                java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", java.util.Locale.US)
            } else {
                java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)
            }
            val dateObj = format.parse(isoDateTime)
            if (dateObj != null) outFile.setLastModified(dateObj.time)
        } catch (_: Exception) {}

        notifyMediaStoreVideo(outFile)

        val record = DownloadedFile(
            episodeUrl = episode.url,
            title = episode.title,
            date = episode.date,
            showName = episode.showName,
            localPath = outFile.absolutePath,
            fileSizeBytes = outFile.length(),
            source = source,
            time = episode.time.takeIf { it.isNotBlank() },
            thumbnailUrl = episode.thumbnailUrl
        )
        registryMutex.withLock {
            val registry = loadRegistryInternal().filter { it.episodeUrl != episode.url }.toMutableList()
            registry.add(0, record)
            saveRegistryInternal(registry)
        }

        record
    }

    private suspend fun downloadChunked(url: String, tempFile: File, expectedMinBytes: Long, onProgress: (Float) -> Unit): Boolean = withContext(Dispatchers.IO) {
        val contentLength = youtubeSize(url) ?: -1L
        Log.d(TAG, "Chunked download clen=$contentLength url=${url.take(120)}...")

        val useOkHttp = contentLength > YOUTUBE_INIT_SEGMENT_BYTES &&
            (expectedMinBytes <= 0 || contentLength >= expectedMinBytes / 4)

        if (!useOkHttp) return@withContext false

        try {
            Pieces.fetch(Pieces.ofBytes(url, contentLength), tempFile, "yt-$contentLength", client, YOUTUBE_HEADERS, parallel = 6, onProgress = onProgress)
        } catch (e: Exception) {
            if (!isActive) tempFile.delete()
            ensureActive()   // cancelled: stop here, don't let the caller try again with FFmpeg
            return@withContext false
        } finally { Pieces.noteOf(tempFile).delete() }

        val downloadedSize = tempFile.length()
        if (downloadedSize <= YOUTUBE_INIT_SEGMENT_BYTES || (contentLength > 0 && downloadedSize < contentLength * 9 / 10)) {
            return@withContext false
        }
        return@withContext true
    }

    private fun downloadYouTubeStreamWithFfmpeg(audioUrl: String, tempFile: File) {
        val headers =
            "User-Agent: $YOUTUBE_USER_AGENT\r\nReferer: https://www.youtube.com/\r\n"
        val session = com.arthenica.ffmpegkit.FFmpegKit.execute(
            "-y -headers \"$headers\" -i \"$audioUrl\" -c copy \"${tempFile.absolutePath}\""
        )
        if (!com.arthenica.ffmpegkit.ReturnCode.isSuccess(session.returnCode)) {
            throw Exception("FFmpeg failed to download YouTube stream: ${session.failStackTrace}")
        }
    }


    /**
     * Tell the Android media scanner about the new file so it shows up
     * immediately in VLC, Poweramp, etc. without requiring a manual rescan.
     */
    private fun notifyMediaStore(file: File) {
        try {
            // Using MediaScannerConnection.scanFile makes the file show up in Music/Audio apps
            android.media.MediaScannerConnection.scanFile(
                context, arrayOf(file.absolutePath), arrayOf("audio/mp4"), null
            )
        } catch (_: Exception) { /* non-fatal */ }
    }

    private fun notifyMediaStoreVideo(file: File) {
        try {
            android.media.MediaScannerConnection.scanFile(
                context, arrayOf(file.absolutePath), arrayOf("video/mp4"), null
            )
        } catch (_: Exception) { /* non-fatal */ }
    }
}
