package com.ta3.downloader.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.ta3.downloader.MainViewModel
import com.ta3.downloader.UiState
import com.ta3.downloader.VyPage
import com.ta3.downloader.YouTubeAccount
import com.ta3.downloader.YtPrivacy
import com.ta3.downloader.YtSaveTarget
import com.ta3.downloader.YtSaveVideo
import com.ta3.downloader.YtSavedNote
import com.ta3.downloader.player.TitleFace
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** Who saves videos to the user's playlists on YouTube: the app's one view model, there for every page and card. */
val LocalYtSave = staticCompositionLocalOf<MainViewModel?> { null }

// YouTube's, measured 2026-12-21 (tracker, issue 15)
private val PillGrey = Color(0xFF3E3E3E)
private val ChangePill = Color(0xFFE5E5E5)
private val CreateOff = Color(0xFF717171)
private val CreateOffInk = Color(0xFF282828)
private val FieldEdge = Color(0xFF5F5F5F)
private const val MESSAGE_IN_MS = 200
private const val MESSAGE_STAYS_MS = 2800L
private const val MESSAGE_OUT_MS = 270

/** The sign-in page, for whoever wants to save while nobody is signed in. */
internal fun signInToYouTube(context: android.content.Context) =
    context.startActivity(android.content.Intent(context, com.ta3.downloader.YouTubeLoginActivity::class.java))

/**
 * The video page's Uložiť (YouTube's bookmark between share and ⋯): solid once the video is in a playlist. A tap opens the
 * Save sheet, or the sign-in while nobody is signed in.
 */
@Composable
internal fun YtSaveButton(video: YtSaveVideo) {
    val vm = LocalYtSave.current ?: return
    val context = LocalContext.current
    val signedIn by YouTubeAccount.isSignedIn.collectAsState()
    val saved by remember(vm, video.id) { vm.state.map { s -> s.ytSaveTargets[video.id]?.any { it.has } == true }.distinctUntilChanged() }.collectAsState(false)
    LaunchedEffect(video.id, signedIn) { if (signedIn) vm.loadYtSaveTargets(video.id) }
    GlassIcon(if (signedIn && saved) YtIcons.BookmarkOn else YtIcons.Bookmark, "Uložiť", size = 41.dp) {
        if (signedIn) vm.openYtSave(video) else signInToYouTube(context)
    }
}

/** What a YouTube card's ⋯ menu adds while someone is signed in: as YouTube's, before Stiahnuť. */
@Composable
internal fun ytSaveActions(videoId: String?, title: String): List<MenuAction> {
    val vm = LocalYtSave.current
    val signedIn by YouTubeAccount.isSignedIn.collectAsState()
    if (vm == null || videoId == null || !signedIn) return emptyList()
    val video = YtSaveVideo(videoId, title)
    return listOf(
        MenuAction(YtIcons.Clock, "Uložiť do Pozrieť neskôr") { vm.saveToWatchLater(video) },
        MenuAction(YtIcons.Bookmark, "Uložiť do playlistu") { vm.openYtSave(video) }
    )
}

/**
 * The Save sheet, the new playlist's dialog and the message, over every page. The message stands above the app's tabs
 * ([tabs], their height with the navigation bar's), or above the navigation bar alone where a page covers them.
 */
@Composable
internal fun YtSaveHost(state: UiState, vm: MainViewModel, tabs: Dp) {
    val covered = com.ta3.downloader.player.PlayerStage.pageShown || com.ta3.downloader.player.PlayerPage.covers
    state.ytSave?.let { key(it) { YtSaveSheet(it, state, vm) } }
    state.ytNewPlaylist?.let { key(it) { NewPlaylistDialog(it, vm) } }
    state.ytSaved?.let { note ->
        key(note.serial) {
            YtSavedMessage(note, if (covered) Modifier.navigationBarsPadding() else Modifier.padding(bottom = tabs)) {
                if (note.playlistId == null) vm.openYtSave(note.video)
                else {
                    // the playlist's page is Vy's: the player gets out of its way, as for a channel's page
                    com.ta3.downloader.player.PlayerPage.close()
                    com.ta3.downloader.player.PlayerStage.page?.onLeave?.invoke()
                    vm.openVyPage(VyPage.LIST + note.playlistId)
                }
                vm.dismissYtSaved(note.serial)
            }
            LaunchedEffect(Unit) { delay(MESSAGE_IN_MS + MESSAGE_STAYS_MS + MESSAGE_OUT_MS + 50L); vm.dismissYtSaved(note.serial) }
        }
    }
}

/**
 * YouTube's Save sheet (15-yt-save-sheet.png): "Uložiť do…", the playlists with a picture, their privacy and a bookmark,
 * then "+ Nový playlist". Ticking one puts the video in and the sheet goes, the message saying where; unticking takes it
 * out and the sheet stays.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun YtSaveSheet(video: YtSaveVideo, state: UiState, vm: MainViewModel) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    fun hideThen(go: () -> Unit) { scope.launch { sheet.hide() }.invokeOnCompletion { if (vm.state.value.ytSave == video) vm.closeYtSave(); go() } }
    val targets = state.ytSaveTargets[video.id]
    val pictures = remember(state.ytPlaylists.all) { state.ytPlaylists.all.associate { it.id to it.picture } }
    YtSheet(vm::closeYtSave, sheet) {
        Column(Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
            SheetTitle("Uložiť do…", top = 14.dp)
            // four and a bit rows, the rest scrolls
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 292.dp)) {
                if (targets == null) items(3) { SaveRow(null, null) {} }
                else items(targets, key = { it.id }) { t ->
                    SaveRow(t, pictures[t.id]) {
                        vm.setYtSaved(video, t, !t.has)
                        if (!t.has) hideThen {}
                    }
                }
            }
            Row(
                Modifier.padding(start = 13.dp, end = 13.dp, top = 10.dp).fillMaxWidth().height(39.dp).clip(RoundedCornerShape(50)).background(PillGrey)
                    .clickable(onClickLabel = "Nový playlist") { hideThen { vm.openYtNewPlaylist(video) } },
                horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(YtIcons.Plus, null, Modifier.size(24.dp), tint = Yt.Light)
                Spacer(Modifier.width(6.dp))
                Text("Nový playlist", fontSize = 16.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium, color = Yt.Light, maxLines = 1)
            }
        }
    }
}

/** One playlist of the Save sheet: 67.5 dp, its picture with the stack's edge over it, title and privacy, the bookmark. [t] null: still being read. */
@Composable
private fun SaveRow(t: YtSaveTarget?, picture: String?, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().height(67.5.dp).clickable(enabled = t != null, onClick = onClick).padding(start = 20.dp, end = 17.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            // the edge of the playlist's next pictures, as YouTube draws a playlist
            Box(Modifier.padding(horizontal = 5.dp).width(68.dp).height(3.dp).clip(RoundedCornerShape(topStart = 2.dp, topEnd = 2.dp)).background(Color.White.copy(alpha = 0.25f)))
            Spacer(Modifier.height(1.dp))
            Box(Modifier.size(78.dp, 48.dp).clip(RoundedCornerShape(8.dp)).background(Yt.Glass)) {
                if (picture != null) Picture(picture, Modifier.fillMaxSize())
            }
        }
        Spacer(Modifier.width(13.dp))
        Column(Modifier.weight(1f)) {
            if (t != null) {
                Text(t.title, fontSize = 16.sp, lineHeight = 20.sp, color = Yt.Light, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(YtPrivacy.of(t.privacy).label, fontSize = 13.sp, lineHeight = 17.sp, color = Yt.Grey, maxLines = 1)
            }
        }
        if (t != null) Icon(if (t.has) YtIcons.BookmarkOn else YtIcons.Bookmark, if (t.has) "Uložené" else "Uložiť", Modifier.size(24.dp), tint = Yt.Light)
    }
}

/**
 * The light message after a save (15-yt-message.png): the video's picture at its left, "Uložené do" and the playlist, and a
 * pill ([note]'s button) which [onButton] answers. It rises from below, stays 2.8 s and slides off to the right.
 */
@Composable
private fun YtSavedMessage(note: YtSavedNote, modifier: Modifier, onButton: () -> Unit) {
    val rise = remember { Animatable(0f) }
    val away = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        rise.animateTo(1f, tween(MESSAGE_IN_MS, easing = Motion.StandardDecelerate))
        delay(MESSAGE_STAYS_MS)
        away.animateTo(1f, tween(MESSAGE_OUT_MS, easing = Motion.StandardAccelerate))
    }
    BoxWithConstraints(Modifier.fillMaxSize().then(modifier), contentAlignment = Alignment.BottomCenter) {
        val width = constraints.maxWidth
        Row(
            Modifier.padding(start = 8.dp, end = 8.dp, bottom = 8.dp).fillMaxWidth().height(72.dp)
                .graphicsLayer {
                    alpha = rise.value
                    translationY = (1f - rise.value) * size.height
                    translationX = away.value * width
                }
                .clip(RoundedCornerShape(12.dp)).background(Yt.Light),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(Modifier.size(85.dp, 48.dp).clip(RoundedCornerShape(topStart = 8.dp, bottomStart = 8.dp)).background(Yt.Grey)) {
                Picture(note.video.picture, Modifier.fillMaxSize())
            }
            Spacer(Modifier.width(13.dp))
            // one sentence over two lines, as YouTube's; a Slovak name too long for them ("Pozrieť neskôr" at large text)
            // gets a little smaller rather than cut
            var size by remember(note) { mutableStateOf(14f) }
            Text(
                listOfNotNull(note.first, note.second).joinToString(" "), Modifier.weight(1f),
                fontSize = size.sp, lineHeight = (size + 2).sp, color = Yt.Page, maxLines = 2, overflow = TextOverflow.Ellipsis,
                onTextLayout = { if (it.hasVisualOverflow && size > 11f) size -= 1f }
            )
            Spacer(Modifier.width(8.dp))
            Box(
                Modifier.height(40.dp).clip(RoundedCornerShape(50)).background(ChangePill).clickable(onClick = onButton).padding(horizontal = 18.dp),
                contentAlignment = Alignment.Center
            ) { Text(note.button, fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium, color = Yt.Page, maxLines = 1) }
            Spacer(Modifier.width(12.dp))
        }
    }
}

/**
 * YouTube's "New playlist" (15-yt-new-playlist.png), in Slovak: the name, typed at once, who can see it (Súkromné until
 * changed) and Vytvoriť, grey until there is a name. YouTube's Collaborate is left out.
 */
@Composable
private fun NewPlaylistDialog(video: YtSaveVideo, vm: MainViewModel) {
    var title by remember { mutableStateOf("") }
    var privacy by remember { mutableStateOf(YtPrivacy.PRIVATE) }
    var choosing by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val ready = title.isNotBlank()
    Dialog(vm::closeYtNewPlaylist, DialogProperties(usePlatformDefaultWidth = false)) {
        BlurBehind()
        Column(Modifier.width(312.dp).clip(RoundedCornerShape(28.dp)).background(windowGround(Yt.Menu)).padding(24.dp)) {
            Text("Nový playlist", fontFamily = TitleFace, fontWeight = FontWeight.Bold, fontSize = 20.sp, lineHeight = 24.sp, color = Yt.Light)
            Spacer(Modifier.height(20.dp))
            // YouTube's field: its name stays inside at the top, the typing goes under it, the edge white while typing
            Column(
                Modifier.fillMaxWidth().border(BorderStroke(2.dp, Yt.Light), RoundedCornerShape(8.dp)).padding(horizontal = 14.dp, vertical = 8.dp)
            ) {
                Text("Názov", fontSize = 12.sp, lineHeight = 16.sp, color = Yt.Light)
                BasicTextField(
                    title, { title = it }, Modifier.fillMaxWidth().focusRequester(focus), singleLine = true,
                    textStyle = TextStyle(fontSize = 16.sp, lineHeight = 22.sp, color = Yt.Light), cursorBrush = SolidColor(Yt.Light)
                )
            }
            Spacer(Modifier.height(16.dp))
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).border(BorderStroke(1.dp, FieldEdge), RoundedCornerShape(8.dp))
                    .clickable(onClickLabel = "Viditeľnosť") { choosing = true }.padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Viditeľnosť", fontSize = 12.sp, lineHeight = 16.sp, color = Yt.Grey)
                    Text(privacy.label, fontSize = 16.sp, lineHeight = 22.sp, color = Yt.Light)
                }
                Icon(YtIcons.Down, null, Modifier.size(24.dp), tint = Yt.Light)
            }
            Spacer(Modifier.height(24.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                Box(
                    Modifier.height(40.dp).clip(RoundedCornerShape(50)).border(BorderStroke(1.dp, FieldEdge), RoundedCornerShape(50))
                        .clickable(onClick = vm::closeYtNewPlaylist).padding(horizontal = 18.dp),
                    contentAlignment = Alignment.Center
                ) { Text("Zrušiť", fontSize = 16.sp, fontWeight = FontWeight.Medium, color = Yt.Light) }
                Spacer(Modifier.width(8.dp))
                val ground by animateColorAsState(if (ready) Yt.Light else CreateOff, Motion.change(), label = "create")
                val ink by animateColorAsState(if (ready) Yt.Page else CreateOffInk, Motion.change(), label = "create ink")
                Box(
                    Modifier.height(40.dp).clip(RoundedCornerShape(50)).background(ground)
                        .clickable(enabled = ready) { vm.createYtPlaylist(video, title.trim(), privacy) }.padding(horizontal = 18.dp),
                    contentAlignment = Alignment.Center
                ) { Text("Vytvoriť", fontSize = 16.sp, fontWeight = FontWeight.Medium, color = ink) }
            }
        }
        if (choosing) VisibilitySheet(privacy, { privacy = it }) { choosing = false }
    }
}

/** YouTube's "Set visibility" (15-yt-visibility.png): the three, the chosen one checked. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun VisibilitySheet(now: YtPrivacy, onPick: (YtPrivacy) -> Unit, onClose: () -> Unit) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    YtSheet(onClose, sheet) {
        Column(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 8.dp)) {
            SheetTitle("Nastaviť viditeľnosť")
            HorizontalDivider(color = PillGrey)
            for (p in YtPrivacy.entries) {
                val icon = when (p) { YtPrivacy.PUBLIC -> YtIcons.Globe; YtPrivacy.UNLISTED -> Icons.Outlined.Link; YtPrivacy.PRIVATE -> Icons.Outlined.Lock }
                SheetRow(icon, p.label, p.line, gap = 12.dp, bold = true, mark = if (p == now) YtIcons.Check else null) {
                    onPick(p)
                    scope.launch { sheet.hide() }.invokeOnCompletion { onClose() }
                }
            }
        }
    }
}
