package com.ta3.downloader.widget

import android.app.Activity
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import com.ta3.downloader.DownloadManager
import com.ta3.downloader.MainActivity
import com.ta3.downloader.player.Playback
import kotlinx.coroutines.runBlocking

/** No UI: every tap on a widget or the "new episodes" notification lands here, then plays the video or opens it in the app. */
class WidgetActionActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val path = intent.getStringExtra(EXTRA_PATH)
        val action = intent.getStringExtra(EXTRA_ACTION)
        val items = runBlocking { WidgetData.items(applicationContext) }
        // the notification may hold an episode that isn't among the widgets' newest any more
        val file = items.firstOrNull { it.localPath == path }
            ?: runBlocking { DownloadManager(applicationContext).loadRegistry() }.firstOrNull { it.localPath == path }
        if (file == null || (action != ACTION_PLAY && action != ACTION_OPEN)) {
            Toast.makeText(applicationContext, "Súbor sa nenašiel", Toast.LENGTH_SHORT).show()
        } else if (action == ACTION_PLAY && Widgets.nowPath == java.io.File(file.localPath).absolutePath) {
            // the video the player is on already: ▶/⏸ pauses or carries on
            Playback.withController(applicationContext) { c -> if (c.isPlaying) c.pause() else c.play() }
        } else if (action == ACTION_PLAY) {
            Playback.playFiles(applicationContext, if (file in items) items else listOf(file) + items, from = file, open = false)
        } else {
            DownloadNews.opened(applicationContext, file)
            startActivity(Intent(this, MainActivity::class.java).apply {
                this.action = MainActivity.ACTION_OPEN_DOWNLOAD
                putExtra(EXTRA_PATH, file.localPath)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            })
        }
        finish()
        if (Build.VERSION.SDK_INT >= 34) {
            overrideActivityTransition(OVERRIDE_TRANSITION_OPEN, 0, 0)
            overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0)
        } else {
            @Suppress("DEPRECATION") overridePendingTransition(0, 0)
        }
    }

    companion object {
        const val EXTRA_PATH = "path"
        const val EXTRA_ACTION = "action"
        const val ACTION_PLAY = "play"
        const val ACTION_OPEN = "open"

        /** The intent a widget tap carries (small widget: complete; large widget: the fill-in). */
        fun uri(action: String, path: String): android.net.Uri = android.net.Uri.parse("ta3widget://$action/${path.hashCode()}")
    }
}
