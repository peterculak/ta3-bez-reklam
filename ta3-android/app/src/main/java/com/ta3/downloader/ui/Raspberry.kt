package com.ta3.downloader.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.spring
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.filled.CheckCircle
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.Tv
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import com.ta3.downloader.ActiveDownload
import com.ta3.downloader.AppLogger
import com.ta3.downloader.ChannelLogos
import com.ta3.downloader.DownloadStatus
import com.ta3.downloader.Episode
import com.ta3.downloader.PiLink
import com.ta3.downloader.PrehrajScraper
import com.ta3.downloader.TmdbItem
import com.ta3.downloader.player.CardPicture
import com.ta3.downloader.player.CardSigns
import com.ta3.downloader.player.CardVideo
import com.ta3.downloader.player.CardVideoView
import com.ta3.downloader.player.PageCards
import com.ta3.downloader.player.Playback
import com.ta3.downloader.player.cardPicture
import com.ta3.downloader.player.cardsPage
import com.ta3.downloader.player.openCard
import com.ta3.downloader.player.rememberCardVideo
import com.ta3.downloader.player.rememberPageCards
import com.ta3.downloader.player.underFinger
import com.ta3.downloader.player.PlaybackPositions
import com.ta3.downloader.player.PrehrajHistory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/** Stiahnuté's pill for the films on the Pi. */
internal const val RASPBERRY_LABEL = "Raspberry"

internal fun Context.activity(): Activity? = generateSequence(this) { (it as? ContextWrapper)?.baseContext }.firstNotNullOfOrNull { it as? Activity }

private fun toast(context: Context, text: String) = Toast.makeText(context.applicationContext, text, Toast.LENGTH_LONG).show()

/**
 * Where a Prehraj.to film should be saved, asked when a Raspberry Pi is paired. The question outlives the player's
 * button, which goes away with the controls: [PiChoiceHost] at the root of each activity shows it.
 */
object PiChoice {
    /** [pages]: finds the film's Prehraj.to page (a series episode has to be looked up first). */
    class Ask(val activity: Activity, val title: String, val item: TmdbItem?, val season: Int?, val episode: Int?, val pages: suspend () -> String, val onPhone: () -> Unit)

    internal val asked = MutableStateFlow<Ask?>(null)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var sending: Job? = null

    fun paired(context: Context) = PiLink.load(context) != null

    /** False: nothing to ask (no Pi), the caller downloads to the phone. */
    fun ask(context: Context, title: String, item: TmdbItem?, season: Int?, episode: Int?, pages: suspend () -> String, onPhone: () -> Unit): Boolean {
        val activity = context.activity()
        if (activity == null || !paired(context)) return false
        asked.value = Ask(activity, title, item, season, episode, pages, onPhone)
        return true
    }

    internal fun send(app: Context, a: Ask) {
        if (sending?.isActive == true) { toast(app, "Predošlý film sa ešte posiela"); return }
        sending = scope.launch {
            try {
                val page = a.pages()
                val disk = PiLink.add(app, page, a.title, a.item, a.season, a.episode)
                val film = disk.films.firstOrNull { it.pageUrl == page }
                toast(app, if (film?.state == "done") "Na Raspberry už je" else "Raspberry sťahuje: ${a.title}")
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                AppLogger.w("PiChoice", "Not sent: ${e.message}")
                toast(app, (e as? PiLink.PiException)?.message ?: PrehrajScraper.reasonOf(e) ?: "Súbor sa nepodarilo nájsť")
            }
        }
    }
}

/** Shows [PiChoice]'s question in the activity it was asked in. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PiChoiceHost() {
    val context = LocalContext.current
    val activity = remember(context) { context.activity() }
    val a = PiChoice.asked.collectAsState().value?.takeIf { it.activity === activity } ?: return
    var problem by remember(a) { mutableStateOf<String?>(null) }
    val disk by PiLink.disk.collectAsState()
    LaunchedEffect(a) {
        try { PiLink.refresh(context) } catch (e: PiLink.PiException) { problem = e.message }
    }
    val close = { PiChoice.asked.value = null }
    YtSheet(close) {
        SheetTitle("Kam uložiť?")
        SheetRow(Icons.Outlined.PhoneAndroid, "V telefóne", null) { close(); a.onPhone() }
        SheetRow(Icons.Outlined.Tv, "Na Raspberry", problem ?: diskText(disk)) { close(); PiChoice.send(context.applicationContext, a) }
        Spacer(Modifier.height(16.dp))
    }
}

internal fun diskText(d: PiLink.Disk?): String = when {
    d == null -> "Pozriete si ho na televízore"
    !d.available -> "Disk nie je pripojený"
    else -> "Pozriete si ho na televízore · voľné ${formatFileSize(d.free)}"
}

internal fun filmText(f: PiLink.Film): String = when (f.state) {
    "done" -> "Stiahnuté · ${formatFileSize(f.size)}"
    "downloading" -> (if (f.size > 0) "Sťahuje sa ${(f.progress * 100).toInt()} %" else "Pripravuje sa…") + (f.error?.let { " · $it" } ?: "")
    "queued" -> "Čaká v poradí"
    else -> f.error ?: "Nepodarilo sa stiahnuť"
}

/** Asks the Pi again and again while the screen is seen; the reason when it doesn't answer. */
@Composable
private fun watchPi(): String? {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val paired by PiLink.paired.collectAsState()
    var problem by remember { mutableStateOf<String?>(null) }
    val shown = LocalScreenShown.current
    LaunchedEffect(paired, shown) {
        if (paired == null || !shown) return@LaunchedEffect
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                problem = try { PiLink.refresh(context); null } catch (e: PiLink.PiException) { e.message }
                delay(if (problem != null) 15_000L else if (PiLink.disk.value?.films?.any { it.running } == true) 4_000L else 20_000L)
            }
        }
    }
    return problem
}

private fun filmsCount(d: PiLink.Disk): String = if (!d.available) "Disk nie je pripojený" else
    when (val n = d.films.size) { 0 -> "Žiadne filmy"; 1 -> "1 film"; in 2..4 -> "$n filmy"; else -> "$n filmov" } + " · voľné ${formatFileSize(d.free)}"

/** Its name as the player and the cards say it: "Simpsonovi · S5 E3". */
internal fun filmTitle(f: PiLink.Film): String = when {
    f.item == null -> f.title
    f.season != null && f.episode != null -> "${f.item.title} · S${f.season} E${f.episode}"
    else -> f.item.title
}

/** The id its position is kept under: the same as when it plays from Prehraj.to. */
internal fun filmPlayId(f: PiLink.Film): String =
    if (f.item?.isTv == true && f.season != null && f.episode != null) Playback.seriesKey(f.item.id, f.season, f.episode) else f.pageUrl

/** Stiahnuté under the pill Raspberry: the films on the Pi's disk as cards, played straight from it. */
@Composable
internal fun PiFilmsList(listState: LazyListState, padding: PaddingValues) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val problem = watchPi()
    val disk by PiLink.disk.collectAsState()
    var remove by remember { mutableStateOf<PiLink.Film?>(null) }
    var busy by remember { mutableStateOf(false) }
    fun run(what: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try { what() } catch (e: PiLink.PiException) { toast(context, e.message ?: "Nepodarilo sa") } finally { busy = false }
        }
    }
    val cards = rememberPageCards(listState)
    cards.counts = false   // watching it doesn't download it to the phone
    fun play(f: PiLink.Film, video: CardVideo) {
        if (f.state == "error") { run { PiLink.add(context, f.pageUrl, f.title, null, null, null) }; return }
        if (!f.plays) { toast(context, "Ešte sa nedá prehrať, počkajte chvíľu"); return }
        run {
            val url = PiLink.address(context, f.id)
            if (f.item != null && !f.item.isTv) PrehrajHistory.record(context, PrehrajHistory.Entry(f.item.title, f.item.heroUrl, f.pageUrl, posterUrl = f.item.posterUrl, item = f.item))
            if (!PiLink.isDirect(url)) toast(context, "Cez Tailscale je Raspberry pomalé, film sa môže zasekávať")
            openCard(context, video, filmEpisode(f), null, CardPicture(filmPicture(f), null, false)) { at, _ ->
                Playback.playStream(context, id = filmPlayId(f), title = filmTitle(f), url = url, artworkUrl = f.item?.heroUrl, at = at)
            }
        }
    }
    LazyColumn(state = listState, modifier = Modifier.fillMaxSize().cardsPage(cards), contentPadding = padding) {
        item(key = "pi-says") {
            Text(problem ?: disk?.let { filmsCount(it) } ?: "Zisťujem…", Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
        }
        items(disk?.films.orEmpty(), key = { it.id }) { f -> PiFilmCard(f, cards, Modifier.animateItem(), onPlay = { play(f, it) }, onRemove = { remove = f }) }
    }
    remove?.let { f ->
        val stops = f.running
        AlertDialog(
            onDismissRequest = { remove = null },
            title = { Text(if (stops) "Zrušiť sťahovanie?" else "Vymazať z Raspberry?") },
            text = { Text(filmTitle(f) + if (stops) "\n\nČo sa už stiahlo, sa vymaže." else "\n\nFilm sa vymaže z disku, zmizne aj z televízora.") },
            confirmButton = { TextButton(onClick = { remove = null; run { PiLink.delete(context, f.id) } }) {
                Text(if (stops) "Zrušiť sťahovanie" else "Vymazať", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold) } },
            dismissButton = { TextButton(onClick = { remove = null }) { Text("Nechať") } }
        )
    }
}

private fun filmPicture(f: PiLink.Film): String? = f.item?.heroUrl ?: f.item?.posterUrl
private fun filmEpisode(f: PiLink.Film) = Episode(filmTitle(f), "", url = filmPlayId(f), showName = "prehraj", thumbnailUrl = filmPicture(f))

/** A film on the Pi, looking and playing silently as [FeedCard], from the Pi; not through Tailscale, too slow for it. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PiFilmCard(f: PiLink.Film, cards: PageCards, modifier: Modifier, onPlay: (CardVideo) -> Unit, onRemove: () -> Unit) {
    val context = LocalContext.current
    val id = filmPlayId(f)
    val picture = filmPicture(f)
    val episode = remember(id, picture) { filmEpisode(f) }
    val video = rememberCardVideo(cards, episode, null, enabled = f.plays, onPi = {
        PiLink.address(context, f.id).also { if (!PiLink.isDirect(it)) throw java.io.IOException("only through Tailscale") }
    })
    val tap = { onPlay(video) }
    val changes by PlaybackPositions.changes.collectAsState()
    val playing = Playback.nowPlaying.collectAsState().value?.id == id
    val watched = remember(changes, id) {
        val total = PlaybackPositions.lengthOf(context, id)
        if (PlaybackPositions.isFinished(context, id)) 1f else if (total > 0) (PlaybackPositions.resumeAt(context, id).toFloat() / total).coerceIn(0f, 1f) else 0f
    }
    val active = remember(f) {
        if (f.state == "done") null else ActiveDownload(
            Episode(f.title, "", url = f.pageUrl, showName = "prehraj"), "manual", null, video = true, progress = f.progress,
            status = when { f.state == "error" -> DownloadStatus.FAILED; f.state == "downloading" && f.size > 0 -> DownloadStatus.DOWNLOADING; else -> DownloadStatus.RESOLVING })
    }
    var menu by remember { mutableStateOf(false) }
    Column(modifier.fillMaxWidth().padding(bottom = FEED_GAP).combinedClickable(onLongClick = { menu = true }, onClick = tap).underFinger(cards, id)) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).cardPicture(cards, video, listOf(id)).background(Yt.Panel)) {
            if (picture != null) Picture(picture, Modifier.fillMaxSize())
            else Icon(Icons.Outlined.Tv, null, Modifier.align(Alignment.Center).size(48.dp), tint = Yt.Grey)
            CardVideoView(video)
            CardSigns(cards, video)
            if (watched > 0f) LinearProgressIndicator(progress = { watched }, modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
                color = Color.Red, trackColor = Color.White.copy(alpha = 0.3f), gapSize = 0.dp, drawStopIndicator = {})
        }
        Column(Modifier.fillMaxWidth().feedPanel(picture).padding(start = 16.dp, end = 16.dp, top = 11.7.dp, bottom = 15.3.dp)) {
            Text(filmTitle(f), fontSize = 18.sp, lineHeight = 19.8.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis, color = Yt.Light)
            Spacer(Modifier.height(6.2.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                ChannelCircle(ChannelLogos.fixedLogo("prehraj"), "Prehraj.to", null)
                Column(Modifier.weight(1f).padding(horizontal = 8.dp)) {
                    MetaLine(if (playing) "Prehráva sa" else if (f.ready) "Dá sa už pozerať" else "Prehraj.to", if (playing) Yt.Light else Yt.Grey)
                    MetaLine(filmText(f), if (f.state == "error") MaterialTheme.colorScheme.error else Yt.Grey)
                }
                Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) { DownloadState(f.state == "done", active, tap, onRemove, glyph = 20.dp) }
                Box {
                    GlassIcon(Icons.Filled.MoreHoriz, "Ďalšie možnosti", glyph = 20.dp) { menu = true }
                    if (menu) GlassMenu(true, { menu = false }, listOfNotNull(
                        if (f.plays) MenuAction(Icons.Filled.PlayArrow, "Prehrať", tap) else if (f.state == "error") MenuAction(Icons.Filled.Refresh, "Skúsiť znova", tap) else null,
                        MenuAction(Icons.Outlined.Delete, if (f.running) "Zrušiť sťahovanie" else "Vymazať z Raspberry", onRemove)
                    ))
                }
            }
        }
    }
}

/** Paired: felt, as one looks at the TV. */
private fun buzz(context: Context) {
    val v = context.getSystemService(android.os.Vibrator::class.java) ?: return
    v.vibrate(
        if (android.os.Build.VERSION.SDK_INT >= 29) android.os.VibrationEffect.createPredefined(android.os.VibrationEffect.EFFECT_DOUBLE_CLICK)
        else android.os.VibrationEffect.createOneShot(60, android.os.VibrationEffect.DEFAULT_AMPLITUDE)
    )
}

/** Nastavenia's card: pairs the Pi with the code on the TV, or forgets it. */
@Composable
fun RaspberryCard() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    remember { PiLink.load(context) }
    val paired by PiLink.paired.collectAsState()
    val disk by PiLink.disk.collectAsState()
    var waiting by remember { mutableStateOf<Job?>(null) }
    var said by remember { mutableStateOf<String?>(null) }
    val problem = watchPi()
    var ask by remember { mutableStateOf(false) }
    var leaving by remember { mutableStateOf(false) }
    if (ask) AlertDialog(
        onDismissRequest = { ask = false },
        title = { Text("Odpojiť od Raspberry?") },
        text = { Text("Tento telefón už nebude môcť posielať filmy na Raspberry. Stiahnuté filmy tam zostanú. Znova ho pripojíte kódom z televízora.") },
        confirmButton = { TextButton(onClick = {
            ask = false; leaving = true
            scope.launch {
                said = try { if (PiLink.leave(context)) "Odpojené." else "Odpojené, ale Raspberry neodpovedalo. Odoberte telefón aj na televízore v Nastaveniach." } finally { leaving = false }
            }
        }) { Text("Odpojiť", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold) } },
        dismissButton = { TextButton(onClick = { ask = false }) { Text("Nechať") } }
    )

    fun scan() {
        said = null
        val options = GmsBarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).enableAutoZoom().build()
        GmsBarcodeScanning.getClient(context, options).startScan()
            .addOnSuccessListener { b ->
                val code = PiLink.parseCode(b.rawValue.orEmpty())
                if (code == null) { said = "Toto nie je kód z televízora."; return@addOnSuccessListener }
                waiting = scope.launch {
                    said = try { PiLink.pair(context, code); buzz(context); null }
                    catch (e: CancellationException) { throw e }
                    catch (e: Exception) { (e as? PiLink.PiException)?.message ?: "Nepodarilo sa pripojiť." }
                    finally { waiting = null }
                }
            }
            .addOnFailureListener { AppLogger.w("Raspberry", "Scanner: ${it.message}"); said = "Skener sa nepodarilo otvoriť. Skúste to o chvíľu." }
    }

    Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Text("RASPBERRY", Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp),
            color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
        Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp)) {
            // the mark and the words change in their places; the card grows or shrinks smoothly
            Row(verticalAlignment = Alignment.CenterVertically) {
                AnimatedContent(
                    if (waiting != null) 1 else if (paired != null) 2 else 0, Modifier.size(28.dp), contentAlignment = Alignment.Center, label = "raspberry",
                    transitionSpec = { (Motion.fadeIn + scaleIn(spring(dampingRatio = 0.5f, stiffness = 400f), initialScale = 0.4f)) togetherWith Motion.fadeOut using null }
                ) { at ->
                    Box(Modifier.size(28.dp), contentAlignment = Alignment.Center) {
                        when (at) {
                            1 -> CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.5.dp)
                            2 -> Icon(Icons.Filled.CheckCircle, null, Modifier.size(28.dp), tint = Color(0xFF2FB457))
                            else -> Icon(Icons.Outlined.Tv, null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                Spacer(Modifier.width(10.dp))
                Crossfade(paired != null, animationSpec = Motion.change(), label = "raspberry title") { on ->
                    Text(if (on) "Raspberry je pripojené" else "Sťahovať filmy na Raspberry",
                        color = MaterialTheme.colorScheme.onBackground, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                }
            }
            val words = when {
                    waiting != null -> "Pripájam…"
                    said != null -> said!!
                    paired == null -> "Filmy z Prehraj.to sa stiahnu doma na disk a pozriete si ich na televízore. Na televízore otvorte Nastavenia → Pridať telefón na sťahovanie a naskenujte kód."
                    problem != null -> problem
                    else -> (disk?.let { filmsCount(it) + ". " } ?: "") + "Mimo domu musí byť zapnutý Tailscale."
                }
            AnimatedContent(words, Modifier.fillMaxWidth().padding(top = 4.dp, end = 8.dp), label = "raspberry words",
                transitionSpec = { Motion.fadeIn togetherWith Motion.fadeOut using SizeTransform { _, _ -> Motion.move() } }) { t ->
                Text(t, Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                if (waiting != null) {
                    TextButton(onClick = { waiting?.cancel(); waiting = null }) { Text("Zrušiť", fontWeight = FontWeight.Bold) }
                } else if (paired == null) TextButton(onClick = ::scan) { Text("Naskenovať kód", fontWeight = FontWeight.Bold) }
                else TextButton(enabled = !leaving, onClick = { ask = true }) { Text("Odpojiť", fontWeight = FontWeight.Bold) }
            }
        }
    }
}
