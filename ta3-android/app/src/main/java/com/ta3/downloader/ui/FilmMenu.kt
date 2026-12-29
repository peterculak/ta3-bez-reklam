package com.ta3.downloader.ui

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Tv
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import com.ta3.downloader.AppLogger
import com.ta3.downloader.DownloadEpisodeWorker
import com.ta3.downloader.DownloadManager
import com.ta3.downloader.DownloadStateTracker
import com.ta3.downloader.Episode
import com.ta3.downloader.MainViewModel
import com.ta3.downloader.PiLink
import com.ta3.downloader.PrehrajScraper
import com.ta3.downloader.TmdbApi
import com.ta3.downloader.TmdbItem
import com.ta3.downloader.isCached
import com.ta3.downloader.player.Playback
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What a held Prehraj.to tile can do: a film or series, one of its files or episodes, or a file found in Hľadať. */
internal class FilmChoice(
    val title: String,
    val picture: String?,
    val onPlay: () -> Unit,
    /** Finds its files on Prehraj.to, best first; null for a whole series, which is saved an episode at a time. */
    val pages: (suspend () -> List<String>)?,
    /** What it is saved under in the phone; null: under the page of its best file. */
    val id: String? = null,
    val item: TmdbItem? = null,
    val season: Int? = null,
    val episode: Int? = null,
    /** Opens its page; null when that is where the tile is, or it has none. */
    val onPage: (() -> Unit)? = null,
)

/** The menu of a held Prehraj.to tile; [FilmMenuHost] shows it over the page. */
internal object FilmMenu {
    var asked by mutableStateOf<FilmChoice?>(null)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** A poster. */
    fun of(item: TmdbItem, vm: MainViewModel) {
        asked = FilmChoice(
            item.title, item.heroUrl, onPlay = { vm.openBrowseItem(item, play = true) },
            pages = if (item.isTv) null else ({ filmPages(item) }), item = item, onPage = { vm.openBrowseItem(item) }
        )
    }

    /** The files of [item], found as its page finds them. */
    private suspend fun filmPages(item: TmdbItem): List<String> = coroutineScope {
        suspend fun <T> maybe(ask: suspend () -> T): T? = try { ask() } catch (e: CancellationException) { throw e } catch (e: Exception) { null }
        val czech = async { maybe { TmdbApi.czechTitle(item.mediaType, item.id) } }
        val minutes = async { maybe { TmdbApi.details(item.mediaType, item.id) }?.runtimeMinutes ?: 0 }
        val names = listOf(czech.await().orEmpty(), item.title, item.originalTitle).map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        PrehrajScraper.findFilm(names, item.year, minutes.await()).map { it.pageUrl }
    }

    /** Saves it in the phone, by the way the player's download button does. */
    fun toPhone(app: Context, c: FilmChoice) {
        val find = c.pages ?: return
        toast(app, "Hľadám súbor: ${c.title}")
        scope.launch {
            var shown: String? = null
            try {
                // known by its id already: the ring shows at once
                fun episode(url: String) = Episode(title = c.title, date = "", url = url, showName = "prehraj", thumbnailUrl = c.picture)
                suspend fun there(url: String) = DownloadStateTracker.isRunning(url) ||
                    withContext(Dispatchers.IO) { DownloadManager(app).loadRegistry() }.any { it.episodeUrl == url && !it.isCached() }
                if (c.id != null) {
                    if (there(c.id)) { toast(app, "V telefóne už je, alebo sa práve sťahuje"); return@launch }
                    DownloadStateTracker.addDownload(episode(c.id), "manual"); shown = c.id
                }
                val pages = find()
                val id = c.id ?: pages.firstOrNull() ?: run { toast(app, "Na Prehraj.to sme nenašli žiadny súbor"); return@launch }
                if (shown == null) {
                    if (there(id)) { toast(app, "V telefóne už je, alebo sa práve sťahuje"); return@launch }
                    DownloadStateTracker.addDownload(episode(id), "manual"); shown = id
                }
                val stream = withContext(Dispatchers.IO) { PrehrajScraper.resolveFirst(pages) }
                // not if it was cancelled meanwhile
                if (DownloadStateTracker.activeDownloads.value.containsKey(id)) {
                    DownloadEpisodeWorker.enqueue(app, episode(id), stream)
                    toast(app, "Sťahuje sa do telefónu: ${c.title}")
                }
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                AppLogger.e("FilmMenu", "Not saved: ${c.title}: ${e.message}")
                shown?.let(DownloadStateTracker::removeDownload)
                toast(app, PrehrajScraper.reasonOf(e) ?: "Súbor sa nepodarilo nájsť")
            }
        }
    }
}

private fun toast(app: Context, text: String) = Toast.makeText(app, text, Toast.LENGTH_SHORT).show()

/** Shows [FilmMenu]. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
internal fun FilmMenuHost() {
    val c = FilmMenu.asked ?: return
    val context = LocalContext.current
    val app = context.applicationContext
    val haptics = LocalHapticFeedback.current
    val pi = remember(c) { PiChoice.paired(context) }
    val disk by PiLink.disk.collectAsState()
    var problem by remember(c) { mutableStateOf<String?>(null) }
    LaunchedEffect(c) {
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        if (pi && c.pages != null) try { PiLink.refresh(context) } catch (e: PiLink.PiException) { problem = e.message }
    }
    val close = { FilmMenu.asked = null }
    YtSheet(close) {
        SheetTitle(c.title)
        SheetRow(YtIcons.Play, "Prehrať", null) { close(); c.onPlay() }
        if (c.pages != null) {
            SheetRow(YtIcons.Download, "Stiahnuť do telefónu", null) { close(); FilmMenu.toPhone(app, c) }
            if (pi) {
                val there = disk?.films?.firstOrNull { f ->
                    if (c.item != null) f.item?.id == c.item.id && f.item.mediaType == c.item.mediaType && f.season == c.season && f.episode == c.episode
                    else f.pageUrl == c.id
                }
                SheetRow(Icons.Outlined.Tv, "Stiahnuť na Raspberry", problem ?: there?.let(::filmText) ?: diskText(disk)) {
                    close()
                    val activity = context.activity()
                    if (activity != null) PiChoice.send(app, PiChoice.Ask(activity, c.title, c.item, c.season, c.episode,
                        pages = { c.pages.invoke().firstOrNull() ?: throw PrehrajScraper.Explained("Na Prehraj.to sme nenašli žiadny súbor") }, onPhone = {}))
                }
            }
        }
        if (c.onPage != null) {
            if (c.item?.isTv == true) SheetRow(Icons.Outlined.VideoLibrary, "Epizódy", "Epizódu stiahnete jej podržaním") { close(); c.onPage.invoke() }
            else SheetRow(Icons.Outlined.Info, "O filme", null) { close(); c.onPage.invoke() }
        }
        Spacer(Modifier.height(16.dp))
    }
}
