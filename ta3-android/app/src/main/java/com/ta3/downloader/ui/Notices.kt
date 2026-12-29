package com.ta3.downloader.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ta3.downloader.UpdateManager
import com.ta3.downloader.UpdateNeeds
import com.ta3.downloader.UpdateStatus
import com.ta3.downloader.player.OnlineVideo
import com.ta3.downloader.player.PlayerStage
import kotlinx.coroutines.delay

/** The first page is there and still before a notice comes. */
private const val AFTER_MS = 1_500L
/** Between one notice leaving and the next coming. */
private const val BETWEEN_MS = 600L

/**
 * Something the app tells once: it comes in the first [NOTICE_TIMES] runs until it is answered, or until what it is about was found
 * without it, then never again. [shown] and [setShown]: in how many runs it was seen, kept in the settings.
 */
internal class OnceNotice(private val shown: (Context) -> Int, private val setShown: (Context, Int) -> Unit) {
    /** Still to be told. */
    var due by mutableStateOf(false)
        private set
    private var counted = false

    fun start(context: Context) { due = shown(context) < NOTICE_TIMES }

    /** It is on the screen: counted once for each run of the app. */
    fun seen(context: Context) {
        if (counted || !due) return
        counted = true
        setShown(context, shown(context) + 1)
    }

    fun done(context: Context) {
        due = false
        setShown(context, com.ta3.downloader.AppSettings.PREVIEWS_NOTICE_DONE)
    }
}

/** In how many runs of the app a notice comes if it isn't answered. */
private const val NOTICE_TIMES = 3

/** A notice over the page: [text], and buttons with what they do. */
private class Notice(val text: String, val close: String, val onClose: () -> Unit, val buttons: List<Pair<String, () -> Unit>>) {
    // the same words are the same notice, whatever made it
    override fun equals(other: Any?) = other is Notice && other.text == text
    override fun hashCode() = text.hashCode()
}

/**
 * What the app has to tell, over the page, above the bottom bar, until it is answered; one at a time, and not while
 * [allowed] is false (an open player). The small player stands above it.
 * - Once, to everyone: videos play by themselves, and where to change it ([onSettings]).
 * - Once, on Domov ([onHome]): YouTube's videos are there, and where to choose what is ([onHomeSettings]). Not in the run that tells the first.
 * - Once the sheet about the glass theme is answered: where the theme is changed ([onLookSettings]).
 * - Once, while something downloads here or on the Raspberry Pi ([downloading]): its progress is on the locked screen, and where to turn it off ([onLiveSettings]).
 * - A new version that needs the user ([updateNotice]), if [updates] (Nastavenia says it itself); not while something plays or downloads, as it has to wait then.
 */
@Composable
internal fun Notices(allowed: Boolean, updates: Boolean, onHome: Boolean, onSettings: () -> Unit, onHomeSettings: () -> Unit, downloading: Boolean, onLiveSettings: () -> Unit, onLookSettings: () -> Unit) {
    val context = LocalContext.current
    var ready by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { delay(AFTER_MS); ready = true }
    val look = allowed && LookNews.after
    val previews = ready && allowed && !look && OnlineVideo.notice.due
    LaunchedEffect(previews) { if (previews) OnlineVideo.notice.seen(context) }
    val another = remember { OnlineVideo.notice.due }
    val home = ready && allowed && !look && onHome && !another && HomeSections.notice.due
    LaunchedEffect(home) { if (home) HomeSections.notice.seen(context) }
    val signedIn by com.ta3.downloader.YouTubeAccount.isSignedIn.collectAsState()
    val disk by com.ta3.downloader.PiLink.disk.collectAsState()
    val live = ready && allowed && !look && !previews && !home && LiveProgressSettings.notice.due && (downloading || disk?.films?.any { it.running } == true)
    LaunchedEffect(live) { if (live) LiveProgressSettings.notice.seen(context) }
    val told = look || previews || home || live
    var between by remember { mutableStateOf(false) }
    LaunchedEffect(told) { if (told) between = true else if (between) { delay(BETWEEN_MS); between = false } }

    val status by UpdateManager.status.collectAsState()
    val later by UpdateManager.laterUntil.collectAsState()
    val waits = updateWaitsFor() != null
    val update = updateNotice(status)
        ?.takeIf { ready && allowed && updates && !told && !between && !waits && System.currentTimeMillis() >= later }

    BottomNotice(
        when {
            look -> {
                val done = { LookNews.after = false }
                Notice(
                    if (Look.glass) "Sklo je zapnuté. Vrátiť klasický vzhľad sa dá v Nastaveniach, v časti Vzhľad." else "Sklo si môžete zapnúť aj neskôr v Nastaveniach, v časti Vzhľad.",
                    "Zavrieť oznam", done, listOf("Ukázať" to { done(); onLookSettings() }, "Dobre" to done)
                )
            }
            previews -> Notice(
                "Ukážky videí sa cez Wi-Fi prehrávajú samy. Cez mobilné dáta sú vypnuté.", "Zavrieť oznam", { OnlineVideo.notice.done(context) },
                listOf("Nastaviť" to { OnlineVideo.notice.done(context); onSettings() })
            )
            home -> {
                val done = { HomeSections.notice.done(context) }
                val edit = "Upraviť" to { done(); onHomeSettings() }
                if (signedIn) Notice("Na Domove sú už aj videá z YouTube a Shorts. Čo tu chcete mať, si vyberiete sami.", "Zavrieť oznam", done, listOf(edit, "Dobre" to done))
                else Notice(
                    "Na Domove môžete mať aj videá z YouTube a Shorts. Stačí sa prihlásiť na YouTube.", "Zavrieť oznam", done,
                    listOf(edit, "Prihlásiť sa" to { done(); context.startActivity(android.content.Intent(context, com.ta3.downloader.YouTubeLoginActivity::class.java)) })
                )
            }
            live -> {
                val done = { LiveProgressSettings.notice.done(context) }
                Notice(
                    "Novinka: priebeh sťahovania vidíte aj na zamknutej obrazovke. Je to zapnuté, vypnúť sa to dá v Nastaveniach.", "Zavrieť oznam", done,
                    listOf("Nastaviť" to { done(); onLiveSettings() }, "Dobre" to done)
                )
            }
            update != null -> Notice(
                update.text, "Neskôr", { UpdateManager.later(context) },
                listOf(update.button to { UpdateManager.updateNow(context) })
            )
            else -> null
        }
    )
}

/** What the notice says about a version that needs the user; null: nothing to say. */
internal class UpdateText(val text: String, val button: String)

internal fun updateNotice(status: UpdateStatus): UpdateText? = when ((status as? UpdateStatus.Ready)?.needs) {
    null, UpdateNeeds.NOTHING -> null
    UpdateNeeds.PERMISSION -> UpdateText(
        "Nová verzia aplikácie je pripravená. Android chce, aby sa jej aktualizácie raz povolili: na ďalšej obrazovke zapni prepínač a vráť sa späť.", "Povoliť"
    )
    UpdateNeeds.TAP -> UpdateText(
        "Nová verzia aplikácie je pripravená. Aplikácia sa na chvíľu zavrie, stiahnuté videá zostanú. Ak Google ponúkne kontrolu aplikácie, povoľ ju.", "Aktualizovať"
    )
    UpdateNeeds.CLOSED -> UpdateText("Aktualizácia sa nedokončila. Nová verzia je stále pripravená, stačí ju potvrdiť v okne Androidu.", "Skúsiť znova")
    UpdateNeeds.SCAN -> UpdateText(
        "Google Play Protect aktualizáciu zastavil, kým nestihla prebehnúť kontrola aplikácie. Ťukni na Pokračovať a povoľ kontrolu — môže trvať aj minútu, inštalácia potom pokračuje sama.", "Pokračovať"
    )
    UpdateNeeds.FAILED -> UpdateText("Aktualizácia sa nepodarila. Aplikácia funguje ďalej ako doteraz.", "Skúsiť znova")
}

@Composable
private fun BottomNotice(notice: Notice?) {
    val density = LocalDensity.current
    val visible = notice != null
    // what it said stays in it while it leaves
    var last by remember { mutableStateOf(notice) }
    if (notice != null) last = notice
    var height by remember { mutableStateOf(0.dp) }
    LaunchedEffect(visible, height) {
        PlayerStage.raised.animateTo(if (visible) height else 0.dp, if (visible) Motion.enter() else Motion.leave())
    }
    Box(Modifier.fillMaxSize().padding(bottom = LocalBottomBar.current).offset { androidx.compose.ui.unit.IntOffset(0, (BottomTabs.HEIGHT.toPx() * BottomTabs.down.value).toInt()) }, contentAlignment = Alignment.BottomCenter) {
        // from behind the bottom bar, which is drawn over it
        AnimatedVisibility(visible, enter = slideInVertically(Motion.enter()) { it }, exit = slideOutVertically(Motion.leave()) { it }) {
            AnimatedContent(
                last, Modifier.onSizeChanged { height = with(density) { it.height.toDp() } }.padding(8.dp).fillMaxWidth()
                    .then(if (Look.glass) Modifier.clip(RoundedCornerShape(26.dp)).background(Color(0xFF3A3A3A).copy(alpha = 0.92f)) else Modifier.shadow(6.dp, RoundedCornerShape(12.dp)).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceVariant))
                    .semantics { liveRegion = LiveRegionMode.Polite },
                transitionSpec = { Motion.fadeIn togetherWith Motion.fadeOut using SizeTransform { _, _ -> Motion.move() } }, label = "notice"
            ) { n ->
                if (n != null) Column {
                    Row {
                        Text(
                            n.text, Modifier.weight(1f).padding(start = 14.dp, top = 12.dp),
                            color = MaterialTheme.colorScheme.onSurface, fontSize = 14.sp, lineHeight = 19.sp
                        )
                        IconButton(onClick = n.onClose) {
                            Icon(YtIcons.Close, n.close, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    Row(Modifier.align(Alignment.End).padding(end = 4.dp)) {
                        for ((name, act) in n.buttons) TextButton(onClick = act) { Text(name, fontSize = 14.sp, fontWeight = FontWeight.Bold) }
                    }
                }
            }
        }
    }
}
