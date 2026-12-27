package com.ta3.downloader.player

import android.widget.Toast
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.MediaItem
import com.ta3.downloader.LiveChannel
import com.ta3.downloader.LiveTv
import com.ta3.downloader.Recordings
import com.ta3.downloader.RecordingService
import com.ta3.downloader.TvGuide
import com.ta3.downloader.ui.SheetRow
import com.ta3.downloader.ui.SheetTitle
import com.ta3.downloader.ui.Yt
import com.ta3.downloader.ui.YtIcons
import com.ta3.downloader.ui.YtSheet

/**
 * ● of live TV, where other videos have their download button: records the channel that plays ([item]). Red while it is
 * recorded; a tap then offers to stop. Nothing for anything but a TV channel.
 */
@Composable
internal fun RecordButton(item: MediaItem?, touch: () -> Unit, size: Dp = 48.dp) {
    val channel = LiveTv.channelOf(item?.mediaId) ?: return
    val on = Recordings.of(Recordings.active.collectAsState().value, channel) != null
    var asking by remember(channel) { mutableStateOf(false) }
    IconButton(onClick = { touch(); asking = true }, modifier = Modifier.size(size)) {
        Icon(YtIcons.Record, if (on) "Nahráva sa" else "Nahrať", tint = if (on) Yt.Red else Color.White, modifier = Modifier.size(24.dp))
    }
    if (asking) RecordSheet(channel) { asking = false; touch() }
}

/** How long to record [channel], or for one being recorded: stop, or until when instead. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun RecordSheet(channel: LiveChannel, onClose: () -> Unit) {
    val context = LocalContext.current
    val opened = remember { System.currentTimeMillis() }
    val now = remember(channel) { TvGuide.cached(opened).find { it.channel === channel }?.now }
    // what it was when the sheet opened: its words don't change while it closes
    val recording = remember(channel) { Recordings.of(Recordings.active.value, channel) }
    fun until(end: Long) {
        if (recording != null) Recordings.setEnd(context, recording.id, end)
        else Recordings.start(context, channel, now, end)?.let { Toast.makeText(context, it, Toast.LENGTH_LONG).show() }
        onClose()
    }
    var settings by remember(channel) { mutableStateOf<String?>(null) }
    settings?.let { com.ta3.downloader.ui.TvSubscriptionSheet(it, onClose); return }
    YtSheet(onClose) {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            SheetTitle(if (recording != null) "Nahráva sa ${channel.label}" else "Nahrať ${channel.label}")
            if (recording == null && now?.internetOff == true) Text(
                "Tento program sa na internete nevysiela. Nahral by sa len oznam.", color = Yt.Grey, fontSize = 13.sp, lineHeight = 18.sp,
                modifier = Modifier.padding(start = 17.dp, end = 17.dp, bottom = 12.dp)
            )
            if (recording != null) SheetRow(YtIcons.Stop, "Zastaviť a uložiť", "${recording.title} · do ${RecordingService.clock(recording.end)}") {
                Recordings.stop(context, recording.id); onClose()
            }
            if (now != null) com.ta3.downloader.ui.SubscribeRow(channel, now, onSettings = { settings = it.key }, onDone = onClose)
            Recordings.endOf(now, opened)?.let { end ->
                SheetRow(YtIcons.Record, "Do konca programu", "${now!!.title} · do ${RecordingService.clock(end)} (+10 min)") { until(end) }
            }
            for ((minutes, words) in listOf(30 to "30 minút", 60 to "1 hodinu", 120 to "2 hodiny")) {
                val end = opened + minutes * 60_000L
                SheetRow(YtIcons.Clock, if (recording != null) "Ešte $words" else words, "do ${RecordingService.clock(end)}") { until(end) }
            }
            SheetRow(YtIcons.Record, "Kým nezastavím", "najviac 6 hodín") { until(opened + Recordings.LONGEST_MS) }
            Spacer(Modifier.height(8.dp))
        }
    }
}
