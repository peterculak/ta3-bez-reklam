package com.ta3.downloader.player

import com.ta3.downloader.ui.YtIcons
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.CastConnected
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material.icons.outlined.Cast
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.mediarouter.media.MediaRouteSelector
import androidx.mediarouter.media.MediaRouter
import com.google.android.gms.cast.CastDevice
import com.google.android.gms.cast.CastMediaControlIntent
import com.google.android.gms.cast.framework.CastContext
import com.google.android.gms.cast.framework.CastOptions
import com.google.android.gms.cast.framework.CastSession
import com.google.android.gms.cast.framework.OptionsProvider
import com.google.android.gms.cast.framework.SessionManagerListener
import com.google.android.gms.cast.framework.SessionProvider
import com.google.android.gms.cast.framework.media.CastMediaOptions
import com.ta3.downloader.AppLogger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Google Cast set-up: Google's standard video receiver; the notification and lock screen stay [PlaybackService]'s. */
class TvOptions : OptionsProvider {
    override fun getCastOptions(context: Context): CastOptions = CastOptions.Builder()
        .setReceiverApplicationId(CastMediaControlIntent.DEFAULT_MEDIA_RECEIVER_APPLICATION_ID)
        .setCastMediaOptions(CastMediaOptions.Builder().setMediaSessionEnabled(false).setNotificationOptions(null).build())
        .setStopReceiverApplicationWhenEndingSession(true)
        // the queue lives in the service: without it there is nothing to take up again
        .setResumeSavedSession(false)
        .build()

    override fun getAdditionalSessionProviders(context: Context): List<SessionProvider>? = null
}

/** A TV on the Wi-Fi: one with Google Cast ([route]) or, without it, with DLNA ([renderer]). */
class TvDevice internal constructor(val name: String, internal val host: String?, internal val route: MediaRouter.RouteInfo? = null, internal val renderer: Dlna.Renderer? = null)

/** Finding TVs on the Wi-Fi (Google Cast: Google TV, Chromecast; DLNA: Samsung) and being connected to one. */
object Tv {
    private const val TAG = "Tv"

    /** The TV playing now, null when the phone plays. */
    var device by mutableStateOf<String?>(null)
        private set
    var connecting by mutableStateOf(false)
        private set
    /** How much of a video the phone is fetching for the TV is there (0..1), null when none is. */
    var fetched by mutableStateOf<Float?>(null)
        internal set
    var found by mutableStateOf<List<TvDevice>>(emptyList())
        private set

    /** What [PlaybackService] does when casting begins and ends. */
    interface Sessions {
        fun onTv(link: TvLink)
        /** [play]: carry on playing on the phone (the TV was playing and stopped from here, not switched off). */
        fun onPhone(play: Boolean)
    }

    private var cast: CastContext? = null
    private var listener: SessionManagerListener<CastSession>? = null
    private var backToPhone = false
    private var sessions: Sessions? = null
    /** The TV playing over DLNA. */
    private var dlna: DlnaLink? = null
    private var reaching: Job? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val selector = MediaRouteSelector.Builder().addControlCategory(
        CastMediaControlIntent.categoryForCast(CastMediaControlIntent.DEFAULT_MEDIA_RECEIVER_APPLICATION_ID)
    ).build()

    /** Called by the service; a phone without Google Play services simply never finds a TV. */
    fun connect(context: Context, sessions: Sessions) {
        val app = context.applicationContext
        this.sessions = sessions
        val l = object : SessionManagerListener<CastSession> {
            override fun onSessionStarting(s: CastSession) { connecting = true }
            override fun onSessionStarted(s: CastSession, id: String) = started(s)
            override fun onSessionResumed(s: CastSession, wasSuspended: Boolean) = started(s)
            private fun started(s: CastSession) {
                connecting = false
                backToPhone = false
                device = s.castDevice?.friendlyName ?: "TV"
                AppLogger.i(TAG, "Casting to $device (${s.castDevice?.modelName})")
                sessions.onTv(CastLink(s))
            }
            override fun onSessionStartFailed(s: CastSession, error: Int) {
                connecting = false
                notConnected(app, "$error")
            }
            override fun onSessionEnded(s: CastSession, error: Int) {
                AppLogger.i(TAG, "Casting ended ($error, back to phone=$backToPhone)")
                connecting = false
                device = null
                sessions.onPhone(backToPhone)
                backToPhone = false
            }
            override fun onSessionEnding(s: CastSession) {}
            override fun onSessionResuming(s: CastSession, id: String) {}
            override fun onSessionResumeFailed(s: CastSession, error: Int) {}
            override fun onSessionSuspended(s: CastSession, reason: Int) { AppLogger.w(TAG, "Connection to the TV dropped ($reason)") }
        }
        listener = l
        try {
            CastContext.getSharedInstance(app, ContextCompat.getMainExecutor(app))
                .addOnSuccessListener { c ->
                    if (listener !== l) return@addOnSuccessListener // the service is gone already
                    cast = c
                    c.sessionManager.addSessionManagerListener(l, CastSession::class.java)
                }
                .addOnFailureListener { AppLogger.w(TAG, "No Google Cast on this phone: ${it.message}") }
        } catch (e: Exception) {
            AppLogger.w(TAG, "No Google Cast on this phone: ${e.message}")
        }
    }

    /** The service is going: nothing is left to control the TV, so it stops too. */
    fun disconnect(context: Context) {
        listener?.let { cast?.sessionManager?.removeSessionManagerListener(it, CastSession::class.java) }
        listener = null
        sessions = null
        reaching?.cancel()
        dlna?.close(stop = true)
        if (device != null && dlna == null) cast?.sessionManager?.endCurrentSession(true)
        dlna = null
        device = null
        connecting = false
    }

    private fun notConnected(context: Context, why: String) {
        TvVideos.only(emptySet())
        AppLogger.e(TAG, "Could not connect to the TV: $why")
        android.widget.Toast.makeText(context, "K televízoru sa nepodarilo pripojiť", android.widget.Toast.LENGTH_SHORT).show()
    }

    fun play(context: Context, tv: TvDevice) {
        if (if (tv.route != null) cast == null else sessions == null) return
        connecting = true
        // a YouTube video goes through the phone: get it ready while the TV is still connecting
        Playback.tvFetchOf(Playback.controllerOrNull()?.currentMediaItem)?.let { TvVideos.prepare(context, it) }
        if (tv.route != null) MediaRouter.getInstance(context.applicationContext).selectRoute(tv.route)
        else if (tv.renderer != null) reach(context.applicationContext, tv.renderer)
    }

    private fun reach(context: Context, renderer: Dlna.Renderer) {
        reaching?.cancel()
        reaching = scope.launch {
            lateinit var link: DlnaLink
            link = DlnaLink(renderer) { if (dlna === link) leave(stop = false, play = false) }
            val there = link.reach()
            connecting = false
            if (!there) { link.close(stop = false); notConnected(context, renderer.name); return@launch }
            dlna = link
            device = renderer.name
            AppLogger.i(TAG, "Playing on $device over DLNA (${renderer.host})")
            sessions?.onTv(link)
        }
    }

    /** The DLNA TV is done with; [play]: the phone carries on. */
    private fun leave(stop: Boolean, play: Boolean) {
        val link = dlna ?: return
        dlna = null
        device = null
        AppLogger.i(TAG, "DLNA ended (back to phone=$play)")
        sessions?.onPhone(play) // first, as it asks how far the TV got
        link.close(stop)
    }

    /** The card last sent to a TV, by its video's id: its button turns while the TV connects. */
    var asked by mutableStateOf<String?>(null)
        private set

    /** Plays on the TV what [begin] would play on the phone; on [tv], if none is connected yet. [id]: the card's video. */
    internal fun cast(context: Context, id: String, tv: TvDevice?, begin: () -> Unit) {
        if (!Playback.forTv(begin)) return
        asked = id
        // after the queue is in, which goes the same way
        if (device == null && !connecting && tv != null) Playback.withController(context) { play(context, tv) }
    }

    /** Stops the TV; the phone carries on from there. */
    fun stop() {
        // asked now: the TV reports itself stopped before the session ends
        val play = Playback.controllerOrNull()?.playWhenReady == true
        if (dlna != null) { leave(stop = true, play); return }
        backToPhone = play
        cast?.sessionManager?.endCurrentSession(true)
    }

    private val routes = object : MediaRouter.Callback() {
        override fun onRouteAdded(router: MediaRouter, route: MediaRouter.RouteInfo) = refresh(router)
        override fun onRouteRemoved(router: MediaRouter, route: MediaRouter.RouteInfo) = refresh(router)
        override fun onRouteChanged(router: MediaRouter, route: MediaRouter.RouteInfo) = refresh(router)
    }

    private fun refresh(router: MediaRouter) {
        val cast = router.routes.filter { !it.isDefault && it.isEnabled && it.matchesSelector(selector) }
            .map { TvDevice(it.name, CastDevice.getFromBundle(it.extras)?.inetAddress?.hostAddress, route = it) }
        // a TV with both is there once, with Google Cast, which does more
        val all = cast + renderers.values.filter { r -> cast.none { it.host == r.host } }.map { TvDevice(it.name, it.host, renderer = it) }
        found = all.map { t -> if (all.count { it.name == t.name } > 1 && t.host != null) TvDevice("${t.name} · ${t.host}", t.host, t.route, t.renderer) else t }
    }

    /** TVs with DLNA by where they are described, and how many searches in a row each has missed. */
    private val renderers = linkedMapOf<String, Dlna.Renderer>()
    private val missed = mutableMapOf<String, Int>()
    private var searching: Job? = null

    private suspend fun searchDlna(context: Context) {
        var round = 0
        while (true) {
            val got = try { Dlna.search(context) } catch (e: java.io.IOException) { AppLogger.w(TAG, "DLNA search: ${e.message}"); emptySet() }
            for (at in got) if (at !in renderers) Dlna.describe(at)?.let { renderers[at] = it; AppLogger.i(TAG, "Found ${it.name} over DLNA") }
            for (at in renderers.keys.toList()) {
                missed[at] = if (at in got) 0 else (missed[at] ?: 0) + 1
                if (missed[at]!! >= 3) { renderers.remove(at); missed.remove(at) }
            }
            refresh(MediaRouter.getInstance(context))
            kotlinx.coroutines.delay(if (round++ < 3) 3_000L else 30_000L)
        }
    }

    /** What to say about the TV: its name, or how far the video it waits for has come. */
    fun status(device: String): String = fetched?.let { "Sťahujem pre TV · ${(it * 100).toInt()} %" } ?: device

    private var lookers = 0

    internal fun look(context: Context) {
        if (lookers++ > 0) return
        val router = MediaRouter.getInstance(context.applicationContext)
        router.addCallback(selector, routes, MediaRouter.CALLBACK_FLAG_REQUEST_DISCOVERY)
        refresh(router)
        searching = scope.launch { searchDlna(context.applicationContext) }
    }

    internal fun stopLooking(context: Context) {
        if (--lookers > 0) return
        MediaRouter.getInstance(context.applicationContext).removeCallback(routes)
        searching?.cancel()
    }
}

/** Looks for TVs while a player is on the screen. */
@Composable
internal fun TvDiscovery() {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        var looking = false
        val o = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_START && !looking) { looking = true; Tv.look(context) }
            if (e == Lifecycle.Event.ON_STOP && looking) { looking = false; Tv.stopLooking(context) }
        }
        lifecycle.addObserver(o)
        onDispose { lifecycle.removeObserver(o); if (looking) Tv.stopLooking(context) }
    }
}

/**
 * The player's cast button, beside the download button in both layouts. There when a TV is on the Wi-Fi and something
 * is loaded ([item]), and always while one plays, to stop it.
 */
@Composable
internal fun TvButton(item: MediaItem?, touch: () -> Unit, size: androidx.compose.ui.unit.Dp = 48.dp) {
    val device = Tv.device
    var asking by remember { mutableStateOf(false) }
    if (device == null && !Tv.connecting && (Tv.found.isEmpty() || item == null)) return
    IconButton(onClick = { touch(); asking = true }, modifier = Modifier.size(size)) {
        if (Tv.connecting) CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp, modifier = Modifier.size(22.dp))
        else Icon(
            if (device != null) Icons.Filled.CastConnected else Icons.Filled.Cast,
            if (device != null) "Prehráva sa na TV" else "Prehrať na TV", tint = Color.White, modifier = Modifier.size(24.dp)
        )
    }
    if (asking) TvDialog { asking = false; touch() }
}

/** A card's way to the TV. [there]: one is on the Wi-Fi; [mine]: it plays this card's video; [waits]: it is being connected for it. */
internal class CardTv(val there: Boolean, val mine: Boolean, val waits: Boolean, val act: () -> Unit)

/**
 * For the card of the video with [ids]. [play] hands over what plays it, at once or when it has found where from. One TV is taken at once, of more one is picked; the one playing it is stopped.
 */
@Composable
internal fun rememberCardTv(ids: List<String>, play: (send: (begin: () -> Unit) -> Unit) -> Unit): CardTv {
    val context = LocalContext.current
    val now by Playback.nowPlaying.collectAsState()
    var asking by remember { mutableStateOf(false) }
    val mine = Tv.device != null && now?.id in ids
    val send = { tv: TvDevice? -> play { begin -> Tv.cast(context, ids.first(), tv, begin) } }
    if (asking) TvDialog(onPick = { send(it) }) { asking = false }
    return CardTv(Tv.device != null || Tv.connecting || Tv.found.isNotEmpty(), mine, Tv.connecting && Tv.asked in ids) {
        if (mine || Tv.device == null && !Tv.connecting && Tv.found.size != 1) asking = true
        else send(Tv.found.firstOrNull())
    }
}

/** The cast button in a card's row; it comes and goes with the TVs. */
@Composable
internal fun CardCastButton(tv: CardTv, glyph: androidx.compose.ui.unit.Dp = 20.dp) = androidx.compose.animation.AnimatedVisibility(
    tv.there, enter = com.ta3.downloader.ui.Motion.fadeIn + androidx.compose.animation.expandHorizontally(), exit = com.ta3.downloader.ui.Motion.fadeOut + androidx.compose.animation.shrinkHorizontally()
) {
    if (tv.waits) androidx.compose.foundation.layout.Box(Modifier.size(40.dp), Alignment.Center) { CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp, modifier = Modifier.size(glyph)) }
    else com.ta3.downloader.ui.GlassIcon(
        if (tv.mine) Icons.Filled.CastConnected else Icons.Outlined.Cast, if (tv.mine) "Prehráva sa na TV" else "Prehrať na TV", glyph = glyph, onClick = tv.act
    )
}

/** Pick a TV, or stop the one playing. */
@Composable
private fun TvDialog(onPick: ((TvDevice) -> Unit)? = null, onClose: () -> Unit) {
    val context = LocalContext.current
    val device = Tv.device
    Dialog(onDismissRequest = onClose) {
        com.ta3.downloader.ui.BlurBehind()
        Column(
            Modifier.widthIn(max = 420.dp).fillMaxWidth().clip(com.ta3.downloader.ui.windowCorners(RoundedCornerShape(16.dp), 28.dp)).background(com.ta3.downloader.ui.windowGround(Color(0xFF1F2327))).padding(vertical = 16.dp)
        ) {
            Text(
                if (device != null) "Prehráva sa na TV" else "Prehrať na TV", color = Color.White, fontSize = 18.sp, lineHeight = 24.sp,
                fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 8.dp)
            )
            if (device != null) {
                Text(device, color = Color.White.copy(alpha = 0.7f), fontSize = 14.sp, lineHeight = 20.sp,
                    modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 8.dp))
                Choice(Icons.Filled.Smartphone, "Pokračovať na telefóne") { onClose(); Tv.stop() }
            } else Tv.found.forEach { tv ->
                Choice(Icons.Filled.Tv, tv.name) { onClose(); if (onPick != null) onPick(tv) else Tv.play(context, tv) }
            }
        }
    }
}

@Composable
private fun Choice(icon: ImageVector, text: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = Color.White, modifier = Modifier.size(24.dp))
        Spacer(Modifier.width(16.dp))
        Text(text, color = Color.White, fontSize = 16.sp, lineHeight = 22.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/** Over the still picture while a TV plays: which one. */
@Composable
internal fun TvLabel(modifier: Modifier) {
    val device = Tv.device ?: return
    PictureLabel(Icons.Filled.CastConnected, Tv.status(device), modifier)
}

/** A few words on a picture about how it plays. No [icon]: something is on its way, and a ring turns. */
@Composable
internal fun PictureLabel(icon: androidx.compose.ui.graphics.vector.ImageVector?, text: String, modifier: Modifier) {
    Row(
        modifier.padding(12.dp).clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.65f)).padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon != null) Icon(icon, null, tint = Color.White, modifier = Modifier.size(16.dp))
        else androidx.compose.material3.CircularProgressIndicator(Modifier.size(16.dp), color = Color.White, strokeWidth = 2.dp)
        Spacer(Modifier.width(8.dp))
        Text(text, color = Color.White, fontSize = 13.sp, lineHeight = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
