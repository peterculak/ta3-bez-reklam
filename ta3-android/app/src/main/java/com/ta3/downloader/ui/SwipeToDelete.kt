package com.ta3.downloader.ui

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * A row that slides left with the finger and uncovers a red "Vymazať" ([label]), which stays until used or closed. Only a tap
 * on it deletes, however far or fast the swipe. [open] is kept by the list, so that only one row is open at a time;
 * [onOpen] is also told false the moment a swipe begins on a closed row, which closes the others.
 */
@Composable
internal fun SwipeToDelete(open: Boolean, onOpen: (Boolean) -> Unit, onDelete: () -> Unit, label: String = "Vymazať", icon: ImageVector = Icons.Outlined.Delete, content: @Composable () -> Unit) {
    var offset by remember { mutableFloatStateOf(0f) }
    var width by remember { mutableIntStateOf(0) }
    var dragging by remember { mutableStateOf(false) }
    var speed by remember { mutableFloatStateOf(0f) }
    val flick = with(LocalDensity.current) { 300.dp.toPx() }

    LaunchedEffect(open, dragging, width) {
        if (dragging) return@LaunchedEffect
        val to = if (open) -width.toFloat() else 0f
        if (offset == to) return@LaunchedEffect
        val from = speed
        speed = 0f
        animate(offset, to, from, spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMediumLow)) { v, _ ->
            offset = v.coerceIn(-width.toFloat(), 0f)
        }
    }

    Box(
        Modifier.fillMaxWidth()
            .semantics { customActions = listOf(CustomAccessibilityAction(label) { onDelete(); true }) }
            .draggable(
                rememberDraggableState { offset = (offset + it).coerceIn(-width.toFloat(), 0f) },
                Orientation.Horizontal,
                onDragStarted = { dragging = true; if (!open) onOpen(false) },
                onDragStopped = { v ->
                    speed = v
                    onOpen(if (v < -flick) true else if (v > flick) false else offset < -width / 2f)
                    dragging = false
                }
            )
    ) {
        // drawn only where the row has moved away: rows are see-through
        Row(
            Modifier.matchParentSize().drawWithContent { clipRect(left = size.width + offset) { this@drawWithContent.drawContent() } },
            horizontalArrangement = Arrangement.End
        ) {
            Column(
                Modifier.fillMaxHeight().widthIn(min = 96.dp).onSizeChanged { width = it.width }
                    .then(if (open) Modifier else Modifier.clearAndSetSemantics { })
                    .background(Color(0xFFD32F2F))
                    .clickable(enabled = open, onClick = onDelete)
                    .padding(horizontal = 14.dp),
                verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(icon, null, tint = Color.White, modifier = Modifier.size(24.dp))
                Spacer(Modifier.height(4.dp))
                Text(label, color = Color.White, fontSize = 13.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
        }
        Box(Modifier.graphicsLayer { translationX = offset }) { content() }
    }
}

/** Tells about the swipe, as nothing on the rows shows it: until "OK" or the first swipe. */
@Composable
internal fun SwipeTip(onOk: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(start = 14.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text("Novinka: potiahnite epizódu doľava a vymažte ju", color = MaterialTheme.colorScheme.onSurface,
            fontSize = 14.sp, lineHeight = 19.sp, modifier = Modifier.weight(1f))
        TextButton(onClick = onOk) { Text("OK", fontSize = 14.sp, fontWeight = FontWeight.Bold) }
    }
}
