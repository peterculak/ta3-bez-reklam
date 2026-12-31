package com.ta3.downloader.ui

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ta3.downloader.Dest
import com.ta3.downloader.LIVE_CHANNELS
import com.ta3.downloader.LiveChannel
import com.ta3.downloader.MainViewModel
import com.ta3.downloader.Programme
import com.ta3.downloader.Recording
import com.ta3.downloader.Recordings
import com.ta3.downloader.Timer
import com.ta3.downloader.Timers
import com.ta3.downloader.TvGuide
import com.ta3.downloader.TvSubscription
import com.ta3.downloader.TvSubscriptions
import com.ta3.downloader.UiState
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/** How many days ahead can be looked at: as far as TA3, STVR and JOJ tell. */
private const val DAYS = 7L
private const val READ_QUIETLY_MS = 400L

/** What the guide showed last, so that it opens there again. */
private object GuidePlace {
    /** Null: the timers. */
    var channel by mutableStateOf<LiveChannel?>(LIVE_CHANNELS.first())
    var day by mutableStateOf<LocalDate?>(null)
}

private val DAY_NAMES = listOf("Po", "Ut", "St", "Št", "Pi", "So", "Ne")

/** "Dnes", "Zajtra", "Po 28. 12." */
internal fun dayName(day: LocalDate, today: LocalDate): String = when (day) {
    today -> "Dnes"
    today.plusDays(1) -> "Zajtra"
    else -> "${DAY_NAMES[day.dayOfWeek.value - 1]} ${day.dayOfMonth}. ${day.monthValue}."
}

/**
 * The TV programme of a channel for a day: ● records a programme when it is on ([Timers]), a tap opens its page ([ProgrammePage]).
 * "Naplánované" has all that is set.
 */
@Composable
internal fun GuideScreen(state: UiState, vm: MainViewModel, pad: Modifier) {
    val context = LocalContext.current
    val shown = LocalScreenShown.current
    val timers by Timers.all.collectAsState()
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(shown) { while (shown) { now = System.currentTimeMillis(); kotlinx.coroutines.delay(30_000) } }
    LaunchedEffect(shown) { if (shown) TvGuide.warm() }
    val today = TvGuide.dayOf(now)
    val day = GuidePlace.day?.takeIf { !it.isBefore(today) } ?: today
    val channel = GuidePlace.channel
    HeadedPage(pad, header = {
        LibraryTitle("TV program", pages = Dest.GUIDE, onPage = { vm.goTo(it) })
        val channelPills = rememberPills()
        HeaderPills { m, sides -> LazyRow(m, state = LocalScroll.current.list("guide:channels"), contentPadding = sides, verticalAlignment = Alignment.CenterVertically) {
            item(key = "timers") { Pill(if (timers.isEmpty()) "Naplánované" else "Naplánované ${timers.size}", channel == null, { GuidePlace.channel = null }, channelPills, glass = true) }
            items(LIVE_CHANNELS, key = { it.key }) { c -> Pill(c.label, channel === c, { GuidePlace.channel = c }, channelPills, glass = true) }
        } }
        val dayPills = rememberPills()
        if (channel != null) HeaderPills { m, sides -> LazyRow(m, contentPadding = sides, verticalAlignment = Alignment.CenterVertically) {
            items((0..DAYS).map { today.plusDays(it) }, key = { it.toString() }) { d -> Pill(dayName(d, today), d == day, { GuidePlace.day = d }, dayPills, glass = true) }
        } }
    }) { top ->
        if (channel == null) TimerList(timers, today, top) { c, p -> vm.openProgramme(c, p) }
        else DayOf(channel, day, timers, now, shown, state, vm, top)
    }
}

@Composable
private fun DayOf(channel: LiveChannel, day: LocalDate, timers: List<Timer>, now: Long, shown: Boolean, state: UiState, vm: MainViewModel, top: androidx.compose.ui.unit.Dp) {
    Box(Modifier.fillMaxSize()) {
        // one list blends into the other: the one before stays until the next is read, unless that takes long enough to need a word
        val wanted = channel to day
        var ready by remember { mutableStateOf(wanted) }
        if (ready != wanted && TvGuide.keptDay(channel, day) != null) ready = wanted
        LaunchedEffect(wanted) {
            if (ready == wanted) return@LaunchedEffect
            kotlinx.coroutines.withTimeoutOrNull(READ_QUIETLY_MS) {
                try { TvGuide.day(channel, day) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { }   // the list says so
            }
            ready = wanted
        }
        androidx.compose.animation.Crossfade(ready, Modifier.fillMaxSize(), Motion.change(), label = "day") { (c, d) ->
            DayList(c, d, timers, now, shown, rememberArchived(c, state, vm), top) { vm.openProgramme(c, it) }
        }
    }
}

@Composable
private fun DayList(channel: LiveChannel, day: LocalDate, timers: List<Timer>, now: Long, shown: Boolean, archived: Map<String, String>, top: androidx.compose.ui.unit.Dp, onOpen: (Programme) -> Unit) {
    val context = LocalContext.current
    var again by remember { mutableIntStateOf(0) }
    // null: not read yet
    var list by remember(channel, day) { mutableStateOf(TvGuide.keptDay(channel, day)) }
    var failed by remember(channel, day) { mutableStateOf(false) }
    LaunchedEffect(channel, day, again, shown) {
        if (!shown) return@LaunchedEffect
        failed = false
        try { list = TvGuide.day(channel, day) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { failed = list == null }
    }
    val programmes = list?.filter { it.end > now }
    val subs by TvSubscriptions.all.collectAsState()
    val recordings by Recordings.active.collectAsState()
    when {
        programmes == null && !failed -> Middle { CircularProgressIndicator() }
        programmes == null -> Middle {
            Said("Program sa nepodarilo načítať")
            Text("Skúsiť znova", color = Yt.Light, fontSize = 15.sp, fontWeight = FontWeight.Medium, modifier = Modifier.clickable { again++ }.padding(16.dp))
        }
        programmes.isEmpty() -> Middle { Said(if (channel.key in com.ta3.downloader.MARKIZA_CHANNELS.map { it.key }) "Markíza zverejňuje program len na dnes a zajtra" else "Na tento deň ešte nie je program") }
        else -> LazyColumn(Modifier.fillMaxSize(), state = LocalScroll.current.list("guide:${channel.key}:$day"), contentPadding = PaddingValues(top = top + 4.dp, bottom = 24.dp + LocalUnderTabs.current)) {
            items(programmes, key = { it.start }) { p ->
                val on = p.start <= now
                val running = recordingOf(recordings.values, channel, p, now)
                val set = running != null || Timers.isSet(timers, channel, p)
                val kept = TvSubscriptions.bare(p.title) in archived
                GuideRow(p.start, p.title, when {
                    running != null -> "Nahráva sa · do ${hourOf(p.end)}"
                    kept -> "do ${hourOf(p.end)} · bude v archíve"
                    p.internetOff -> "Na internete sa nevysiela"
                    else -> "do ${hourOf(p.end)}"
                }, on, set, records = !kept || set, onOpen = { onOpen(p) },
                    subscribed = TvSubscriptions.of(subs, channel.key, p.title) != null) {
                    when {
                        running != null -> Recordings.stop(context, running.id)
                        set -> Timers.remove(context, "${channel.key}:${p.start}")
                        // only a notice would be recorded: its page says so
                        p.internetOff -> onOpen(p)
                        else -> record(context, channel, p, now)
                    }
                }
            }
        }
    }
}

/** The shows of [channel] that its archive gets ([TvSubscriptions.archived]): they are downloaded, not recorded. */
@Composable
internal fun rememberArchived(channel: LiveChannel, state: UiState, vm: MainViewModel): Map<String, String> {
    val ta3 = channel.key == com.ta3.downloader.Ta3Channel.key
    LaunchedEffect(channel) { if (ta3 && state.ta3Shows.isEmpty() && !state.ta3ShowsLoading) vm.loadTa3Shows() }
    val joj = channel.key.startsWith("joj")
    LaunchedEffect(channel) { if (joj && state.jojCurrent.isEmpty() && !state.jojShowsLoading) vm.loadJojShows() }
    val newest = com.ta3.downloader.SHOW_CHANNELS.find { it.key == channel.key }?.let { state.newest[it.tab] }.orEmpty()
    return remember(channel, newest, state.ta3Shows, state.jojCurrent, state.allYtChannels) {
        TvSubscriptions.archived(channel, newest, state.ta3Shows, LocalDate.now(TvGuide.zone), state.jojCurrent, state.allYtChannels)
    }
}

/** The recording of [p] that runs now, by its timer or started by hand while it was on. */
internal fun recordingOf(all: Collection<Recording>, channel: LiveChannel, p: Programme, now: Long): Recording? =
    all.find { it.channel == channel.key && !it.over && (it.aired == p.start || p.start <= now && it.aired == null && it.title == p.title) }

/** Records [p]: from now on what is on, else when it comes. */
internal fun record(context: android.content.Context, channel: LiveChannel, p: Programme, now: Long) {
    if (p.start <= now) Recordings.start(context, channel, p, Recordings.endOf(p, now) ?: p.end)?.let { Toast.makeText(context, it, Toast.LENGTH_LONG).show() }
    else Timers.add(context, channel, p)
}

/** The shows subscribed to, and under them everything that is set, by day. */
@Composable
private fun TimerList(timers: List<Timer>, today: LocalDate, top: androidx.compose.ui.unit.Dp, onOpen: (LiveChannel, Programme) -> Unit) {
    val context = LocalContext.current
    val subs by TvSubscriptions.all.collectAsState()
    var settings by remember { mutableStateOf<String?>(null) }
    settings?.let { TvSubscriptionSheet(it) { settings = null } }
    var adding by remember { mutableStateOf(false) }
    if (adding) AddShowDialog { adding = false }
    LazyColumn(Modifier.fillMaxSize(), state = rememberLazyListState(), contentPadding = PaddingValues(top = top + 4.dp, bottom = 24.dp + LocalUnderTabs.current)) {
        item(key = "add") { SheetRow(YtIcons.Plus, "Pridať reláciu podľa názvu", "nahrá sa, keď ju kanál zaradí do programu") { adding = true } }
        if (timers.isEmpty() && subs.isEmpty()) item(key = "nothing") { Box(Modifier.fillMaxWidth().padding(top = 48.dp), contentAlignment = Alignment.Center) { Said("Nič nie je naplánované. Vyberte kanál a deň a pri programe ťuknite na ●.") } }
        if (subs.isNotEmpty()) item(key = "subs") { Part("Odoberané relácie") }
        items(subs, key = { "sub:${it.key}" }) { s ->
            Box(Modifier.animateItem()) { SheetRow(YtIcons.BellOn, s.title, "${s.live?.label.orEmpty()} · ${stateOf(s)}") { settings = s.key } }
        }
        if (timers.isNotEmpty() && subs.isNotEmpty()) item(key = "timers") { Part("Najbližšie nahrávania") }
        items(timers, key = { it.id }) { t ->
            GuideRow(t.start, t.title, "${t.live?.label.orEmpty()} · ${dayName(TvGuide.dayOf(t.start), today)}", now = false, set = true, onOpen = t.live?.let { c -> { onOpen(c, Programme(t.title, t.start, t.end, t.picture)) } }, modifier = Modifier.animateItem(), subscribed = t.show != null) { Timers.remove(context, t.id) }
        }
    }
}

@Composable
internal fun GuideRow(start: Long, title: String, under: String, now: Boolean, set: Boolean, onOpen: (() -> Unit)?, modifier: Modifier = Modifier, subscribed: Boolean = false, records: Boolean = true, onRecord: () -> Unit) {
    Row(
        modifier.fillMaxWidth().then(if (now) Modifier.background(Yt.Panel) else Modifier)
            .then(if (onOpen != null) Modifier.clickable(remember { MutableInteractionSource() }, GlassPress, onClickLabel = "Podrobnosti", onClick = onOpen) else Modifier)
            .heightIn(min = 64.dp).padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(hourOf(start), color = if (now) Yt.Light else Yt.Grey, fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium, maxLines = 1, softWrap = false, modifier = Modifier.width(68.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = Yt.Light, fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (subscribed) { androidx.compose.material3.Icon(YtIcons.BellOn, "Odoberaná relácia", Modifier.padding(end = 4.dp).size(14.dp), tint = Yt.Grey) }
                if (now) { LiveTag(); Spacer(Modifier.width(6.dp)) }
                Text(under, color = Yt.Grey, fontSize = 13.sp, lineHeight = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (records) GlassIcon(YtIcons.Record, if (set) "Zrušiť nahrávanie: $title" else "Nahrať: $title", size = 48.dp, tint = if (set) Yt.Red else Yt.Light, onClick = onRecord)
    }
}

internal fun hourOf(at: Long) = Instant.ofEpochMilli(at).atZone(java.time.ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("H:mm"))

@Composable
private fun Middle(content: @Composable () -> Unit) = Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) { content() }
}

@Composable
private fun Said(text: String) = Text(text, color = Yt.Grey, fontSize = 15.sp, lineHeight = 21.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 40.dp))
