package com.ta3.downloader.ui

import android.content.Context
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImagePainter
import coil.request.ImageRequest
import com.ta3.downloader.player.OnlineVideo
import kotlinx.coroutines.flow.dropWhile
import kotlinx.coroutines.flow.first

/** The app's pictures come from saved copies without asking their server again: an episode's picture never changes. */
fun pictureLoader(context: Context): coil.ImageLoader = coil.ImageLoader.Builder(context).respectCacheHeaders(false).build()

private fun request(context: Context, address: String) = ImageRequest.Builder(context).data(address).memoryCacheKey(address)

/**
 * A picture from [address]. While it loads in the size needed here, the copy another place already shows (a row's
 * small one under the player's large one) stands in, so it never goes through an empty box. With nothing to stand in, a
 * [PictureLoader] turns in its place (not for logos, nor where [loader] is off) and the picture fades in over it.
 * [loaderAtOnce]: a [PictureLoader] was turning here already, so this one carries on without a gap.
 * [standIn]: the address of another picture that was here before, shown (if it is in memory) until this one blends in.
 * [modifier] must give the size: it is the same before and after the picture comes.
 */
@Composable
fun Picture(
    address: Any?, modifier: Modifier = Modifier, contentDescription: String? = null, contentScale: ContentScale = ContentScale.Crop,
    loader: Boolean = contentScale == ContentScale.Crop, loaderAtOnce: Boolean = false, standIn: String? = null
) {
    val context = LocalContext.current
    val url = address?.toString()?.ifBlank { null }
    // another address is another picture: the one before must not stay while this one loads
    key(url) {
        val model = remember {
            url?.let {
                val other = standIn?.takeIf { s -> s != it && coil.Coil.imageLoader(context).memoryCache?.get(coil.memory.MemoryCache.Key(it)) == null }
                request(context, it).placeholderMemoryCacheKey(other ?: it).apply { if (other != null) crossfade(Motion.SHORT3) }.build()
            }
        }
        var waiting by remember { mutableStateOf(false) }
        // without a connection just then (the phone changes networks as the app opens) it is asked for again
        var attempt by remember { mutableStateOf(0) }
        var unreached by remember { mutableStateOf(false) }
        if (unreached) LaunchedEffect(attempt) {
            kotlinx.coroutines.withTimeoutOrNull(RETRY_MS shl attempt.coerceAtMost(5)) {
                // at once when the connection is back
                snapshotFlow { OnlineVideo.connected }.dropWhile { it }.first { it }
            }
            unreached = false
            attempt++
        }
        var late by remember { mutableStateOf(loaderAtOnce) }
        if (waiting) LaunchedEffect(Unit) { kotlinx.coroutines.delay(LOADER_AFTER_MS); late = true }
        Box(modifier) {
            val shown = if (late) animateFloatAsState(if (waiting) 0f else 1f, Motion.pictureLoaded(), label = "picture") else null
            key(attempt) { coil.compose.AsyncImage(
                model = if (attempt == 0) model else remember { model?.newBuilder()?.crossfade(Motion.SHORT3)?.build() }, contentDescription = contentDescription, contentScale = contentScale,
                onState = {
                    waiting = loader && attempt == 0 && it is AsyncImagePainter.State.Loading && it.painter == null
                    if (it is AsyncImagePainter.State.Error && notReached(it.result.throwable)) unreached = true
                },
                modifier = Modifier.fillMaxSize().then(if (shown != null) Modifier.graphicsLayer { alpha = shown.value } else Modifier)
            ) }
            if (late && waiting) LoaderRing(Modifier.align(Alignment.Center))
        }
    }
}

/** No connection, or the server has trouble: not that there is no such picture. Coil says 504 itself when the phone is offline. */
private fun notReached(e: Throwable) = e is java.io.IOException || e is coil.network.HttpException && e.response.code >= 500

/** A picture saved on the phone is there sooner than this: a loader for it would only flash. */
private const val LOADER_AFTER_MS = 150L
/** How soon a picture that couldn't be reached is asked for again; twice as long each time, up to a minute. */
private const val RETRY_MS = 2_000L

/** Fills the place kept for a picture whose address isn't known yet; looks like a [Picture] that is loading. */
@Composable
fun PictureLoader(modifier: Modifier = Modifier) {
    var late by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { kotlinx.coroutines.delay(LOADER_AFTER_MS); late = true }
    Box(modifier, contentAlignment = Alignment.Center) { if (late) LoaderRing() }
}

/** Keeps a poster's place in a grid or row that is still loading: [aspect] of the picture, and its text ([year]: as tall as [PosterCard]'s). */
@Composable
fun GhostPoster(aspect: Float, modifier: Modifier = Modifier, year: Boolean = false) = Column(modifier) {
    PictureLoader(Modifier.fillMaxWidth().aspectRatio(aspect).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceVariant))
    Spacer(Modifier.height(4.dp))
    if (year) Box {
        CardText("", "\u200B", 12.sp, 16.sp)
        Column { GhostLine(16.sp, 0.8f); GhostLine(16.sp, 0.4f) }
    } else GhostLine(18.sp, 0.7f)
}

@Composable
private fun LoaderRing(modifier: Modifier = Modifier) =
    CircularProgressIndicator(modifier.size(24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f), strokeWidth = 2.dp)

/** Puts pictures of screens not opened yet into memory, at a tile's size. */
fun preloadPictures(context: Context, addresses: List<String>) {
    val loader = coil.Coil.imageLoader(context)
    for (a in addresses.distinct()) loader.enqueue(request(context, a).size(520, 293).scale(coil.size.Scale.FILL).precision(coil.size.Precision.INEXACT).build())
}

/** For a row kept newest first: while it stands at its start it stays there when something comes in before the first card. */
@Composable
fun rememberRowFromStart(keys: List<Any>): LazyListState {
    val state = rememberLazyListState()
    val last = remember { arrayOf<List<Any>?>(null) }
    SideEffect {
        if (last[0] != keys) {
            if (last[0] != null && state.firstVisibleItemIndex == 0 && state.firstVisibleItemScrollOffset == 0) state.requestScrollToItem(0)
            last[0] = keys
        }
    }
    return state
}
