package com.ta3.downloader.ui

import com.ta3.downloader.isCached
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ta3.downloader.*
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState
import androidx.compose.foundation.interaction.MutableInteractionSource

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsTab(
    state: UiState,
    onIntervalChange: (Int) -> Unit,
    onAutoDownloadToggle: (Boolean) -> Unit,
    onAutoDeleteToggle: (Boolean) -> Unit,
    onAutoDeleteDaysChange: (Int) -> Unit,
    onAutoDeleteVideoDaysChange: (Int) -> Unit,
    onAutoVideoToggle: (Boolean) -> Unit,
    onVideoOnMobileToggle: (Boolean) -> Unit,
    onKeepYouTubeToggle: (Boolean) -> Unit,
    onMinVideoDurationChange: (String, Int) -> Unit,
    onManualCleanup: () -> Unit,
    onWifiOnlyToggle: (Boolean) -> Unit,
    onShowToggle: (String, Boolean) -> Unit,
    onYtChannelToggle: (String, Boolean) -> Unit,
    onPrehrajEmailChange: (String) -> Unit,
    onPrehrajPasswordChange: (String) -> Unit,
    onPrehrajLogin: () -> Unit,
    onAddCustomChannel: (String, String) -> Unit,
    onEditCustomChannel: (String, String, String) -> Unit,
    onRemoveCustomChannel: (String) -> Unit,
    onCustomChannelUrlChange: (String) -> Unit,
    onCustomChannelNameChange: (String) -> Unit,
    onMoveShow: (ShowChannel, Int, Int) -> Unit,
    onMoveYtChannel: (Int, Int) -> Unit,
    onMoveSection: (Int, Int) -> Unit,
    onToggleSection: (String) -> Unit,
    onToggleItem: (String) -> Unit,
    onToggleLogging: (Boolean) -> Unit,
    onClearLogs: () -> Unit,
    modifier: Modifier = Modifier,
    /** How much of it a header covers. */
    top: androidx.compose.ui.unit.Dp = 0.dp
) {
    var showEditDialog by remember { mutableStateOf<YouTubeChannel?>(null) }
    
    val list = remember(state) {
        val items = mutableListOf<SettingsRow>()
        items.add(SettingsRow.Static("app_update"))
        items.add(SettingsRow.Static("look"))
        items.add(SettingsRow.Static("home_sections"))
        items.add(SettingsRow.Static("system_settings"))
        items.add(SettingsRow.Static("live_progress"))
        items.add(SettingsRow.Static("online_video"))
        items.add(SettingsRow.Static("cut"))
        items.add(SettingsRow.Static("raspberry"))
        items.add(SettingsRow.Static("lan_share"))
        items.add(SettingsRow.Static("storage_access"))
        items.add(SettingsRow.Static("storage_settings"))
        state.sectionOrder.forEach { sectionId ->
            when (sectionId) {
                "prehraj" -> {
                    items.add(SettingsRow.SectionHeader("prehraj", "PREHRAJ", state.expandedSections.contains("prehraj")))
                    if (state.expandedSections.contains("prehraj")) {
                        items.add(SettingsRow.PrehrajSettingsItem(state.expandedSections.contains("prehraj")))
                    }
                }
                "yt" -> {
                    items.add(SettingsRow.SectionHeader("yt", "YOUTUBE", state.expandedSections.contains("yt")))
                    if (state.expandedSections.contains("yt")) {
                        state.allYtChannels.filter { !Joj24Scraper.handles(it) }
                            .forEach { items.add(SettingsRow.YtChannelItem(it, state.expandedItems.contains("yt_${it.name}"))) }
                    }
                    // JOJ24 has its own top tab, so it gets its own section too (not reorderable, always after YouTube)
                    items.add(SettingsRow.SectionHeader("joj24", "JOJ24", state.expandedSections.contains("joj24")))
                    if (state.expandedSections.contains("joj24")) {
                        state.allYtChannels.filter { Joj24Scraper.handles(it) }
                            .forEach { items.add(SettingsRow.YtChannelItem(it, state.expandedItems.contains("yt_${it.name}"))) }
                    }
                    // JOJ archív's shows subscribed to with the bell
                    com.ta3.downloader.JojChannel.autoShows.takeIf { it.isNotEmpty() }?.let { shows ->
                        val expanded = "joj" in state.expandedSections
                        items.add(SettingsRow.SectionHeader("joj", "JOJ", expanded))
                        if (expanded) shows.forEach { items.add(SettingsRow.ShowItem(com.ta3.downloader.JojChannel, it, "joj_${it.name}" in state.expandedItems)) }
                    }
                }
                "stvr" -> {
                    // STVR's channels are feed-backed like Markíza's; only the shows picked before still download by themselves
                    val expanded = "stvr" in state.expandedSections
                    items.add(SettingsRow.SectionHeader("stvr", "STVR", expanded))
                    if (expanded) {
                        com.ta3.downloader.STVR_CHANNELS.flatMap { ch -> ch.autoShows.map { ch to it } }.forEach { (ch, show) ->
                            items.add(SettingsRow.ShowItem(ch, show, "${ch.key}_${show.name}" in state.expandedItems))
                        }
                    }
                }
                "markiza" -> {
                    // Markíza's channels are feed-backed like STVR's; only the shows subscribed to with the bell download by themselves
                    val expanded = "markiza" in state.expandedSections
                    items.add(SettingsRow.SectionHeader("markiza", "Markíza", expanded))
                    if (expanded) {
                        com.ta3.downloader.MARKIZA_CHANNELS.flatMap { ch -> ch.autoShows.map { ch to it } }.forEach { (ch, show) ->
                            items.add(SettingsRow.ShowItem(ch, show, "${ch.key}_${show.name}" in state.expandedItems))
                        }
                    }
                }
                else -> SHOW_CHANNELS.find { it.key == sectionId }?.let { ch ->
                    val expanded = ch.key in state.expandedSections
                    items.add(SettingsRow.SectionHeader(ch.key, ch.label, expanded))
                    if (expanded) state.shows[ch.tab].orEmpty().forEach { items.add(SettingsRow.ShowItem(ch, it, "${ch.key}_${it.name}" in state.expandedItems)) }
                }
            }
        }

        items.add(SettingsRow.Static("add_yt"))
        items.add(SettingsRow.Static("debug_settings"))
        items.add(SettingsRow.Static("info_box"))
        items
    }

    val lazyListState = LocalScroll.current.list("settings")
    val shown = LocalScreenShown.current
    val reveal = if (com.ta3.downloader.player.OnlineVideo.reveal) "online_video" else if (HomeSections.reveal) "home_sections" else if (LiveProgressSettings.reveal) "live_progress" else if (LookNews.reveal) "look" else null
    LaunchedEffect(reveal) {
        if (reveal == null) return@LaunchedEffect
        val at = list.indexOfFirst { it.rowKey == reveal }
        // on its way in, the page comes with it in place already
        if (shown) lazyListState.animateScrollToItem(at) else lazyListState.requestScrollToItem(at)
    }
    val reorderableState = rememberReorderableLazyListState(lazyListState) { from, to ->
        val fromItem = list.getOrNull(from.index)
        val toItem = list.getOrNull(to.index)
        if (fromItem == null || toItem == null) return@rememberReorderableLazyListState

        // Only allow reordering within the same type
        if (fromItem::class != toItem::class) return@rememberReorderableLazyListState

        when (fromItem) {
            is SettingsRow.SectionHeader -> {
                // Find actual indices in the sectionOrder list
                val fromIdx = state.sectionOrder.indexOf(fromItem.sectionId)
                val toIdx = state.sectionOrder.indexOf((toItem as SettingsRow.SectionHeader).sectionId)
                if (fromIdx >= 0 && toIdx >= 0) onMoveSection(fromIdx, toIdx)
            }

            is SettingsRow.ShowItem -> {
                val to = toItem as SettingsRow.ShowItem
                val shows = state.shows[fromItem.channel.tab].orEmpty()
                if (to.channel == fromItem.channel) onMoveShow(fromItem.channel, shows.indexOf(fromItem.show), shows.indexOf(to.show))
            }
            is SettingsRow.YtChannelItem -> {
                val fromIdx = state.allYtChannels.indexOf(fromItem.channel)
                val toIdx = state.allYtChannels.indexOf((toItem as SettingsRow.YtChannelItem).channel)
                if (fromIdx >= 0 && toIdx >= 0) onMoveYtChannel(fromIdx, toIdx)
            }
            else -> {}
        }
    }

    LazyColumn(
        state = lazyListState,
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = top + 12.dp, bottom = 12.dp + LocalUnderTabs.current),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items(list, key = { it.rowKey }) { row ->
            ReorderableItem(reorderableState, key = row.rowKey) { isDragging ->
                val elevation by animateDpAsState(if (isDragging) 8.dp else 0.dp)
                val shape = RoundedCornerShape(12.dp)
                val modifierBase = Modifier
                    .fillMaxWidth()
                    .shadow(elevation, shape, clip = false)
                    .clip(shape)
                    .background(MaterialTheme.colorScheme.surface)

                when (row) {
                    is SettingsRow.Static -> {
                        Box(modifier = modifierBase) {
                            RenderStaticSection(
                                id = row.id,
                                state = state,
                                onAutoDownloadToggle = onAutoDownloadToggle,
                                onWifiOnlyToggle = onWifiOnlyToggle,
                                onIntervalChange = onIntervalChange,
                                onAutoDeleteToggle = onAutoDeleteToggle,
                                onAutoDeleteDaysChange = onAutoDeleteDaysChange,
                                onAutoDeleteVideoDaysChange = onAutoDeleteVideoDaysChange,
                                onAutoVideoToggle = onAutoVideoToggle,
                                onVideoOnMobileToggle = onVideoOnMobileToggle,
                                onKeepYouTubeToggle = onKeepYouTubeToggle,
                                onManualCleanup = onManualCleanup,
                                onCustomChannelUrlChange = onCustomChannelUrlChange,
                                onCustomChannelNameChange = onCustomChannelNameChange,
                                onAddCustomChannel = onAddCustomChannel,
                                onPrehrajEmailChange = onPrehrajEmailChange,
                                onPrehrajPasswordChange = onPrehrajPasswordChange,
                                onPrehrajLogin = onPrehrajLogin,
                                onToggleLogging = onToggleLogging,
                                onClearLogs = onClearLogs
                            )
                        }
                    }
                    is SettingsRow.SectionHeader -> {
                        Box(modifier = modifierBase) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onToggleSection(row.sectionId) }
                                    .padding(vertical = 12.dp, horizontal = 16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = Icons.Default.DragHandle,
                                        contentDescription = "Drag",
                                        modifier = Modifier.draggableHandle().padding(end = 12.dp),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = row.title.uppercase(),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        letterSpacing = 1.sp
                                    )
                                }
                                Icon(
                                    imageVector = if (row.isExpanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                    is SettingsRow.PrehrajSettingsItem -> {
                        Box(modifier = modifierBase) {
                            RenderStaticSection(
                                id = "prehraj_settings",
                                state = state,
                                onAutoDownloadToggle = onAutoDownloadToggle,
                                onWifiOnlyToggle = onWifiOnlyToggle,
                                onIntervalChange = onIntervalChange,
                                onAutoDeleteToggle = onAutoDeleteToggle,
                                onAutoDeleteDaysChange = onAutoDeleteDaysChange,
                                onAutoDeleteVideoDaysChange = onAutoDeleteVideoDaysChange,
                                onAutoVideoToggle = onAutoVideoToggle,
                                onVideoOnMobileToggle = onVideoOnMobileToggle,
                                onKeepYouTubeToggle = onKeepYouTubeToggle,
                                onManualCleanup = onManualCleanup,
                                onCustomChannelUrlChange = onCustomChannelUrlChange,
                                onCustomChannelNameChange = onCustomChannelNameChange,
                                onAddCustomChannel = onAddCustomChannel,
                                onPrehrajEmailChange = onPrehrajEmailChange,
                                onPrehrajPasswordChange = onPrehrajPasswordChange,
                                onPrehrajLogin = onPrehrajLogin,
                                onToggleLogging = onToggleLogging,
                                onClearLogs = onClearLogs
                            )
                        }
                    }
                    is SettingsRow.ShowItem -> {
                        Box(modifier = modifierBase) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onToggleItem(row.rowKey) }
                                    .padding(horizontal = 16.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(row.show.displayName, color = MaterialTheme.colorScheme.onBackground, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                                    if (row.isExpanded) {
                                        Text(row.show.url, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (row.isExpanded) {
                                        Switch(
                                            checked = state.showEnabledMap[row.show.name] ?: true,
                                            onCheckedChange = { onShowToggle(row.show.name, it) },
                                            enabled = state.autoDownloadEnabled,
                                            colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = MaterialTheme.colorScheme.primary)
                                        )
                                    } else {
                                        Icon(
                                            imageVector = Icons.Default.DragHandle,
                                            contentDescription = "Drag",
                                            modifier = Modifier.draggableHandle(),
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                    is SettingsRow.YtChannelItem -> {
                        Box(modifier = modifierBase) {
                            Column(modifier = Modifier.fillMaxWidth().clickable { onToggleItem(row.rowKey) }.padding(horizontal = 16.dp, vertical = 10.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(row.channel.displayName, color = MaterialTheme.colorScheme.onBackground, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                                        if (row.isExpanded) {
                                            Text(row.channel.channelUrl, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        if (row.isExpanded) {
                                            Switch(
                                                checked = state.ytChannelEnabledMap[row.channel.name] ?: true,
                                                onCheckedChange = { onYtChannelToggle(row.channel.name, it) },
                                                enabled = state.autoDownloadEnabled,
                                                colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = MaterialTheme.colorScheme.primary)
                                            )
                                            if (JOJ24_SHOWS.none { it.name == row.channel.name }) {
                                                IconButton(onClick = { showEditDialog = row.channel }) {
                                                    Icon(Icons.Default.Edit, contentDescription = "Edit channel", tint = MaterialTheme.colorScheme.primary)
                                                }
                                                IconButton(onClick = { onRemoveCustomChannel(row.channel.name) }) {
                                                    Icon(Icons.Default.Delete, contentDescription = "Delete channel", tint = MaterialTheme.colorScheme.error)
                                                }
                                            }
                                        } else {
                                            Icon(
                                                imageVector = Icons.Default.DragHandle,
                                                contentDescription = "Drag",
                                                modifier = Modifier.draggableHandle(),
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                                if (row.isExpanded) {
                                    Spacer(Modifier.height(8.dp))
                                    Text("Minimálna dĺžka videa", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
                                    Spacer(Modifier.height(8.dp))
                                    @OptIn(ExperimentalLayoutApi::class)
                                    FlowRow(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        AppSettings.MIN_DURATION_OPTIONS.forEach { minutes ->
                                            val selected = minutes == (state.showMinDurationMap[row.channel.name] ?: 0)
                                            FilterChip(
                                                selected = selected,
                                                enabled = state.autoDownloadEnabled && (state.ytChannelEnabledMap[row.channel.name] ?: true),
                                                onClick = { onMinVideoDurationChange(row.channel.name, minutes) },
                                                label = {
                                                    Text(
                                                        if (minutes == 0) "Všetky" else "$minutes min",
                                                        fontSize = 13.sp,
                                                        fontWeight = FontWeight.Bold
                                                    )
                                                },
                                                colors = FilterChipDefaults.filterChipColors(
                                                    selectedContainerColor = MaterialTheme.colorScheme.primary,
                                                    selectedLabelColor = Color.White
                                                )
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showEditDialog != null) {
        val channelToEdit = showEditDialog!!
        var editUrl by remember(channelToEdit) { mutableStateOf(channelToEdit.channelUrl) }
        var editName by remember(channelToEdit) { mutableStateOf(channelToEdit.displayName) }

        AppAlert(
            onDismissRequest = { showEditDialog = null },
            title = { Text("Upraviť kanál") },
            text = {
                Column {
                    OutlinedTextField(
                        value = editUrl,
                        onValueChange = { editUrl = it },
                        label = { Text("URL kanálu") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = editName,
                        onValueChange = { editName = it },
                        label = { Text("Zobrazovaný názov") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onEditCustomChannel(channelToEdit.name, editUrl, editName)
                        showEditDialog = null
                    },
                    enabled = editUrl.isNotBlank() && editName.isNotBlank()
                ) { Text("Uložiť") }
            },
            dismissButton = {
                TextButton(onClick = { showEditDialog = null }) { Text("Zrušiť") }
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RenderStaticSection(
    id: String,
    state: UiState,
    onAutoDownloadToggle: (Boolean) -> Unit,
    onWifiOnlyToggle: (Boolean) -> Unit,
    onIntervalChange: (Int) -> Unit,
    onAutoDeleteToggle: (Boolean) -> Unit,
    onAutoDeleteDaysChange: (Int) -> Unit,
    onAutoDeleteVideoDaysChange: (Int) -> Unit,
    onAutoVideoToggle: (Boolean) -> Unit,
    onVideoOnMobileToggle: (Boolean) -> Unit,
    onKeepYouTubeToggle: (Boolean) -> Unit,
    onManualCleanup: () -> Unit,
    onCustomChannelUrlChange: (String) -> Unit,
    onCustomChannelNameChange: (String) -> Unit,
    onAddCustomChannel: (String, String) -> Unit,
    onPrehrajEmailChange: (String) -> Unit,
    onPrehrajPasswordChange: (String) -> Unit,
    onPrehrajLogin: () -> Unit,
    onToggleLogging: (Boolean) -> Unit,
    onClearLogs: () -> Unit
) {
    when (id) {
        "system_settings" -> {
            Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column {
                    Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Automatické sťahovanie", color = MaterialTheme.colorScheme.onBackground, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                            Text("Automaticky sťahovať nové epizódy na pozadí", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
                        }
                        Switch(checked = state.autoDownloadEnabled, onCheckedChange = onAutoDownloadToggle)
                    }
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))
                    Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Iba cez Wi-Fi", color = MaterialTheme.colorScheme.onBackground, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                            Text(if (state.wifiOnlyDownload) "Sťahovať iba pri pripojení na Wi-Fi" else "Sťahovať cez Wi-Fi aj mobilné dáta", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
                        }
                        Switch(checked = state.wifiOnlyDownload, onCheckedChange = onWifiOnlyToggle, enabled = state.autoDownloadEnabled)
                    }
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))
                    Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Sťahovať s videom", color = MaterialTheme.colorScheme.onBackground, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                            val mobileToo = state.autoDownloadEnabled && state.autoDownloadVideo && !state.wifiOnlyDownload && state.videoOnMobile
                            Text(
                                when {
                                    !state.autoDownloadVideo -> "Ukladá sa len zvuk"
                                    mobileToo -> "Cez Wi-Fi aj mobilné dáta. Keď je voľných menej ako 10 GB, uloží sa len zvuk."
                                    else -> "Iba cez Wi-Fi. Keď je voľných menej ako 10 GB, uloží sa len zvuk."
                                },
                                color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp
                            )
                        }
                        Switch(checked = state.autoDownloadVideo, onCheckedChange = onAutoVideoToggle, enabled = state.autoDownloadEnabled)
                    }
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))
                    Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Video aj cez mobilné dáta", color = MaterialTheme.colorScheme.onBackground, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                            Text("Pre neobmedzené dáta. V roamingu sa ukladá len zvuk.", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
                        }
                        Switch(
                            checked = state.videoOnMobile, onCheckedChange = onVideoOnMobileToggle,
                            enabled = state.autoDownloadEnabled && state.autoDownloadVideo && !state.wifiOnlyDownload
                        )
                    }
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))
                    run {
                        val settings = AppSettings(androidx.compose.ui.platform.LocalContext.current)
                        var scrollOn by remember { mutableStateOf(settings.scrollDownload) }
                        Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Stiahnuť, čo pozerám", color = MaterialTheme.colorScheme.onBackground, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                                Text("Epizóda, ktorú pozeráte 30 sekúnd, sa stiahne s videom. Iba cez Wi-Fi, najviac $SCROLL_PER_DAY za deň.", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
                            }
                            Switch(checked = scrollOn, onCheckedChange = { scrollOn = it; settings.scrollDownload = it })
                        }
                    }
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))
                    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                        Text("Kontrolovať každých N hodín", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
                        Spacer(Modifier.height(10.dp))
                        @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
                        androidx.compose.foundation.layout.FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            AppSettings.INTERVAL_OPTIONS.forEach { hours ->
                                FilterChip(
                                    selected = hours == state.syncIntervalHours,
                                    enabled = state.autoDownloadEnabled,
                                    onClick = { onIntervalChange(hours) },
                                    label = { Text("${hours}h", fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false) }
                                )
                            }
                        }
                    }
                }
            }
        }
        "app_update" -> UpdateCard()
        "home_sections" -> HomeSections.SettingsCard(channelsOf(state))
        "online_video" -> com.ta3.downloader.player.OnlineVideo.SettingsCard()
        "look" -> LookCard()
        "live_progress" -> LiveProgressSettings.SettingsCard()
        "cut" -> CutCard()
        "raspberry" -> RaspberryCard()
        "lan_share" -> LanShareCard()
        "storage_access" -> StorageAccessCard()
        "storage_settings" -> {
            Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column {
                    val kept = state.downloadedFiles.filter { !it.isCached() }
                    val cachedFiles = state.downloadedFiles.filter { it.isCached() }
                    val totalVideos = kept.size
                    val totalSize = formatFileSize(kept.sumOf { it.fileSizeBytes })
                    
                    Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Úložisko", color = MaterialTheme.colorScheme.onBackground, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                            Spacer(Modifier.height(4.dp))
                            Text("$totalVideos stiahnutých epizód ($totalSize)", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
                            if (cachedFiles.isNotEmpty()) Text("Predstiahnuté: ${cachedFiles.size} (${formatFileSize(cachedFiles.sumOf { it.fileSizeBytes })})", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
                            val free = remember(state.downloadedFiles) { com.ta3.downloader.FreeSpace.freeBytes() }
                            if (free != null) Text("Voľné na telefóne: ${formatFileSize(free)}", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
                        }
                    }
                    StorageByChannel(state.downloadedFiles)
                    val openFreeSpace = LocalOpenFreeSpace.current
                    OutlinedButton(onClick = { openFreeSpace(null) }, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp), shape = RoundedCornerShape(10.dp)) {
                        Text("Uvoľniť miesto", fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.height(12.dp))
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))
                    Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Automatické vymazávanie starých epizód", color = MaterialTheme.colorScheme.onBackground, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                        }
                        Switch(checked = state.autoDeleteEnabled, onCheckedChange = onAutoDeleteToggle)
                    }
                    if (state.autoDeleteEnabled) {
                        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                            KeepDays("Zvuk", state.autoDeleteDays, onAutoDeleteDaysChange)
                            Spacer(Modifier.height(8.dp))
                            KeepDays("Video", state.autoDeleteVideoDays, onAutoDeleteVideoDaysChange)
                            Spacer(Modifier.height(8.dp))
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Ponechať YouTube stiahnutia", color = MaterialTheme.colorScheme.onBackground, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                    Text("Vypnuté: maže sa všetko staršie okrem epizód stiahnutých ručne (označené ✋).", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
                                }
                                Switch(checked = state.keepYoutubeDownloads, onCheckedChange = onKeepYouTubeToggle)
                            }
                            Spacer(Modifier.height(12.dp))
                            OutlinedButton(onClick = onManualCleanup, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(10.dp)) {
                                Icon(Icons.Outlined.Delete, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Spustiť vymazanie hneď", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }
        "add_yt" -> {
            Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("Pridať vlastný YouTube kanál", fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(value = state.customChannelUrlInput, onValueChange = onCustomChannelUrlChange, label = { Text("URL kanálu") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(value = state.customChannelNameInput, onValueChange = onCustomChannelNameChange, label = { Text("Zobrazovaný názov") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                    Spacer(Modifier.height(12.dp))
                    Button(onClick = { onAddCustomChannel(state.customChannelUrlInput, state.customChannelNameInput) }, enabled = state.customChannelUrlInput.isNotBlank() && state.customChannelNameInput.isNotBlank(), modifier = Modifier.fillMaxWidth()) {
                        Text("Pridať kanál")
                    }
                }
            }
        }
        "prehraj_settings" -> {
            Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(modifier = Modifier.padding(16.dp)) {
                    OutlinedTextField(value = state.prehrajEmail, onValueChange = onPrehrajEmailChange, label = { Text("E-mail") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(value = state.prehrajPassword, onValueChange = onPrehrajPasswordChange, label = { Text("Heslo") }, modifier = Modifier.fillMaxWidth(), singleLine = true, visualTransformation = PasswordVisualTransformation())
                    Spacer(Modifier.height(12.dp))
                    val login = state.prehrajLogin
                    // both fields emptied: the button takes the saved login away
                    val forget = login.email.isNotEmpty() && state.prehrajEmail.isBlank() && state.prehrajPassword.isEmpty()
                    Button(
                        onClick = onPrehrajLogin, modifier = Modifier.fillMaxWidth(),
                        enabled = login.status != PrehrajLoginStatus.LOGGING_IN &&
                            (forget || (state.prehrajEmail.isNotBlank() && state.prehrajPassword.isNotEmpty()))
                    ) {
                        Text(if (forget) "Odstrániť uložené prihlásenie" else "Prihlásiť sa")
                    }
                    // The only place the login shows: without it Prehraj.to still plays in Slovakia and Czechia
                    Spacer(Modifier.height(8.dp))
                    login.error?.let { Text(it, color = MaterialTheme.colorScheme.error, fontSize = 13.sp) }
                    Text(
                        when (login.status) {
                            PrehrajLoginStatus.LOGGED_IN -> "Ste prihlásený ako ${login.email}."
                            PrehrajLoginStatus.LOGGING_IN -> "Prihlasujem…"
                            // what was typed isn't kept, what worked before is
                            PrehrajLoginStatus.FAILED -> if (login.email.isEmpty()) "Nie ste prihlásený." else "Nie ste prihlásený. Uložené zostáva prihlásenie ${login.email}."
                            PrehrajLoginStatus.LOGGED_OUT -> if (login.email.isEmpty()) "Na Slovensku a v Česku funguje aj bez prihlásenia." else "Nie ste prihlásený."
                        },
                        color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp
                    )
                }
            }
        }

        "debug_settings" -> {
            Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column {
                    Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Ladenie aplikácie (Logging)", color = MaterialTheme.colorScheme.onBackground, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                            Text("Zapisovať podrobné chybové hlášky do súboru", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
                        }
                        Switch(checked = state.loggingEnabled, onCheckedChange = onToggleLogging)
                    }
                    // Always there: crashes and the app's recent system log are included even with logging off
                    val context = androidx.compose.ui.platform.LocalContext.current
                    Button(
                        onClick = { AppLogger.share(context) },
                        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(YtIcons.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Zdieľať logy", fontWeight = FontWeight.Bold)
                    }
                    if (state.loggingEnabled || state.logFileSize > 0) {
                        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))
                        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                            Text(state.logFilePath, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 10.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Spacer(Modifier.height(4.dp))
                            Text("Veľkosť logov: ${formatFileSize(state.logFileSize)}", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
                            Spacer(Modifier.height(12.dp))
                            OutlinedButton(onClick = onClearLogs, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(10.dp)) {
                                Icon(Icons.Outlined.Delete, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Vymazať záznamy", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }
        "info_box" -> {
            Card(shape = RoundedCornerShape(12.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.1f)), border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.3f))) {
                Row(modifier = Modifier.padding(14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(Icons.Outlined.Info, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                    Text("Synchronizácia na pozadí kontroluje dnešné a včerajšie epizódy.", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp, lineHeight = 18.sp)
                }
            }
        }
    }
}

/** After how many days automatic downloads of one [kind] are deleted. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun KeepDays(kind: String, days: Int, onChange: (Int) -> Unit) {
    Text(kind, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
    FlowRow(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        AppSettings.AUTO_DELETE_DAYS_OPTIONS.forEach { option ->
            FilterChip(
                selected = option == days, onClick = { onChange(option) },
                label = { Text("$option dní", fontSize = 13.sp, fontWeight = FontWeight.Bold) }
            )
        }
    }
}


/** Per channel, what its videos and its sound take, then the totals. */
@Composable
private fun StorageByChannel(files: List<com.ta3.downloader.DownloadedFile>) {
    val use = remember(files) { com.ta3.downloader.FreeSpace.storage(files) { channelLabel(it).substringBefore(" • ") } }
    if (use.isEmpty()) return
    val grey = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 12.dp)) {
        Row(Modifier.fillMaxWidth().padding(bottom = 4.dp)) {
            Spacer(Modifier.weight(1f))
            Text("Video", color = grey, fontSize = 12.sp, textAlign = androidx.compose.ui.text.style.TextAlign.End, modifier = Modifier.width(76.dp))
            Text("Zvuk", color = grey, fontSize = 12.sp, textAlign = androidx.compose.ui.text.style.TextAlign.End, modifier = Modifier.width(76.dp))
        }
        use.forEach { u -> StorageRow(u.channel, u.videoBytes, u.soundBytes, false) }
        HorizontalDivider(Modifier.padding(vertical = 4.dp), color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))
        StorageRow("Spolu", use.sumOf { it.videoBytes }, use.sumOf { it.soundBytes }, true)
    }
}

@Composable
private fun StorageRow(name: String, video: Long, sound: Long, bold: Boolean) {
    val w = if (bold) FontWeight.Bold else FontWeight.Normal
    val size = { b: Long -> if (b > 0) formatFileSize(b) else "–" }
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(name, fontSize = 14.sp, fontWeight = w, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onBackground, modifier = Modifier.weight(1f))
        Text(size(video), fontSize = 14.sp, fontWeight = w, textAlign = androidx.compose.ui.text.style.TextAlign.End, color = MaterialTheme.colorScheme.onBackground, modifier = Modifier.width(76.dp))
        Text(size(sound), fontSize = 14.sp, fontWeight = w, textAlign = androidx.compose.ui.text.style.TextAlign.End, color = MaterialTheme.colorScheme.onBackground, modifier = Modifier.width(76.dp))
    }
}
