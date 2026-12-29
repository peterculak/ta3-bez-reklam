package com.ta3.downloader

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.animation.ValueAnimator
import android.os.Bundle
import android.view.ViewTreeObserver
import android.view.animation.LinearInterpolator
import androidx.compose.ui.platform.ComposeView
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import android.content.Context
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import com.ta3.downloader.player.PipActivity
import com.ta3.downloader.player.PipFrame
import com.ta3.downloader.ui.DownloaderApp
import com.ta3.downloader.ui.SplashLine
import com.ta3.downloader.ui.theme.TA3Theme

class MainActivity : PipActivity() {

    private val viewModel: MainViewModel by viewModels()

    private val requestNotificationPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* granted or denied — worker still runs, just won't notify */ }

    override fun onStart() {
        super.onStart()
        viewModel.refreshIfStale()
        LanShare.ensure(this)
    }

    /** While the app is on screen, downloads show their progress in it; their tray icon waits until it closes (see NotificationHelper.trayWatch) — and one promoted earlier goes away at once on reopening. */
    override fun onResume() {
        super.onResume()
        AppVisible.isVisible = true
        NotificationManagerCompat.from(this).cancel(NotificationHelper.NOTIF_ID_FOREGROUND)
        LiveProgress.hide(this)
    }

    override fun onPause() {
        AppVisible.isVisible = false
        super.onPause()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // YouTube's start in blue only when opened from the launcher; it waits for nothing, the page loads under it
        val fromLauncher = savedInstanceState == null && intent?.action == Intent.ACTION_MAIN
        val splash = if (fromLauncher && ValueAnimator.areAnimatorsEnabled()) SplashLine(this) else null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            splashScreen.setOnExitAnimationListener { view ->
                if (splash != null) {
                    // Android's picture of the mark fades, then our own drawing takes over from the same moment
                    val done = Runnable { view.remove(); splash.begin() }
                    val icon = view.iconView
                    if (icon != null) icon.animate().alpha(0f).setDuration(120).setInterpolator(LinearInterpolator()).withEndAction(done).start() else done.run()
                } else if (ValueAnimator.areAnimatorsEnabled()) {
                    // any other start: the whole splash fades over the page
                    view.animate().alpha(0f).setDuration(120).setInterpolator(LinearInterpolator()).withEndAction { view.remove() }.start()
                } else view.remove()
            }
        }
        // the screen is on its way up: a download worker started from here must not race ahead of onResume into the tray
        AppVisible.isVisible = true
        enableEdgeToEdge()

        // Set up notification channel (safe to call multiple times)
        NotificationHelper.createChannel(this)

        // Request POST_NOTIFICATIONS on Android 13+
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                requestNotificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }

        // Request battery optimization exemption so background downloads run reliably
        try {
            val prefs = getSharedPreferences("ta3_settings", Context.MODE_PRIVATE)
            val askedBattery = prefs.getBoolean("asked_battery_opt", false)
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            if (!pm.isIgnoringBatteryOptimizations(packageName) && !askedBattery) {
                prefs.edit().putBoolean("asked_battery_opt", true).apply()
                val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
                intent.data = Uri.parse("package:$packageName")
                startActivity(intent)
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }

        // The app crashed last time: offer to send the logs straight away
        if (savedInstanceState == null && AppLogger.takeCrashPending(this)) {
            android.app.AlertDialog.Builder(this)
                .setTitle("Aplikácia minule spadla")
                .setMessage("Pošli záznam o chybe, nech sa dá opraviť.")
                .setPositiveButton("Zdieľať logy") { _, _ -> AppLogger.share(this) }
                .setNegativeButton("Teraz nie", null)
                .show()
        }

        AppLogger.i("MainActivity", "App opened (coldStart=${savedInstanceState == null}, action=${intent?.action}, network=${NetworkLogger.describe(this)})")

        // Schedule periodic background worker
        val settings = AppSettings(this)
        if (settings.autoDownloadEnabled) {
            AutoDownloadWorker.schedule(this, settings.syncIntervalHours)
        }
        JojShowsRefreshWorker.schedule(this)

        // Only trigger auto-download check on a fresh cold-start from the launcher, 
        // not when rotating the screen or receiving a shared video from YouTube
        if (savedInstanceState == null && intent?.action == Intent.ACTION_MAIN) {
            AutoDownloadWorker.runNow(this)
        }

        if (savedInstanceState == null || intent?.action !in setOf(ACTION_OPEN_PLAYER, ACTION_UPDATE, ACTION_OPEN_DOWNLOAD, ACTION_OPEN_RASPBERRY, ACTION_OPEN_DOWNLOADS)) handleIntent(intent)

        com.ta3.downloader.ui.Look.start(this)
        val frame = PipFrame(this, this).apply {
            addView(ComposeView(context).apply {
                setContent {
                    TA3Theme {
                        DownloaderApp(viewModel = viewModel)
                        com.ta3.downloader.ui.LanAskDialog()
                        com.ta3.downloader.ui.PiChoiceHost()
                    }
                }
            })
            if (splash != null) addView(splash)
        }
        setContentView(frame)
        if (splash != null) frame.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                frame.viewTreeObserver.removeOnPreDrawListener(this)
                // before Android 12 there is no picture to wait for; from it, if Android never says its picture is done, start anyway after a second
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) splash.begin() else frame.postDelayed({ splash.begin() }, 1000)
                return true
            }
        })
    }

    /** YouTube's: the window grows into the video's page, also when it was in the corner before. */
    override fun onEnlarged() {
        if (com.ta3.downloader.player.PlayerStage.pageShown) return
        com.ta3.downloader.player.PlayerStage.atOnce = true
        viewModel.openPlayer()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    companion object {
        /** The playback notification: shows the player of what is playing. */
        const val ACTION_OPEN_PLAYER = "com.ta3.downloader.OPEN_PLAYER"
        /** The "new version is ready" notification: installs it. */
        const val ACTION_UPDATE = "com.ta3.downloader.UPDATE"
        /** A video tapped on a home screen widget: opens its page over Stiahnuté. */
        const val ACTION_OPEN_DOWNLOAD = "com.ta3.downloader.OPEN_DOWNLOAD"
        /** A download's live bar: opens Stiahnuté. */
        const val ACTION_OPEN_DOWNLOADS = "com.ta3.downloader.OPEN_DOWNLOADS"
        /** The "film is on the Raspberry Pi" notification: opens those films. */
        const val ACTION_OPEN_RASPBERRY = "com.ta3.downloader.OPEN_RASPBERRY"
    }

    private fun handleIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_VIEW) {
            val id = intent.dataString?.let(::youTubeVideoId) ?: return
            val url = "https://www.youtube.com/watch?v=$id"
            lifecycleScope.launch {
                // its title and channel for the page; without them it still plays
                val episode = runCatching { YouTubeScraper.resolveSharedVideoDetails(url) }.getOrElse { Episode("YouTube", "", url = url, showName = "YouTube") }
                    .copy(thumbnailUrl = YouTubeScraper.thumbnailFor(id))
                com.ta3.downloader.player.Playback.playFound(this@MainActivity, FoundVideo(episode, channel = episode.showName))
            }
            return
        }
        if (intent?.action == ACTION_OPEN_PLAYER) {
            viewModel.openPlayer()
            return
        }
        if (intent?.action == ACTION_OPEN_RASPBERRY || intent?.action == ACTION_OPEN_DOWNLOADS) {
            viewModel.openDownloads(raspberry = intent.action == ACTION_OPEN_RASPBERRY)
            return
        }
        if (intent?.action == ACTION_OPEN_DOWNLOAD) {
            intent.getStringExtra(com.ta3.downloader.widget.WidgetActionActivity.EXTRA_PATH)?.let { viewModel.openDownloadedPath(this, it) }
            return
        }
        if (intent?.action == ACTION_UPDATE) {
            UpdateManager.updateNow(this)
            return
        }
        if (intent?.action == Intent.ACTION_SEND && intent.type == "text/plain") {
            val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT) ?: return
            
            // Extract the YouTube URL using regex
            val regex = Regex("""(https?://(?:www\.)?(?:youtube\.com/watch\?v=|youtu\.be/)[a-zA-Z0-9_-]+)""")
            val match = regex.find(sharedText)
            
            val channelRegex = Regex("""(https?://(?:www\.)?youtube\.com/(?:@|channel/)[a-zA-Z0-9_-]+)""")
            val channelMatch = channelRegex.find(sharedText)
            
            if (match != null) {
                val url = match.value
                viewModel.promptSharedYouTubeVideo(url)
            } else if (channelMatch != null) {
                var url = channelMatch.value
                if (!url.endsWith("/videos") && !url.endsWith("/streams")) {
                    url += "/videos"
                }
                
                val nameMatch = Regex("""^(.*?)\s*-?\s*YouTube\s*https?://""").find(sharedText)
                var name = nameMatch?.groupValues?.get(1)?.trim() ?: ""
                
                if (name.isEmpty()) {
                    name = Regex("""@([a-zA-Z0-9_-]+)""").find(url)?.groupValues?.get(1) ?: "Neznámy kanál"
                }
                
                viewModel.setPendingSharedChannel(url, name)
            }
        }
    }
}

/** The video's id in a YouTube link: watch?v=, youtu.be/, /shorts/, /live/ or /embed/; null for any other link. */
internal fun youTubeVideoId(link: String): String? =
    Regex("""(?:[?&]v=|youtu\.be/|/(?:shorts|live|embed)/)([A-Za-z0-9_-]{11})""").find(link)?.groupValues?.get(1)
