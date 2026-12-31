package com.ta3.downloader.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ta3.downloader.*
import com.ta3.downloader.R
import com.ta3.downloader.player.Playback
import com.ta3.downloader.player.cardsPage

/** Any channel of YouTube: what it has, and what of it the app downloads by itself. */
@Composable
fun YouTubeChannelPage(page: YtPage, state: UiState, vm: MainViewModel, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val ref = page.ref
    val list = LocalScroll.current.list("ytpage:${page.key}")
    val cards = com.ta3.downloader.player.rememberPageCards(list)
    val actions = youTubeActions(vm, page.found.videos, openChannel = false)
    val rules = state.allYtChannels.filter { it.isOf(ref) }
    val avatar = ref.avatar?.let(::Avatar)
    val bar = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + TOP_BAR
    val nameAt = with(LocalDensity.current) { 72.dp.toPx() }
    val nameShown by remember(list) { derivedStateOf { nameFade(list.firstVisibleItemIndex, list.firstVisibleItemScrollOffset, nameAt) } }
    val chips = rememberPills()
    val under = rememberBackdrop()
    var followMenu by remember { mutableStateOf(false) }
    Box(modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize().seenByGlass(under).cardsPage(cards), state = list, contentPadding = PaddingValues(top = bar + 8.dp, bottom = 24.dp + LocalUnderTabs.current)) {
            item(key = "banner") {
                Box(Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) { ChannelBanner(page.info?.banner, R.drawable.logo_youtube, pending = page.info == null && page.found.error == null) }
            }
            item(key = "head") {
                Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                    PageHeader(avatar, ref.name.ifBlank { "YouTube" }, listOfNotNull(ref.at.ifBlank { null }, page.info?.subscribers).joinToString(" · ").ifBlank { "\u200B" })
                    Spacer(Modifier.height(16.dp))
                    // Odoberané: a tap opens the menu with Zrušiť odber (as on a video's page); not followed, Odoberať is white
                    val followed = state.ytFollowed.any { it.id == ref.id }
                    if (followed) Box(Modifier.fillMaxWidth().height(40.dp).clip(RoundedCornerShape(20.dp)).background(Yt.Glass).clickable { followMenu = true }, contentAlignment = Alignment.Center) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(YtIcons.BellOn, null, tint = Yt.Light, modifier = Modifier.size(20.dp)); Spacer(Modifier.width(8.dp))
                            Text("Odoberané", fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium, color = Yt.Light, maxLines = 1)
                            Icon(YtIcons.Down, null, tint = Yt.Light, modifier = Modifier.padding(start = 6.dp).size(18.dp))
                        }
                        GlassMenu(followMenu, { followMenu = false }, listOf(MenuAction(YtIcons.PersonOff, "Zrušiť odber") { vm.setYtSubscribed(ref, false) }))
                    }
                    else PillButton("Odoberať") { vm.setYtSubscribed(ref, true) }
                    Spacer(Modifier.height(8.dp))
                    if (rules.isEmpty()) PillButton("Sťahovať nové videá", icon = {
                        Icon(YtIcons.Download, null, tint = Color.Black, modifier = Modifier.size(20.dp)); Spacer(Modifier.width(8.dp))
                    }) { vm.editYtRule(ref) }
                    else {
                        Text("Sťahuje sa", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = Yt.Grey, modifier = Modifier.padding(bottom = 8.dp))
                        for (r in rules) Row(
                            Modifier.fillMaxWidth().padding(bottom = 8.dp).clip(RoundedCornerShape(12.dp)).background(Yt.Panel).clickable { vm.editYtRule(r) }.padding(start = 14.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(r.displayName, fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium, color = Yt.Light, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(ruleText(r, state), fontSize = 13.sp, lineHeight = 17.sp, color = Yt.Grey, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                            Icon(Icons.Outlined.Edit, "Upraviť", tint = Yt.Grey, modifier = Modifier.size(20.dp))
                        }
                        Text(
                            "Pridať z kanála ešte niečo iné", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.clip(RoundedCornerShape(18.dp)).clickable { vm.editYtRule(ref) }.padding(vertical = 10.dp)
                        )
                    }
                    if (page.info?.hasStreams == true) PageStripRow(Modifier.padding(top = 12.dp), sides = 0.dp) {
                        YtPart.entries.forEach { p -> Pill(p.label, page.part == p, { vm.showYtPart(p) }, chips) }
                    }
                }
            }
            if (page.found.videos.isEmpty() && page.found.loading) items(3, key = { "ghost:$it" }) { GhostCard() }
            else foundList(
                page.found, cards, actions, state, page.found.query, "YouTube", nothing = "Kanál tu nemá žiadne videá",
                onRetry = { vm.reloadYtPage() }, onMore = { vm.moreYtPage() }
            ) { Playback.playFound(context, it, page.found.videos, state.downloadedFiles) }
        }
        ChannelTopBar(under, ref.name, { nameShown }, onBack = { vm.back() })
    }
}

/** A field of the sheet. */
@Composable
private fun SheetField(label: String, value: String, hint: String, onChange: (String) -> Unit) = Column(Modifier.fillMaxWidth()) {
    Text(label, fontSize = 13.sp, color = Yt.Grey, modifier = Modifier.padding(bottom = 6.dp))
    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Yt.Glass).padding(horizontal = 14.dp, vertical = 12.dp)) {
        BasicTextField(
            value, onChange, singleLine = true, textStyle = MaterialTheme.typography.bodyLarge.copy(color = Yt.Light),
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary), modifier = Modifier.fillMaxWidth(),
            decorationBox = { inner -> if (value.isEmpty()) Text(hint, color = Yt.Grey, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis); inner() }
        )
    }
}

/**
 * What to download of a channel by itself: the whole of it, or only what its filters let through. Under them is what they
 * would let through of what the channel has now, read the same way the downloader does.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun YouTubeRuleSheet(rule: YouTubeChannel, state: UiState, vm: MainViewModel) {
    val isNew = rule.name.isBlank()
    val builtIn = JOJ24_SHOWS.any { it.name == rule.name }
    val on = !isNew && state.ytChannelEnabledMap[rule.name] != false
    var name by remember { mutableStateOf(rule.displayName) }
    var words by remember { mutableStateOf(rule.titleFilter.orEmpty()) }
    var part by remember { mutableStateOf(if (rule.tab == YtPart.STREAMS.tab) YtPart.STREAMS else YtPart.VIDEOS) }
    var whole by remember { mutableStateOf(rule.tab.startsWith("search")) }
    var minutes by remember { mutableIntStateOf(if (isNew) 0 else state.showMinDurationMap[rule.name] ?: 0) }
    val text = words.trim()
    // the ones the app came with search for something a little different from what they let through
    val same = text == rule.titleFilter.orEmpty() && whole == rule.tab.startsWith("search")
    val made = rule.copy(
        displayName = name.trim(), titleFilter = text.ifEmpty { null },
        tab = when {
            whole && text.isNotEmpty() -> if (same) rule.tab else "search?query=" + java.net.URLEncoder.encode(text, "UTF-8")
            else -> part.tab
        }
    )
    // what would come through, of the channel's newest; the list is asked for again only when another one is needed
    var listed by remember { mutableStateOf<Result<List<Episode>>?>(null) }
    LaunchedEffect(made.tab) {
        listed = null
        if (made.tab.startsWith("search")) kotlinx.coroutines.delay(600)
        listed = try { Result.success(YouTubeScraper.fetchEpisodes(made.copy(titleFilter = null))) }
        catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (e: Exception) { Result.failure(e) }
    }
    val through = listed?.getOrNull()?.let { YouTubeScraper.filterByMinDuration(YouTubeScraper.filterByTitle(it, made.titleFilter), minutes * 60) }
    val pills = rememberPills()
    val lengths = rememberPills()

    ModalBottomSheet(
        onDismissRequest = vm::closeYtRule, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = windowGround(Yt.Panel), contentColor = Yt.Light, shape = if (Look.glass) RoundedCornerShape(topStart = 34.dp, topEnd = 34.dp) else androidx.compose.material3.BottomSheetDefaults.ExpandedShape
    ) {
        BlurBehind()
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            Column {
                Text(if (isNew) "Sťahovať z kanála" else "Upraviť sťahovanie", fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text("Nové videá sa stiahnu samy, ako zvuk." + if (on) "" else " Ak teraz nič nové nie je, stiahne sa posledné.", fontSize = 14.sp, lineHeight = 20.sp, color = Yt.Grey, modifier = Modifier.padding(top = 2.dp))
            }
            SheetField("Názov v aplikácii", name, "Názov") { name = it }
            SheetField("Len videá, ktoré majú v názve", words, "Nič = všetky videá") { words = it }
            if (text.isNotEmpty()) Row(Modifier.fillMaxWidth().clickable { whole = !whole }, verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(end = 12.dp)) {
                    Text("Hľadať v celom kanáli", fontSize = 15.sp)
                    Text("Pre kanály, ktoré pridávajú desiatky videí denne", fontSize = 13.sp, lineHeight = 17.sp, color = Yt.Grey)
                }
                Switch(whole, { whole = it })
            }
            if (!(whole && text.isNotEmpty())) Column {
                Text("Odkiaľ", fontSize = 13.sp, color = Yt.Grey, modifier = Modifier.padding(bottom = 6.dp))
                PageStripRow(sides = 0.dp) { YtPart.entries.forEach { p -> Pill(p.label, part == p, { part = p }, pills) } }
            }
            Column {
                Text("Najkratšie video", fontSize = 13.sp, color = Yt.Grey, modifier = Modifier.padding(bottom = 6.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    AppSettings.MIN_DURATION_OPTIONS.forEach { m -> Pill(if (m == 0) "Akékoľvek" else "$m min", minutes == m, { minutes = m }, lengths) }
                }
            }
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Yt.Glass).padding(14.dp).heightIn(min = 84.dp)) {
                val all = listed
                when {
                    all == null -> Text("Pozerám, čo by sa stiahlo…", fontSize = 14.sp, color = Yt.Grey)
                    through == null -> Text("Videá kanála sa nepodarilo načítať. Uložiť sa dá aj tak.", fontSize = 14.sp, lineHeight = 20.sp, color = Yt.Grey)
                    else -> {
                        Text("Vyhovuje ${through.size} z posledných ${all.getOrThrow().size} videí", fontSize = 14.sp, fontWeight = FontWeight.Medium)
                        for (e in through.take(3)) Text(e.title, fontSize = 13.sp, lineHeight = 18.sp, color = Yt.Grey, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
                    }
                }
            }
            if (!state.autoDownloadEnabled) Text("Automatické sťahovanie je vypnuté v Nastaveniach, kým ho nezapnete, nič sa nestiahne.", fontSize = 13.sp, lineHeight = 18.sp, color = Yt.Grey)
            PillButton(if (isNew) "Sťahovať" else if (on) "Uložiť" else "Uložiť a zapnúť", enabled = made.displayName.isNotEmpty()) { vm.saveYtRule(made, minutes) }
            if (on || !isNew && !builtIn) Text(
                if (builtIn) "Prestať sťahovať" else "Odstrániť", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.error,
                modifier = Modifier.align(Alignment.CenterHorizontally).clip(RoundedCornerShape(18.dp)).clickable { vm.stopYtRule(rule) }.padding(horizontal = 16.dp, vertical = 10.dp)
            )
        }
    }
}
