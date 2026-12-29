package com.ta3.downloader

import android.content.Context
import androidx.core.content.edit

/**
 * Persistent settings stored in SharedPreferences.
 * Configures how often the background worker runs and which shows to auto-download.
 */
class AppSettings(context: Context) {

    private val prefs = context.getSharedPreferences("ta3_settings", Context.MODE_PRIVATE)

    // ─── Sync interval ─────────────────────────────────────────────────────────

    /** How often (in hours) the background worker checks for new episodes. */
    var syncIntervalHours: Int
        get() = prefs.getInt(KEY_INTERVAL_HOURS, DEFAULT_INTERVAL_HOURS)
        set(v) = prefs.edit { putInt(KEY_INTERVAL_HOURS, v.coerceIn(1, 24)) }

    /** When [feedKey]'s quick check last asked the site (epoch ms, 0 = never), kept across restarts so coming back to the app asks again only once it is old. */
    fun lastQuickCheckAt(feedKey: String): Long = prefs.getLong("last_quick_check_at_$feedKey", 0L)
    fun setLastQuickCheckAt(feedKey: String, at: Long) = prefs.edit { putLong("last_quick_check_at_$feedKey", at) }

    /** How long [feedKey]'s quick checks usually take (ms, 0 = never), kept so the progress circle can pace itself by it. */
    fun lastQuickDurationMs(feedKey: String): Long = prefs.getLong("last_quick_duration_ms_$feedKey", 0L)
    fun setLastQuickDurationMs(feedKey: String, ms: Long) = prefs.edit { putLong("last_quick_duration_ms_$feedKey", ms) }

    /** Subtitles were turned on in the player ([com.ta3.downloader.player.CaptionSwitch]). */
    var subtitles: Boolean
        get() = prefs.getBoolean("subtitles", false)
        set(v) = prefs.edit { putBoolean("subtitles", v) }

    // ─── Per-show enable/disable ────────────────────────────────────────────────

    /** Returns whether a given show is enabled for auto-download. Default: true. */
    fun isShowEnabled(showName: String): Boolean =
        prefs.getBoolean("show_enabled_$showName", true)

    fun setShowEnabled(showName: String, enabled: Boolean) =
        prefs.edit { putBoolean("show_enabled_$showName", enabled) }

    /** The user's choice, else the channel's built-in default (e.g. "Na telo" skips short clips), else 0. */
    fun getMinDurationMinutes(showName: String): Int =
        prefs.getInt("min_duration_$showName", defaultMinDurationMinutes(showName))

    fun setMinDurationMinutes(showName: String, minutes: Int) =
        prefs.edit { putInt("min_duration_$showName", minutes) }

    /** The shows of [channel] that are downloaded by themselves. */
    fun enabledShows(channel: ShowChannel): List<Show> = channel.autoShows.filter { isShowEnabled(it.name) }

    fun enabledYouTubeChannels(): List<YouTubeChannel> =
        CustomChannelManager.getAllYouTubeChannels().filter { isShowEnabled(it.name) }

    /** The theme chosen in Nastavenia ([com.ta3.downloader.ui.Look]). */
    var look: com.ta3.downloader.ui.AppLook
        get() = com.ta3.downloader.ui.AppLook.entries.firstOrNull { it.name == prefs.getString("look", null) } ?: com.ta3.downloader.ui.AppLook.CLASSIC
        set(v) = prefs.edit { putString("look", v.name) }

    // ─── Library look ───────────────────────────────────────────────────────────

    /** Channels and shows as a picture grid (true) or a list. */
    var gridView: Boolean
        get() = prefs.getBoolean("grid_view", true)
        set(v) = prefs.edit { putBoolean("grid_view", v) }

    /** How channel pages order their shows ([ShowsSort.ordinal]); absent means the newest first. */
    var showsSort: ShowsSort
        get() = ShowsSort.entries.getOrElse(prefs.getInt("shows_sort", ShowsSort.NEWEST.ordinal)) { ShowsSort.NEWEST }
        set(v) = prefs.edit { putInt("shows_sort", v.ordinal) }

    /** Stiahnuté's tip about swiping a row to delete it has been read or followed. */
    var swipeTipSeen: Boolean
        get() = prefs.getBoolean("swipe_delete_tip_seen", false)
        set(v) = prefs.edit { putBoolean("swipe_delete_tip_seen", v) }

    /** The latest picture seen for a show, used on its tile until its episodes load again. */
    fun showPicture(showName: String): String? = prefs.getString("show_pic_$showName", null)

    fun setShowPicture(showName: String, url: String) = prefs.edit { putString("show_pic_$showName", url) }

    // ─── Reordering ──────────────────────────────────────────────────────────────

    var mainTabOrder: List<String>
        get() = prefs.getString("main_tab_order", null)?.split(",")?.filter { it.isNotBlank() } ?: listOf("EPISODES", "STVR", "YOUTUBE", "DOWNLOADS", "PREHRAJ", "SETTINGS")
        set(v) = prefs.edit { putString("main_tab_order", v.joinToString(",")) }

    /** The user's order of a channel's shows (names); empty when never changed. */
    fun showOrder(channel: ShowChannel): List<String> =
        prefs.getString("${channel.key}_show_order", null)?.split(",")?.filter { it.isNotBlank() } ?: emptyList()
    fun setShowOrder(channel: ShowChannel, names: List<String>) = prefs.edit { putString("${channel.key}_show_order", names.joinToString(",")) }

    /** Last selected 2nd-level chip per tab ([ShowChannel.key], "yt"). */
    fun selectedChip(tab: String): String? = prefs.getString("selected_chip_$tab", null)
    fun setSelectedChip(tab: String, name: String) = prefs.edit { putString("selected_chip_$tab", name) }

    var ytChannelOrder: List<String>
        get() = prefs.getString("yt_channel_order", null)?.split(",")?.filter { it.isNotBlank() } ?: emptyList()
        set(v) = prefs.edit { putString("yt_channel_order", v.joinToString(",")) }

    var sectionOrder: List<String>
        get() {
            val saved = prefs.getString("section_order", null)?.split(",")?.filter { it.isNotBlank() }
            if (saved != null) {
                val order = saved.filter { it != "tabs" }.toMutableList()
                if (!order.contains("tyzden")) {
                    val ta3Idx = order.indexOf("ta3")
                    if (ta3Idx >= 0) order.add(ta3Idx + 1, "tyzden")
                    else order.add("tyzden")
                }
                if (!order.contains("prehraj")) order.add("prehraj")
                if (!order.contains("markiza")) {
                    val stvrIdx = order.indexOf("stvr")
                    if (stvrIdx >= 0) order.add(stvrIdx + 1, "markiza") else order.add("markiza")
                }
                // YouTube became the first channel: moved there once, after that it stays where the user drags it
                if (!prefs.getBoolean(KEY_YT_FIRST, false)) return ytFirst(order).also { sectionOrder = it }
                return order
            }
            return listOf("yt", "ta3", "stvr", "markiza", "tyzden", "prehraj")
        }
        set(v) = prefs.edit { putString("section_order", v.joinToString(",")); putBoolean(KEY_YT_FIRST, true) }

    // ─── First-run flag ─────────────────────────────────────────────────────────

    var autoDownloadEnabled: Boolean
        get() = prefs.getBoolean(KEY_AUTO_DOWNLOAD, true)
        set(v) = prefs.edit { putBoolean(KEY_AUTO_DOWNLOAD, v) }

    /** If true, background downloads only run on Wi-Fi (UNMETERED). Default: true. */
    var wifiOnlyDownload: Boolean
        get() = prefs.getBoolean(KEY_WIFI_ONLY, true)
        set(v) = prefs.edit { putBoolean(KEY_WIFI_ONLY, v) }

    /** Automatic downloads are saved with the picture, which is fetched on Wi-Fi only. */
    var autoDownloadVideo: Boolean
        get() = prefs.getBoolean("auto_download_video", true)
        set(v) = prefs.edit { putBoolean("auto_download_video", v) }

    /** For people with unlimited data: videos are saved on mobile data too, outside roaming. See [videoOnMobileEffective]. */
    var videoOnMobile: Boolean
        get() = prefs.getBoolean("video_on_mobile", false)
        set(v) = prefs.edit { putBoolean("video_on_mobile", v) }

    /** [videoOnMobile] counts only while automatic downloads and their videos are on and "Iba cez Wi-Fi" is off. */
    val videoOnMobileEffective: Boolean
        get() = videoOnMobile && autoDownloadEnabled && autoDownloadVideo && !wifiOnlyDownload

    /** Recordings of a show whose suggested cuts have been right are cut without asking. */
    var autoCut: Boolean
        get() = prefs.getBoolean("auto_cut", true)
        set(v) = prefs.edit { putBoolean("auto_cut", v) }

    /** The AI on the phone ([CutAi]) finds cuts the phone isn't sure of. */
    var cutAi: Boolean
        get() = prefs.getBoolean("cut_ai", false)
        set(v) = prefs.edit { putBoolean("cut_ai", v) }

    /** What the user has taken off Domov ([com.ta3.downloader.ui.HomeSections]); what is new there is on by itself. */
    var homeHidden: Set<String>
        get() = prefs.getStringSet("home_hidden", emptySet())!!.toSet()
        set(v) = prefs.edit { putStringSet("home_hidden", v) }

    /** As [previewsNoticeShown], for the notice about what is on Domov. */
    var homeNoticeShown: Int
        get() = prefs.getInt("home_notice_shown", 0)
        set(v) = prefs.edit { putInt("home_notice_shown", v) }

    /** As [previewsNoticeShown], for the sheet about the glass theme. */
    var lookNoticeShown: Int
        get() = prefs.getInt("look_sheet_shown", 0)
        set(v) = prefs.edit { putInt("look_sheet_shown", v) }

    /** Downloads show their progress on the locked screen ([LiveProgress]). */
    var liveProgress: Boolean
        get() = prefs.getBoolean("live_progress", true)
        set(v) = prefs.edit { putBoolean("live_progress", v) }

    /** As [previewsNoticeShown], for the notice about it. */
    var liveNoticeShown: Int
        get() = prefs.getInt("live_notice_shown", 0)
        set(v) = prefs.edit { putInt("live_notice_shown", v) }

    /** An episode watched for a while (in a card, the large card or the player) is downloaded with its video, on Wi-Fi. */
    var scrollDownload: Boolean
        get() = prefs.getBoolean("scroll_download", true)
        set(v) = prefs.edit { putBoolean("scroll_download", v) }

    /** How many were downloaded by watching today ([SCROLL_PER_DAY] at most a day). */
    fun scrollToday(): Int {
        val today = java.time.LocalDate.now().toString()
        return if (prefs.getString("scroll_day", "") == today) prefs.getInt("scroll_count", 0) else 0
    }
    fun scrollCounted() {
        val n = scrollToday() + 1
        prefs.edit { putString("scroll_day", java.time.LocalDate.now().toString()); putInt("scroll_count", n) }
    }

    /** An episode downloaded as sound is opened with its video from the internet. */
    var onlineVideoOnWifi: Boolean
        get() = prefs.getBoolean("online_video_wifi", true)
        set(v) = prefs.edit { putBoolean("online_video_wifi", v) }
    var onlineVideoOnMobile: Boolean
        get() = prefs.getBoolean("online_video_mobile", false)
        set(v) = prefs.edit { putBoolean("online_video_mobile", v) }
    /** Videos that aren't downloaded play by themselves, in the cards and on top of a channel. */
    var previewsOnWifi: Boolean
        get() = prefs.getBoolean("previews_wifi", true)
        set(v) = prefs.edit { putBoolean("previews_wifi", v) }
    var previewsOnMobile: Boolean
        get() = prefs.getBoolean("previews_mobile", false)
        set(v) = prefs.edit { putBoolean("previews_mobile", v) }
    /** A preview in a card on Home that has played for a while rises into the large card by itself, as on YouTube. */
    var previewsRise: Boolean
        get() = prefs.getBoolean("previews_rise", false)
        set(v) = prefs.edit { putBoolean("previews_rise", v) }
    /** In how many runs of the app the notice about them has been shown; [PREVIEWS_NOTICE_DONE] = answered. */
    var previewsNoticeShown: Int
        get() = prefs.getInt("previews_notice_shown", 0)
        set(v) = prefs.edit { putInt("previews_notice_shown", v) }

    // ─── Auto-delete ────────────────────────────────────────────────────────────

    var autoDeleteEnabled: Boolean
        get() = prefs.getBoolean(KEY_AUTO_DELETE, true)
        set(v) = prefs.edit { putBoolean(KEY_AUTO_DELETE, v) }

    var autoDeleteDays: Int
        get() = prefs.getInt(KEY_AUTO_DELETE_DAYS, 7)
        set(v) = prefs.edit { putInt(KEY_AUTO_DELETE_DAYS, v) }

    /** The same for videos, which take ten times the space. */
    var autoDeleteVideoDays: Int
        get() = prefs.getInt("auto_delete_video_days", 3)
        set(v) = prefs.edit { putInt("auto_delete_video_days", v) }

    /** If true, auto-delete never touches YouTube downloads. Default: false (old auto-downloaded ones are purged). */
    var keepYoutubeDownloads: Boolean
        get() = prefs.getBoolean("keep_youtube_downloads", false)
        set(v) = prefs.edit { putBoolean("keep_youtube_downloads", v) }

    // ─── App self-update ───────────────────────────────────────────────────────

    /** Download and install new releases from GitHub automatically. Default: true. */
    var autoUpdateEnabled: Boolean
        get() = prefs.getBoolean("auto_update_enabled", true)
        set(v) = prefs.edit { putBoolean("auto_update_enabled", v) }

    /** Epoch millis of the last completed update check (0 = never). */
    var lastUpdateCheckMs: Long
        get() = prefs.getLong("last_update_check_ms", 0L)
        set(v) = prefs.edit { putLong("last_update_check_ms", v) }

    /** Why a downloaded release can't install by itself: "versionCode:[UpdateNeeds]". */
    var updateNeeds: String
        get() = prefs.getString("update_needs", "") ?: ""
        set(v) = prefs.edit { putString("update_needs", v) }
    /** The install session Android is busy with; answers about older ones are ignored. */
    var updateSession: Int
        get() = prefs.getInt("update_session", -1)
        set(v) = prefs.edit(commit = true) { putInt("update_session", v) }
    /** When the user last tapped to install: only then does the app say that it has been updated. */
    var updateAskedMs: Long
        get() = prefs.getLong("update_asked_ms", 0L)
        set(v) = prefs.edit(commit = true) { putLong("update_asked_ms", v) }
    /** When the user was sent to Android's page to allow updates: the update carries on when they are back. */
    var updatePermissionMs: Long
        get() = prefs.getLong("update_permission_ms", 0L)
        set(v) = prefs.edit(commit = true) { putLong("update_permission_ms", v) }
    /** "Neskôr": no notice about updates before this. */
    var updateLaterUntilMs: Long
        get() = prefs.getLong("update_later_until_ms", 0L)
        set(v) = prefs.edit { putLong("update_later_until_ms", v) }
    var updateNotifiedMs: Long
        get() = prefs.getLong("update_notified_ms", 0L)
        set(v) = prefs.edit { putLong("update_notified_ms", v) }

    /** yyyy-MM-dd of the last auto-download run that fetched every source without errors ("" = never). */
    var lastAutoDownloadDay: String
        get() = prefs.getString("last_auto_download_day", "") ?: ""
        set(v) = prefs.edit { putString("last_auto_download_day", v) }

    // ─── Prehraj.to credentials ────────────────────────────────────────────────

    var prehrajEmail: String
        get() = prefs.getString("prehraj_email", "") ?: ""
        set(value) = prefs.edit().putString("prehraj_email", value).apply()

    var prehrajPassword: String
        get() = prefs.getString("prehraj_password", "") ?: ""
        set(value) = prefs.edit().putString("prehraj_password", value).apply()
        
    var loggingEnabled: Boolean
        get() = prefs.getBoolean("logging_enabled", false)
        set(value) = prefs.edit().putBoolean("logging_enabled", value).apply()

    companion object {
        const val PREVIEWS_NOTICE_DONE = 100
        private const val KEY_INTERVAL_HOURS = "sync_interval_hours"
        private const val KEY_AUTO_DOWNLOAD = "auto_download_enabled"
        private const val KEY_WIFI_ONLY = "wifi_only_download"
        private const val KEY_AUTO_DELETE = "auto_delete_enabled"
        private const val KEY_AUTO_DELETE_DAYS = "auto_delete_days"
        private const val KEY_PREHRAJ_EMAIL = "prehraj_email"
        private const val KEY_PREHRAJ_PASSWORD = "prehraj_password"
        const val DEFAULT_INTERVAL_HOURS = 1
        val INTERVAL_OPTIONS = listOf(1, 2, 3, 6, 12, 24)
        val AUTO_DELETE_DAYS_OPTIONS = listOf(3, 7, 14, 30)
        /** Default minimum length for YouTube channels the user added themselves (they tend to carry lots of short clips). */
        const val DEFAULT_CUSTOM_CHANNEL_MIN_MINUTES = 10

        /**
         * Minimum episode length used until the user picks one: the default of a channel the app came with, 0 for the shows
         * of [SHOW_CHANNELS], and [DEFAULT_CUSTOM_CHANNEL_MIN_MINUTES] for any other (custom YouTube) channel.
         */
        fun defaultMinDurationMinutes(showName: String): Int {
            (STARTING_CHANNELS + JOJ24_SHOWS).find { it.name == showName }?.let { return it.defaultMinDurationMinutes }
            return if (channelOf(showName).let { it != null && it !== Joj24Channel }) 0 else DEFAULT_CUSTOM_CHANNEL_MIN_MINUTES
        }
        val MIN_DURATION_OPTIONS = listOf(0, 5, 10, 15, 30)
        private const val KEY_YT_FIRST = "yt_first"
        internal fun ytFirst(order: List<String>): List<String> = listOf("yt") + (order - "yt")
    }
}
