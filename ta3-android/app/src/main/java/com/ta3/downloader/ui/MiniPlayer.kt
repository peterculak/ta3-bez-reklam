package com.ta3.downloader.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ta3.downloader.player.Playback
import kotlinx.coroutines.delay


/** Bar at the bottom of the app while something plays in the app's own player. Tap it to open the player. */
@Composable
fun MiniPlayer(onOpen: () -> Unit) {
    val context = LocalContext.current
    val now by Playback.nowPlaying.collectAsState()
    val current = now ?: return
    var playing by remember { mutableStateOf(false) }
    var progress by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(current.id) {
        while (true) {
            Playback.controllerOrNull()?.let { c ->
                playing = c.isPlaying || (c.playWhenReady && c.playbackState == androidx.media3.common.Player.STATE_BUFFERING)
                progress = if (c.duration > 0) (c.currentPosition.toFloat() / c.duration).coerceIn(0f, 1f) else 0f
            }
            delay(500)
        }
    }
    Column(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface)
    ) {
        LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth().height(2.dp))
        Row(
            Modifier.fillMaxWidth().clickable { onOpen() }.padding(start = 8.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            coil.compose.AsyncImage(
                model = current.artworkUri, contentDescription = null,
                contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                modifier = Modifier.size(width = 80.dp, height = 45.dp)
                    .clip(androidx.compose.foundation.shape.RoundedCornerShape(6.dp))
            )
            androidx.compose.foundation.layout.Spacer(Modifier.size(10.dp))
            val tv = com.ta3.downloader.player.Tv.device
            Column(Modifier.weight(1f)) {
                Text(
                    current.title,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = if (tv != null) 1 else 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (tv != null) Text(
                    if (com.ta3.downloader.player.Tv.fetched != null) com.ta3.downloader.player.Tv.status(tv) else "Na TV: $tv", style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            IconButton(onClick = {
                Playback.controllerOrNull()?.let { if (it.isPlaying) it.pause() else it.play() }
            }, modifier = Modifier.size(44.dp)) {
                Icon(if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, contentDescription = if (playing) "Pauza" else "Prehrať")
            }
            IconButton(onClick = { Playback.stop(context) }, modifier = Modifier.size(40.dp)) {
                Icon(Icons.Filled.Close, contentDescription = "Zavrieť")
            }
        }
    }
}
