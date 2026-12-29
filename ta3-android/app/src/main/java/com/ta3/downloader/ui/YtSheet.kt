package com.ta3.downloader.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetState
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val Handle = Color(0xFF4D4D4D)

/**
 * YouTube's sheet (measured 2026-12-21): a card #212121 floating 8 dp from the screen's sides and above the navigation bar,
 * corners 12 dp, a handle 40x4 dp 8 dp under its top, the page behind dimmed (black 60 %).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun YtSheet(onDismiss: () -> Unit, sheet: SheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), content: @Composable ColumnScope.() -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss, sheetState = sheet,
        modifier = Modifier.navigationBarsPadding().padding(start = 8.dp, end = 8.dp, bottom = 8.dp),
        shape = windowCorners(RoundedCornerShape(12.dp)), containerColor = windowGround(Yt.Panel), contentColor = Yt.Light, scrimColor = Color.Black.copy(alpha = if (Look.glass) 0.35f else 0.6f),
        dragHandle = { Box(Modifier.padding(top = 8.dp).size(40.dp, 4.dp).clip(RoundedCornerShape(50)).background(Handle)) },
        contentWindowInsets = { WindowInsets(0) }, content = { BlurBehind(); content() }
    )
}

/** A sheet's bold heading ("Uložiť do…"), 17 dp in as YouTube's. */
@Composable
internal fun SheetTitle(text: String, top: Dp = 16.dp) {
    Text(
        text, fontFamily = com.ta3.downloader.player.TitleFace, fontWeight = FontWeight.Bold, fontSize = 20.sp, lineHeight = 24.sp, color = Yt.Light,
        modifier = Modifier.padding(start = 17.dp, end = 17.dp, top = top, bottom = 16.dp)
    )
}

/**
 * A row of YouTube's sheets: 48 dp, the icon 17 dp in, the words [gap] after it (65 dp in for the channel's sheet), a grey
 * second line, and a [mark] at the end (the chosen one's check).
 */
@Composable
internal fun SheetRow(icon: ImageVector, title: String, second: String?, gap: Dp = 24.dp, bold: Boolean = false, mark: ImageVector? = null, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 48.dp).padding(start = 17.dp, end = 17.dp, top = if (second != null) 8.dp else 0.dp, bottom = if (second != null) 8.dp else 0.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, Modifier.size(24.dp), tint = Yt.Light)
        Spacer(Modifier.width(gap))
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 16.sp, lineHeight = 22.sp, color = Yt.Light, fontWeight = if (bold) FontWeight.Medium else null)
            // YouTube's grey line is smaller: the same word 38 px high against the title's 49 (2026-12-21)
            if (second != null) Text(second, fontSize = 12.sp, lineHeight = 15.sp, color = Yt.Grey)
        }
        if (mark != null) Icon(mark, null, Modifier.size(24.dp), tint = Yt.Light)
    }
}
