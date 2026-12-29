package com.ta3.downloader.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ta3.downloader.*
import kotlinx.coroutines.launch

/** Opens "Uvoľniť miesto", on a channel or with none picked; provided by the app, used by Stiahnuté and Nastavenia. */
val LocalOpenFreeSpace = staticCompositionLocalOf<(String?) -> Unit> { {} }

/** "N videí", with the Slovak plural. */
internal fun videoCount(n: Int) = "$n " + when (n) { 1 -> "video"; in 2..4 -> "videá"; else -> "videí" }

/** More than this is warned about in red: it is a lot of what the phone has. */
internal const val BIG_COUNT = 30
internal const val BIG_BYTES = 5L * 1_073_741_824

private enum class Choice { D3, D2, TODAY, CHANNEL }

/** The sheet that clears automatic videos when the phone runs short of space; sound files and downloads by hand stay. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FreeSpaceSheet(state: UiState, vm: MainViewModel) {
    val scope = rememberCoroutineScope()
    val files = state.downloadedFiles
    val keepYoutube = state.keepYoutubeDownloads
    val channelOf = { f: DownloadedFile -> channelLabel(f).substringBefore(" • ") }
    var choice by remember { mutableStateOf(if (state.freeSpaceChannel != null) Choice.CHANNEL else Choice.D3) }
    var channel by remember { mutableStateOf(state.freeSpaceChannel) }
    var free by remember { mutableStateOf(vm.freeBytes()) }
    val now = remember(files) { System.currentTimeMillis() }
    fun rule(c: Choice, ch: String?): FreeRule? = when (c) {
        Choice.D3 -> FreeRule.OlderThan(3)
        Choice.D2 -> FreeRule.OlderThan(2)
        Choice.TODAY -> FreeRule.BeforeToday
        Choice.CHANNEL -> ch?.let { FreeRule.Channel(it) }
    }
    fun planOf(r: FreeRule?) = r?.let { FreeSpace.plan(files, it, now, keepYoutube, channelOf) }
    // channels with a video to clear, largest first
    val channels = remember(files) {
        files.filter { FreeSpace.isVideo(it) && isAutomatic(it.source) }.groupBy(channelOf)
            .map { (c, fs) -> c to fs.sumOf { it.fileSizeBytes } }.sortedByDescending { it.second }
    }
    val plan = planOf(rule(choice, channel))
    val big = plan != null && (plan.remove.size > BIG_COUNT || plan.removeBytes > BIG_BYTES)

    ModalBottomSheet(
        onDismissRequest = vm::closeFreeSpace, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = windowGround(Yt.Panel), contentColor = Yt.Light, shape = if (Look.glass) RoundedCornerShape(topStart = 34.dp, topEnd = 34.dp) else androidx.compose.material3.BottomSheetDefaults.ExpandedShape
    ) {
        BlurBehind()
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).navigationBarsPadding().padding(bottom = 12.dp)) {
          Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Column {
                Text("Uvoľniť miesto", fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text(
                    (free?.let { "Voľné: ${formatFileSize(it)} · " } ?: "") + "zvukové súbory ostanú",
                    fontSize = 14.sp, lineHeight = 20.sp, color = Yt.Grey, modifier = Modifier.padding(top = 2.dp)
                )
            }
            Column(Modifier.clip(RoundedCornerShape(12.dp)).background(Yt.Glass)) {
                listOf(Choice.D3 to "Staršie ako 3 dni", Choice.D2 to "Staršie ako 2 dni", Choice.TODAY to "Všetko okrem dneška", Choice.CHANNEL to "Celý kanál").forEach { (c, label) ->
                    val p = if (c == Choice.CHANNEL) null else planOf(rule(c, null))
                    Row(
                        Modifier.fillMaxWidth().clickable { choice = c }.padding(horizontal = 12.dp, vertical = 4.dp).heightIn(min = 48.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(choice == c, { choice = c })
                        Column(Modifier.weight(1f)) {
                            Text(label, fontSize = 15.sp)
                            if (p != null) Text(if (p.remove.isEmpty()) "Nič na odstránenie" else "${videoCount(p.remove.size)} · ${formatFileSize(p.removeBytes)}", fontSize = 13.sp, color = Yt.Grey)
                        }
                    }
                }
            }
            if (choice == Choice.CHANNEL) Column(Modifier.clip(RoundedCornerShape(12.dp)).background(Yt.Glass)) {
                if (channels.isEmpty()) Text("Žiadny kanál nemá videá na odstránenie", fontSize = 14.sp, color = Yt.Grey, modifier = Modifier.padding(14.dp))
                channels.forEach { (c, bytes) ->
                    val n = files.count { channelOf(it) == c && FreeSpace.isVideo(it) && isAutomatic(it.source) }
                    Row(Modifier.fillMaxWidth().clickable { channel = c }.padding(horizontal = 12.dp, vertical = 2.dp).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(channel == c, { channel = c })
                        Text(c, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        Text("${videoCount(n)} · ${formatFileSize(bytes)}", fontSize = 13.sp, color = Yt.Grey, modifier = Modifier.padding(start = 8.dp))
                    }
                }
            }
          }
          Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Yt.Glass).padding(14.dp).heightIn(min = 64.dp)) {
                if (plan == null) Text("Vyberte kanál", fontSize = 14.sp, color = Yt.Grey) else {
                    Text(
                        if (plan.remove.isEmpty()) "Nič sa neodstráni" else "Odstráni sa ${videoCount(plan.remove.size)} · ${formatFileSize(plan.removeBytes)}",
                        fontSize = 15.sp, fontWeight = FontWeight.Medium, color = if (big) MaterialTheme.colorScheme.error else Yt.Light
                    )
                    val kept = listOfNotNull(
                        plan.keptSoundBytes.takeIf { it > 0 }?.let { "${formatFileSize(it)} zvuk" },
                        plan.keptOtherBytes.takeIf { it > 0 }?.let { "${formatFileSize(it)} videí stiahnutých ručne alebo ponechaných" }
                    )
                    if (kept.isNotEmpty()) Text("Ponechá sa: " + kept.joinToString(", "), fontSize = 13.sp, lineHeight = 18.sp, color = Yt.Grey, modifier = Modifier.padding(top = 4.dp))
                }
            }
            PillButton(
                if (plan == null || plan.remove.isEmpty()) "Odstrániť" else "Odstrániť ${videoCount(plan.remove.size)}",
                enabled = plan != null && plan.remove.isNotEmpty()
            ) {
                val urls = plan!!.remove.map { it.episodeUrl }.toSet()
                scope.launch { vm.freeSpace(urls); free = vm.freeBytes(); vm.closeFreeSpace() }
            }
        }
      }
    }
}
