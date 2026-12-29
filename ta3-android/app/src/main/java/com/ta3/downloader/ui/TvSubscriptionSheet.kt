package com.ta3.downloader.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ta3.downloader.LIVE_CHANNELS
import com.ta3.downloader.LiveChannel
import com.ta3.downloader.Programme
import com.ta3.downloader.Subscriptions
import com.ta3.downloader.TvSubscription
import com.ta3.downloader.TvSubscriptions
import kotlinx.coroutines.CancellationException

/** What is known of a show's archive while its sheet is open. */
private sealed interface Archive {
    data object Looking : Archive
    /** [show] null: it hasn't got the show, or couldn't be read. */
    class Known(val show: Subscriptions.Subscribable?) : Archive
}

internal fun hourOf(minutes: Int) = "%d:%02d".format(minutes / 60, minutes % 60)

/**
 * The row of a sheet about [p] that subscribes to its show and says beforehand how it will be got: from the archive, or recorded. For one
 * subscribed to already it opens the settings ([onSettings]).
 */
@Composable
internal fun SubscribeRow(channel: LiveChannel, p: Programme, onSettings: (TvSubscription) -> Unit, onDone: () -> Unit) {
    val context = LocalContext.current
    // as it was when the sheet opened: its words don't change while it closes
    val sub = remember(channel, p) { TvSubscriptions.of(TvSubscriptions.all.value, channel.key, p.title) }
    if (sub != null) { SheetRow(YtIcons.BellOn, "Nastavenia odberu", stateOf(sub)) { onSettings(sub) }; return }
    var archive by remember(channel, p) { mutableStateOf<Archive>(Archive.Looking) }
    LaunchedEffect(channel, p) {
        archive = Archive.Known(try { TvSubscriptions.archiveOf(context, channel, p.title) } catch (e: CancellationException) { throw e } catch (e: Exception) { null })
    }
    val known = archive as? Archive.Known
    SheetRow(
        YtIcons.Bell, "Odoberať reláciu",
        when {
            known == null -> "Zisťuje sa, či je v archíve…"
            known.show != null -> "Nové časti sa budú sťahovať z archívu"
            else -> "Nahrá sa vždy, keď pôjde okolo ${hourOf(TvSubscriptions.minuteOf(p.start))}"
        }
    ) { if (known != null) { TvSubscriptions.add(context, channel, p, known.show); onDone() } }
}

internal fun stateOf(sub: TvSubscription) = when {
    !sub.record -> "Sťahuje sa z archívu"
    sub.always -> "Nahráva sa vždy, keď ide"
    sub.at == TvSubscriptions.NO_TIME -> "Nahrá sa, keď bude v programe"
    else -> "Nahráva sa okolo ${hourOf(sub.at)}"
}

/** How a subscribed show is got, when, and how many recordings are kept. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
internal fun TvSubscriptionSheet(key: String, onClose: () -> Unit) {
    val context = LocalContext.current
    val all by TvSubscriptions.all.collectAsState()
    var last by remember(key) { mutableStateOf(all.find { it.key == key }) }
    // unsubscribed: it stays as it was while the sheet closes
    all.find { it.key == key }?.let { last = it }
    val sub = last ?: return
    fun check(on: Boolean) = if (on) YtIcons.Check else null
    YtSheet(onClose) {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            SheetTitle(sub.title)
            if (sub.archive != null) {
                Part("Odkiaľ")
                SheetRow(YtIcons.Download, "Sťahovať z archívu", null, mark = check(!sub.record)) { TvSubscriptions.set(context, key, record = false) }
                SheetRow(YtIcons.Record, "Nahrávať z vysielania", null, mark = check(sub.record)) { TvSubscriptions.set(context, key, record = true) }
            }
            if (sub.record) {
                Part("Kedy nahrávať")
                SheetRow(YtIcons.Clock, if (sub.at == TvSubscriptions.NO_TIME) "Raz denne, prednostne večer" else "Len okolo ${hourOf(sub.at)}", null, mark = check(!sub.always)) { TvSubscriptions.set(context, key, always = false) }
                SheetRow(YtIcons.Calendar, "Vždy, keď ide", "aj reprízy", mark = check(sub.always)) { TvSubscriptions.set(context, key, always = true) }
                Part("Koľko nahrávok nechať")
                for (n in listOf(0, 3, 5, 10)) SheetRow(
                    YtIcons.Record, if (n == 0) "Všetky" else if (n < 5) "Posledné $n" else "Posledných $n",
                    if (n == 0) null else "staršie sa vymažú", mark = check(sub.keep == n)
                ) { TvSubscriptions.set(context, key, keep = n) }
            }
            Part("")
            SheetRow(YtIcons.Close, "Zrušiť odber", "nahrané časti zostanú") { TvSubscriptions.remove(context, key); onClose() }
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
internal fun Part(text: String) = Text(text, color = Yt.Grey, fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(start = 17.dp, end = 17.dp, top = 12.dp, bottom = 4.dp))

/** Subscribes to a show that isn't in the guide now: its name, and the channel it is on. */
@Composable
internal fun AddShowDialog(onClose: () -> Unit) {
    val context = LocalContext.current
    var title by remember { mutableStateOf("") }
    var channel by remember { mutableStateOf<LiveChannel?>(null) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val ready = channel != null && TvSubscriptions.bare(title).isNotEmpty()
    Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false)) {
        BlurBehind()
        Column(Modifier.width(328.dp).clip(RoundedCornerShape(28.dp)).background(windowGround(Yt.Menu)).padding(vertical = 24.dp)) {
            Text("Pridať reláciu", Modifier.padding(horizontal = 24.dp), fontFamily = com.ta3.downloader.player.TitleFace, fontWeight = FontWeight.Bold, fontSize = 20.sp, lineHeight = 24.sp, color = Yt.Light)
            Column(Modifier.padding(start = 24.dp, end = 24.dp, top = 20.dp).fillMaxWidth().border(BorderStroke(2.dp, Yt.Light), RoundedCornerShape(8.dp)).padding(horizontal = 14.dp, vertical = 8.dp)) {
                Text("Názov ako v TV programe", fontSize = 12.sp, lineHeight = 16.sp, color = Yt.Light)
                BasicTextField(
                    title, { title = it }, Modifier.fillMaxWidth().focusRequester(focus), singleLine = true,
                    textStyle = TextStyle(fontSize = 16.sp, lineHeight = 22.sp, color = Yt.Light), cursorBrush = SolidColor(Yt.Light)
                )
            }
            Text("Kanál", Modifier.padding(start = 24.dp, top = 16.dp, bottom = 4.dp), fontSize = 13.sp, color = Yt.Grey)
            val pills = rememberPills()
            LazyRow(Modifier.fillMaxWidth().height(48.dp), contentPadding = PaddingValues(horizontal = 24.dp), verticalAlignment = Alignment.CenterVertically) {
                items(LIVE_CHANNELS, key = { it.key }) { c -> Pill(c.label, channel === c, { channel = c }, pills, glass = true) }
            }
            Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 20.dp), horizontalArrangement = Arrangement.End) {
                DialogButton("Zrušiť", Color.Transparent, Yt.Light, true, onClose)
                Spacer(Modifier.width(8.dp))
                val ground by androidx.compose.animation.animateColorAsState(if (ready) Yt.Light else Yt.Glass, Motion.change(), label = "add")
                DialogButton("Odoberať", ground, if (ready) Yt.Page else Yt.Grey, ready) { TvSubscriptions.add(context, channel!!, title); onClose() }
            }
        }
    }
}

@Composable
private fun DialogButton(label: String, ground: Color, ink: Color, enabled: Boolean, onClick: () -> Unit) = Box(
    Modifier.height(40.dp).clip(RoundedCornerShape(50)).background(ground).clickable(enabled = enabled, onClick = onClick).padding(horizontal = 18.dp), contentAlignment = Alignment.Center
) { Text(label, fontSize = 16.sp, fontWeight = FontWeight.Medium, color = ink) }
