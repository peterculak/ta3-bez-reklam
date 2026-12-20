package com.ta3.downloader.player

import android.content.Context
import android.view.TextureView
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.ta3.downloader.AppLogger
import com.ta3.downloader.LIVE_CHANNELS
import com.ta3.downloader.LiveChannel
import com.ta3.downloader.LiveTv
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.IOException

/** How often a live channel's picture is made new. */
const val STILL_EVERY_MS = 30_000L

/**
 * The last frame of each live channel's video, kept in the cache so that a card of Naživo has a live picture before its own video
 * plays: taken from a card's video while it plays, and by [LiveSnapshots] for the others.
 */
object LiveStills {
    private const val TAG = "LiveStills"
    private fun dir(context: Context) = File(context.cacheDir, "live_stills").apply { mkdirs() }
    private fun of(context: Context, key: String) = dir(context).listFiles { f -> f.name.startsWith("${key}_") }.orEmpty()

    /** The kept frame as an address, or null. */
    fun of(context: Context, channel: LiveChannel): String? =
        of(context, channel.key).maxByOrNull { it.lastModified() }?.let { "file://${it.absolutePath}" }

    /** Saves what [view] shows now under a new name (an address that coil has not seen); the old frame goes. Null when there is none. */
    fun keep(context: Context, channel: LiveChannel, view: TextureView?): String? {
        val bitmap = view?.takeIf { it.isAvailable }?.getBitmap(640, 360) ?: return null
        return try {
            val old = of(context, channel.key)
            val file = File(dir(context), "${channel.key}_${System.currentTimeMillis()}.jpg")
            file.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, 80, it) }
            old.forEach { it.delete() }
            "file://${file.absolutePath}"
        } catch (e: IOException) {
            AppLogger.w(TAG, "Not kept: ${e.message}"); null
        } finally { bitmap.recycle() }
    }
}

/**
 * One muted player in a view too small to see, which goes round every channel of [LIVE_CHANNELS] once every [STILL_EVERY_MS]: it
 * looks the address up, waits for the first picture and keeps it ([LiveStills]). Only where video may be shown at all
 * ([OnlineVideo]),.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
fun LiveSnapshots(playing: Map<String, String>, onStill: (key: String, address: String) -> Unit) {
    val context = LocalContext.current
    val view = remember { TextureView(context) }
    val latest = rememberUpdatedState(onStill)
    val player = remember {
        ExoPlayer.Builder(context).setMediaSourceFactory(Playback.mediaSourceFactory(context)).build().apply {
            volume = 0f
            setAudioAttributes(CARD_SOUND, false)
            // the smallest picture will do for a still
            trackSelectionParameters = trackSelectionParameters.buildUpon().setMaxVideoSize(640, 360).setForceLowestBitrate(true).build()
            setVideoTextureView(view)
        }
    }
    DisposableEffect(player) { onDispose { player.release() } }
    LaunchedEffect(player) {
        while (true) {
            val started = System.currentTimeMillis()
            if (OnlineVideo.mayShow(null)) for (channel in LIVE_CHANNELS) {
                val address = try { LiveTv.address(channel) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { continue }
                val done = kotlinx.coroutines.CompletableDeferred<Boolean>()
                val listener = object : Player.Listener {
                    override fun onRenderedFirstFrame() { done.complete(true) }
                    override fun onPlayerError(error: androidx.media3.common.PlaybackException) { done.complete(false) }
                }
                player.addListener(listener)
                val seen = try {
                    player.setMediaItem(MediaItem.fromUri(address)); player.prepare(); player.play()
                    withTimeoutOrNull(8_000) { done.await() }
                } finally { player.removeListener(listener) }   // on the main thread, where the player lives
                if (seen == true) {
                    delay(300)
                    LiveStills.keep(context, channel, view)?.let { latest.value(channel.key, it) }
                }
                player.stop()
                player.clearMediaItems()
            }
            delay((STILL_EVERY_MS - (System.currentTimeMillis() - started)).coerceAtLeast(5_000))
        }
    }
    // in the tree and drawn, but too small and too faint to be seen
    Box(Modifier.size(96.dp, 54.dp).alpha(0.02f)) { AndroidView({ view }, Modifier.size(96.dp, 54.dp)) }
}
