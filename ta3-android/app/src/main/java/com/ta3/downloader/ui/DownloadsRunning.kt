package com.ta3.downloader.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ta3.downloader.ActiveDownload
import com.ta3.downloader.DownloadStateTracker
import com.ta3.downloader.DownloadStatus
import com.ta3.downloader.DownloadedFile
import kotlinx.coroutines.delay

/** One row of Stiahnuté: a download, or one on its way ([active]; [file] then only describes it). */
internal class DownloadRow(val file: DownloadedFile, val active: ActiveDownload?)

/**
 * Stiahnuté's order. What is on its way, or was at some point of this look at the page, is on top, newest broadcast
 * first, and stays there when it is done, so that its row doesn't move; on the next look it is in its place by date.
 */
internal class DownloadRows {
    /** What each looked like when first seen: its place among the others goes by this, not by what is learned later. */
    private val seen = LinkedHashMap<String, DownloadedFile>()

    /** [sorted]: the downloads by date. */
    fun of(sorted: List<DownloadedFile>, active: Map<String, ActiveDownload>): List<DownloadRow> {
        active.values.forEach { if (it.listed) seen.getOrPut(it.episode.url) { it.asFile() } }
        if (seen.isEmpty()) return sorted.map { DownloadRow(it, null) }
        val files = sorted.associateBy { it.episodeUrl }
        val top = sortByBroadcast(seen.values.toList()).mapNotNull { s ->
            val a = active[s.episodeUrl]?.takeIf { it.listed }
            val file = files[s.episodeUrl]
            when {
                a != null && (file == null || a.status != DownloadStatus.DONE) -> DownloadRow(a.asFile(), a)
                file != null -> DownloadRow(file, null)
                else -> null   // cancelled, or deleted
            }
        }
        val onTop = top.map { it.file.episodeUrl }.toSet()
        return top + sorted.filter { it.episodeUrl !in onTop }.map { DownloadRow(it, null) }
    }
}

/** How the download goes, in place of the length and size the row will have: "Sťahuje sa 60 %". */
internal fun progressText(d: ActiveDownload): String = when (d.status) {
    DownloadStatus.FAILED -> d.errorMessage ?: "Nepodarilo sa stiahnuť"
    DownloadStatus.DOWNLOADING, DownloadStatus.DONE -> "Sťahuje sa ${(d.progress * 100).toInt()} %"
    DownloadStatus.WAITING -> if (d.progress > 0f) "Čaká na Wi-Fi · ${(d.progress * 100).toInt()} %" else "Čaká na Wi-Fi"
    else -> "Pripravuje sa…"
}

/** Over the row's picture: the player's progress ring with its ✕, or ↻ when it failed (the whole row tries again). */
@Composable
internal fun BoxScope.DownloadOverPicture(active: ActiveDownload?, onCancel: () -> Unit) {
    // what it showed last, for while it fades away
    var last by remember { mutableStateOf(active) }
    if (active != null) last = active
    AnimatedVisibility(active != null, Modifier.matchParentSize(), enter = EnterTransition.None, exit = fadeOut(Motion.move())) {
        val d = last ?: return@AnimatedVisibility
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f)), contentAlignment = Alignment.Center) {
            if (d.status == DownloadStatus.FAILED) Icon(Icons.Filled.Refresh, "Skúsiť znova", tint = Color.White, modifier = Modifier.size(28.dp))
            // stays a full ring until the file takes over
            else DownloadState(false, if (d.status == DownloadStatus.DONE) d.copy(status = DownloadStatus.DOWNLOADING) else d, null, { if (active != null) onCancel() }, onPicture = true)
        }
    }
}

/** How far all the downloads under way are together, for the ring round the tab's icon. */
internal class OverallProgress {
    private val known = LinkedHashMap<String, Float>()

    /** null = nothing is downloading. One that finished still counts until the rest are done too. */
    fun of(active: Collection<ActiveDownload>): Float? {
        val now = active.filter { it.listed }.associateBy { it.episode.url }
        if (now.values.none { it.running }) { known.clear(); return null }
        known.entries.removeAll { it.key !in now && it.value < 1f }   // cancelled
        now.forEach { (url, d) -> if (d.status == DownloadStatus.FAILED || d.status == DownloadStatus.WAITING) known.remove(url) else known[url] = d.progress }
        return known.values.average().toFloat()
    }
}

/** Stiahnuté's tab icon: a thin ring round it while something downloads, a red dot when one failed unseen. */
@Composable
internal fun DownloadsTabIcon(active: Collection<ActiveDownload>, icon: @Composable (Modifier) -> Unit) {
    val overall = remember { OverallProgress() }
    val progress = remember(active) { overall.of(active) }
    val failed = active.any { it.status == DownloadStatus.FAILED && !it.failureSeen }
    val ring by animateFloatAsState(if (progress != null) 1f else 0f, Motion.change(), label = "ring")
    val shown by animateFloatAsState(progress ?: 1f, Motion.move(), label = "progress")
    val said = when { progress != null -> "Sťahuje sa"; failed -> "Niečo sa nepodarilo stiahnuť"; else -> null }
    Box(
        Modifier.size(26.dp).then(if (said != null) Modifier.semantics { contentDescription = said } else Modifier),
        contentAlignment = Alignment.Center
    ) {
        icon(Modifier.graphicsLayer { val s = 1f - 0.35f * ring; scaleX = s; scaleY = s })
        if (ring > 0f) CircularProgressIndicator(
            progress = { shown }, modifier = Modifier.requiredSize(29.dp).graphicsLayer { alpha = ring }, strokeWidth = 2.dp,
            color = MaterialTheme.colorScheme.primary, trackColor = MaterialTheme.colorScheme.surfaceVariant, gapSize = 0.dp
        )
        if (failed) Box(Modifier.align(Alignment.TopEnd).offset(x = 4.dp, y = (-2).dp).size(8.dp).clip(CircleShape).background(MaterialTheme.colorScheme.error))
    }
}

/**
 * Says that automatic downloads have started: a small pill at the top, gone after a few seconds, swiped up or tapped
 * ([onOpen]). Once for each run of the automatic downloads, and not while [allowed] is false: Stiahnuté and an open
 * player. What the user starts shows its progress on the button itself.
 */
@Composable
internal fun DownloadsNotice(active: Map<String, ActiveDownload>, allowed: Boolean, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val run by DownloadStateTracker.autoRun.collectAsState()
    // this run's downloads (a failed one tried again was in an earlier run already)
    val everStarted = remember { mutableSetOf<String>() }
    val batch = remember(run) { LinkedHashMap<String, ActiveDownload>() }
    active.values.forEach { d ->
        val on = d.status == DownloadStatus.DOWNLOADING || d.status == DownloadStatus.DONE
        if (d.source == "auto" && on && everStarted.add(d.episode.url)) batch[d.episode.url] = d
    }
    var told by remember(run) { mutableStateOf(false) }
    var visible by remember(run) { mutableStateOf(false) }
    var text by remember { mutableStateOf("") }
    val going = batch.filterKeys { active[it]?.status != DownloadStatus.FAILED }
    if (visible && going.isNotEmpty()) text = noticeText(going.values, going.keys.any { active[it]?.running == true })
    LaunchedEffect(run, batch.isNotEmpty()) {
        if (batch.isEmpty() || told) return@LaunchedEffect
        delay(1200)   // the first few start close together: one number, not a running count
        told = true
        visible = true
        delay(4000)
        visible = false
    }
    LaunchedEffect(allowed) { if (!allowed) visible = false }

    val dismiss = with(LocalDensity.current) { 12.dp.toPx() }
    var drag by remember(visible) { mutableFloatStateOf(0f) }
    AnimatedVisibility(
        visible && allowed && going.isNotEmpty(), modifier.statusBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp),
        enter = slideInVertically(Motion.enter()) { -2 * it } + fadeIn(Motion.pictureLoaded()), exit = slideOutVertically(Motion.leave()) { -2 * it } + fadeOut(Motion.leave())
    ) {
        Row(
            Modifier.graphicsLayer { translationY = drag }
                .draggable(
                    rememberDraggableState { drag = (drag + it).coerceAtMost(0f) }, Orientation.Vertical,
                    onDragStopped = { v -> if (drag < -dismiss || v < -300f) visible = false else drag = 0f }
                )
                .shadow(6.dp, RoundedCornerShape(22.dp)).clip(RoundedCornerShape(22.dp)).background(MaterialTheme.colorScheme.surfaceVariant)
                .clickable { visible = false; onOpen() }
                .semantics { liveRegion = LiveRegionMode.Polite }
                .heightIn(min = 44.dp).padding(start = 14.dp, end = 18.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(Icons.Outlined.Download, null, tint = Color.White, modifier = Modifier.size(18.dp))
            Text(text, color = Color.White, fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Short ones can be done before it is said. */
internal fun noticeText(started: Collection<ActiveDownload>, running: Boolean): String {
    val what = if (started.size == 1) downloadTitle(started.first().asFile()) else episodeCount(started.size)
    return if (!running) "Stiahnuté: $what" else if (started.size == 1) "Sťahuje sa: $what" else "Sťahuje sa $what"
}
