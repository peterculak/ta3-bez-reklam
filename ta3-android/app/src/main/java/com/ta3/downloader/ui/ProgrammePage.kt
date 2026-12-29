package com.ta3.downloader.ui

import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ta3.downloader.LIVE_CHANNELS
import com.ta3.downloader.LiveChannel
import com.ta3.downloader.LiveTv
import com.ta3.downloader.MainViewModel
import com.ta3.downloader.OpenProgramme
import com.ta3.downloader.Programme
import com.ta3.downloader.ProgrammePictures
import com.ta3.downloader.Recordings
import com.ta3.downloader.Subscriptions
import com.ta3.downloader.Timers
import com.ta3.downloader.TvGuide
import com.ta3.downloader.TvSubscriptions
import com.ta3.downloader.UiState
import com.ta3.downloader.player.Playback
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

/** How many days, today included, are looked through for when the show is on again: as far as recordings are planned. */
private const val AGAIN_DAYS = 3L
private const val AGAIN_MOST = 12

/** [title]'s programmes of [days] that are not over, without the one that starts at [but]. */
internal fun againOf(days: List<Programme>, title: String, but: Long, now: Long): List<Programme> {
    val name = TvSubscriptions.bare(title)
    return days.filter { it.end > now && it.start != but && TvSubscriptions.bare(it.title) == name }.distinctBy { it.start }.sortedBy { it.start }.take(AGAIN_MOST)
}

/**
 * The page of a programme of the TV programme: a large picture, what it is about and when, a button to watch it live while it is on, to
 * record it and to subscribe to its show, and under them when the show is on again.
 */
@Composable
internal fun ProgrammePage(open: OpenProgramme, state: UiState, vm: MainViewModel, pad: Modifier) {
    val context = LocalContext.current
    val shown = LocalScreenShown.current
    val channel = LIVE_CHANNELS.find { it.key == open.channel } ?: return
    val day = remember(open) { TvGuide.dayOf(open.programme.start) }
    fun told(list: List<Programme>?) = list?.find { it.start == open.programme.start }
    // a timer has only the title and the times: the guide has the rest
    var p by remember(open) { mutableStateOf(told(TvGuide.keptDay(channel, day)) ?: open.programme) }
    var reading by remember(open) { mutableStateOf(p.about == null && TvGuide.keptDay(channel, day) == null) }
    var again by remember(open) { mutableStateOf(emptyList<Programme>()) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(shown) { while (shown) { now = System.currentTimeMillis(); delay(15_000) } }
    LaunchedEffect(open) {
        suspend fun read(d: java.time.LocalDate) = try { TvGuide.day(channel, d) } catch (e: CancellationException) { throw e } catch (e: Exception) { emptyList() }
        told(read(day))?.let { p = it }
        reading = false
        val today = TvGuide.dayOf(System.currentTimeMillis())
        val all = ArrayList<Programme>()
        for (d in ((0 until AGAIN_DAYS).map { today.plusDays(it) } + day).distinct()) {
            all += read(d)
            again = againOf(all, p.title, p.start, System.currentTimeMillis())
        }
    }

    var picture by remember(open) { mutableStateOf(ProgrammePictures.known(channel, p, state.showPictures)) }
    var looking by remember(open) { mutableStateOf(picture == null && !ProgrammePictures.settled(channel, p, state.showPictures)) }
    LaunchedEffect(open, reading, p.picture) {
        if (picture != null || reading) return@LaunchedEffect
        picture = ProgrammePictures.known(channel, p, state.showPictures) ?: ProgrammePictures.find(context, channel, p)
        looking = false
    }

    val on = p.start <= now && now < p.end
    if (on) LaunchedEffect(open) { LiveTv.warm(channel) }
    var off by remember(open) { mutableStateOf(p.internetOff) }
    if (on) LaunchedEffect(open) { if (TvGuide.isOff(channel, p)) off = true }
    var settings by remember { mutableStateOf<String?>(null) }
    settings?.let { TvSubscriptionSheet(it) { settings = null } }
    val timers by Timers.all.collectAsState()
    // null: not looked yet, and then what the app's own lists say goes
    var archive by remember(channel, p.title) { mutableStateOf<Looked?>(null) }
    LaunchedEffect(channel, p.title) {
        archive = try { Looked(TvSubscriptions.archiveOf(context, channel, p.title), true) } catch (e: CancellationException) { throw e } catch (e: Exception) { Looked(null, false) }
    }
    // a closer look can find that nothing new comes there any more (it finds nothing either while the app downloads nothing by itself)
    val ended = archive?.let { it.read && it.show == null } == true && state.autoDownloadEnabled
    val archived = rememberArchived(channel, state, vm)[TvSubscriptions.bare(p.title)]
        // looked at just now, no new episodes come there after all: it is recorded
        ?.takeIf { !ended && !(state.autoDownloadEnabled && archive?.let { it.read && it.show == null } == true) }
    val recordings by Recordings.active.collectAsState()
    val list = rememberLazyListState()
    val scrolled by remember(list) { derivedStateOf { list.firstVisibleItemIndex > 0 } }
    val under = rememberBackdrop()
    Box(pad.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize().seenByGlass(under), state = list, contentPadding = PaddingValues(bottom = 24.dp + LocalUnderTabs.current)) {
            item(key = "hero") {
                // under the clock, not behind it: these pictures have faces at their top
                Box(Modifier.statusBarsPadding()) {
                    ShowHero(picture, logoFor = "", pending = looking) {
                        if (picture == null && !looking) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { ChannelCircle(channel.logo, channel.label, null, 96.dp) }
                    }
                }
            }
            item(key = "head") { Heading(channel, p, now, on) }
            item(key = "buttons") {
                Column(Modifier.padding(horizontal = 16.dp).padding(top = 16.dp, bottom = 16.dp)) {
                    if (on) PillButton("Prehrať naživo", Modifier.padding(bottom = 12.dp), icon = { Icon(YtIcons.Play, null, Modifier.size(18.dp), tint = Color.Black); Spacer(Modifier.width(8.dp)) }) { Playback.playLive(context, channel) }
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        val running = recordingOf(recordings.values, channel, p, now)
                        val set = Timers.isSet(timers, channel, p)
                        // what the archive gets is downloaded from there; only a recording set already can still be taken back
                        if (archived != null && running == null && !set) Action(
                            "Epizódy", YtIcons.Download, if (p.end <= now) "V archíve" else "V archíve, táto po odvysielaní",
                            strong = !on, modifier = Modifier.weight(1f)
                        ) { vm.openArchiveOf(channel, archived) }
                        else Action(
                            if (running != null) "Zastaviť" else if (set) "Nenahrať" else "Nahrať", if (running != null) YtIcons.Stop else YtIcons.Record,
                            when {
                                running != null -> "Nahráva sa, do ${hourOf(running.end)}"
                                set -> "Nahrá sa, keď začne"
                                p.end <= now -> "Už sa skončilo"
                                off || p.internetOff -> "Na internete sa nevysiela"
                                on -> "Od tejto chvíle do konca"
                                else -> "Len toto vysielanie"
                            },
                            strong = !on && running == null && !set, tint = if (running != null || set) Yt.Red else null, enabled = running != null || p.end > now, modifier = Modifier.weight(1f)
                        ) {
                            when {
                                running != null -> Recordings.stop(context, running.id)
                                set -> Timers.remove(context, "${channel.key}:${p.start}")
                                // with the picture found for it, which its recording then has too
                                else -> record(context, channel, p.copy(picture = p.picture ?: picture), System.currentTimeMillis())
                            }
                        }
                        SubscribeAction(channel, p, archive, archived != null, Modifier.weight(1f)) { settings = it }
                    }
                }
            }
            item(key = "about") { ShowDescription(p.about, pending = reading) }
            if (again.isNotEmpty()) item(key = "again") { Box(Modifier.animateItem()) { Part("Ďalšie vysielania") } }
            items(again, key = { it.start }) { a ->
                val running = recordingOf(recordings.values, channel, a, now)
                val set = running != null || Timers.isSet(timers, channel, a)
                GuideRow(a.start, a.title, "${dayName(TvGuide.dayOf(a.start), TvGuide.dayOf(now))} · do ${hourOf(a.end)}", a.start <= now, set, records = archived == null || set, onOpen = { vm.openProgramme(channel, a) }, modifier = Modifier.animateItem()) {
                    if (running != null) Recordings.stop(context, running.id)
                    else if (set) Timers.remove(context, "${channel.key}:${a.start}")
                    else record(context, channel, a.copy(picture = a.picture ?: picture), now)
                }
            }
        }
        androidx.compose.runtime.CompositionLocalProvider(LocalPageGlass provides under) { BackOnPicture(scrolled, p.title) { vm.back() } }
    }
}

@Composable
private fun Heading(channel: LiveChannel, p: Programme, now: Long, on: Boolean) = Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
    Text(p.title, fontSize = 24.sp, lineHeight = 30.sp, fontWeight = FontWeight.Bold, color = Yt.Light, maxLines = 3, overflow = TextOverflow.Ellipsis)
    Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        ChannelCircle(channel.logo, channel.label, null)
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(channel.label, fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium, color = Yt.Light, maxLines = 1)
                if (on) LiveTag(Modifier.padding(start = 8.dp))
            }
            Text("${dayName(TvGuide.dayOf(p.start), TvGuide.dayOf(now))}  ${timesOf(p)}", fontSize = 14.sp, lineHeight = 20.sp, color = Yt.Grey, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
    if (on) ProgressLine(p.progress(now), Modifier.padding(top = 12.dp).fillMaxWidth())
}

/** What a look into the archive for a show found ([read] false: it couldn't be read). */
private class Looked(val show: Subscriptions.Subscribable?, val read: Boolean)

/** Subscribes to the show, and says how it will be got (from the archive, or recorded); for one subscribed to it opens the settings. */
@Composable
private fun SubscribeAction(channel: LiveChannel, p: Programme, archive: Looked?, archived: Boolean, modifier: Modifier, onSettings: (String) -> Unit) {
    val context = LocalContext.current
    val subs by TvSubscriptions.all.collectAsState()
    val sub = TvSubscriptions.of(subs, channel.key, p.title)
    val at = TvSubscriptions.minuteOf(p.start)
    // subscribed to on its archive page: the same bell, without settings of its own
    val changed by Subscriptions.changes.collectAsState()
    val there = remember(archive, changed) { archive?.show?.takeIf { Subscriptions.isSubscribed(context, it) } }
    val on = sub != null || there != null
    Action(
        if (on) "Odoberané" else "Odoberať", if (on) YtIcons.BellOn else YtIcons.Bell,
        when {
            sub != null -> stateOf(sub)
            archive?.show != null || archived && archive?.read != true -> "Nové časti z archívu"
            archive == null -> "Zisťuje sa, či je v archíve…"
            else -> "Nahrá sa vždy okolo ${hourOf(at)}"
        }, modifier = modifier
    ) {
        if (sub != null) onSettings(sub.key)
        else if (there != null) Subscriptions.set(context, there, false)
        else if (archive?.read == true) TvSubscriptions.add(context, channel, p, archive.show)
        else TvSubscriptions.add(context, channel, p.title, at)
    }
}

/** A button with what it will do under it. [strong]: the white one, for the page's main thing. */
@Composable
private fun Action(label: String, icon: ImageVector, says: String, modifier: Modifier = Modifier, strong: Boolean = false, tint: Color? = null, enabled: Boolean = true, onClick: () -> Unit) = Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
    val ground by animateColorAsState(if (strong && enabled) Color.White else Yt.Glass, Motion.change(), label = "ground")
    val ink by animateColorAsState(if (!enabled) Yt.Grey else if (strong) Color.Black else Yt.Light, Motion.change(), label = "ink")
    Box(
        Modifier.fillMaxWidth().heightIn(min = 40.dp).clip(RoundedCornerShape(20.dp)).background(ground)
            .clickable(remember { MutableInteractionSource() }, if (strong) GlassPressDark else GlassPress, enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Crossfade(Triple(label, icon, tint), animationSpec = Motion.change(), label = "action") { (word, sign, colour) ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), Arrangement.Center, Alignment.CenterVertically) {
                Icon(sign, null, Modifier.size(20.dp), tint = colour ?: ink)
                Spacer(Modifier.width(8.dp))
                Text(word, fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
    Crossfade(says, Modifier.padding(top = 6.dp), Motion.change(), label = "says") {
        Text(it, Modifier.fillMaxWidth(), fontSize = 12.sp, lineHeight = 16.sp, color = Yt.Grey, textAlign = TextAlign.Center, minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}
