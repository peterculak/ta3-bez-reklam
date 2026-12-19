package com.ta3.downloader

import java.time.Instant
import java.time.ZoneId

/** What "Uvoľniť miesto" clears. */
sealed interface FreeRule {
    /** Videos downloaded more than [days] days ago. */
    data class OlderThan(val days: Int) : FreeRule
    /** Videos downloaded before local midnight. */
    data object BeforeToday : FreeRule
    /** Every video of one channel ([label] as [com.ta3.downloader.ui.channelLabel] gives it, before the " • "). */
    data class Channel(val label: String) : FreeRule
}

/** What a rule would do: [remove] (videos only), and what it leaves although it covers it. */
data class FreePlan(
    val remove: List<DownloadedFile>,
    /** Sound files the rule covers: they always stay. */
    val keptSoundBytes: Long,
    /** Videos the rule covers but that were downloaded by hand, are of unknown origin, or are YouTube kept in Nastavenia. */
    val keptOtherBytes: Long
) {
    val removeBytes get() = remove.sumOf { it.fileSizeBytes }
}

/** One channel's share of the storage. */
data class ChannelUse(val channel: String, val videoBytes: Long, val soundBytes: Long)

/** The picking behind "Uvoľniť miesto", with no files or settings of its own so it can be tested. */
object FreeSpace {
    /** Bytes free on the phone where downloads go; null when it can't be read. */
    fun freeBytes(): Long? = try { android.os.StatFs(downloadsDir().path).availableBytes } catch (_: Exception) { null }

    fun isVideo(f: DownloadedFile) = f.localPath.endsWith(".mp4", ignoreCase = true)

    /**
     * Picks what [rule] removes of [files]. Only automatic videos ([isAutomatic]) go; sound stays whatever the rule.
     * [keepYoutube] spares YouTube videos from the age rules (naming a channel overrides it). [modifiedAt] is the
     * fallback date of a file with no download time; a file with neither is left alone.
     */
    fun plan(
        files: List<DownloadedFile>, rule: FreeRule, now: Long, keepYoutube: Boolean,
        channelOf: (DownloadedFile) -> String, zone: ZoneId = ZoneId.systemDefault(), modifiedAt: (DownloadedFile) -> Long = { 0L }
    ): FreePlan {
        val cutoff = when (rule) {
            is FreeRule.OlderThan -> now - rule.days * 24L * 60L * 60L * 1000L
            FreeRule.BeforeToday -> Instant.ofEpochMilli(now).atZone(zone).toLocalDate().atStartOfDay(zone).toInstant().toEpochMilli()
            is FreeRule.Channel -> 0L
        }
        fun covered(f: DownloadedFile): Boolean = if (rule is FreeRule.Channel) channelOf(f) == rule.label else {
            val at = f.downloadedAt.takeIf { it > 0 } ?: modifiedAt(f)
            at in 1..<cutoff
        }
        val remove = ArrayList<DownloadedFile>()
        var sound = 0L
        var other = 0L
        for (f in files) {
            if (!covered(f)) continue
            if (!isVideo(f)) { sound += f.fileSizeBytes; continue }
            val spared = !isAutomatic(f.source) || (rule !is FreeRule.Channel && keepYoutube && isYouTube(f))
            if (spared) other += f.fileSizeBytes else remove.add(f)
        }
        return FreePlan(remove, sound, other)
    }

    /** Video and sound per channel, largest first. */
    fun storage(files: List<DownloadedFile>, channelOf: (DownloadedFile) -> String): List<ChannelUse> =
        files.groupBy(channelOf).map { (c, fs) ->
            ChannelUse(c, fs.filter(::isVideo).sumOf { it.fileSizeBytes }, fs.filterNot(::isVideo).sumOf { it.fileSizeBytes })
        }.sortedByDescending { it.videoBytes + it.soundBytes }

    private fun isYouTube(f: DownloadedFile) =
        f.episodeUrl.contains("youtube.com") || f.episodeUrl.contains("youtu.be") || f.localPath.contains("/YouTube/")
}
