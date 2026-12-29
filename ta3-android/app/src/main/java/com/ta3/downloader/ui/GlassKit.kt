package com.ta3.downloader.ui

import android.os.Build
import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindowProvider
import com.ta3.downloader.ui.glass.Choice
import com.ta3.downloader.ui.glass.Glass
import com.ta3.downloader.ui.glass.LocalGlass
import com.ta3.downloader.ui.glass.LocalMenus
import com.ta3.downloader.ui.glass.PillSwell
import com.ta3.downloader.ui.glass.rememberTouch

/*
 * What pages are put together from, in both themes: each of these is exactly the old look in the classic one, so that a page
 * says once what it has and never asks which theme is on.
 */

/** The list under the header around the caller; null: that header has nothing to look through (or the theme is classic). */
internal val LocalPageGlass = compositionLocalOf<Backdrop?> { null }

/** On a page's list: what its glass header sees. */
internal fun Modifier.seenByGlass(b: Backdrop) = if (Look.glass) underGlass(b) else this

/** The buttons at an end of a header: on one piece of glass, which swells and lights up under the finger as Fotky's do. */
@Composable
internal fun HeaderGroup(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    val page = LocalPageGlass.current
    if (!Look.glass || page == null) { Row(modifier, verticalAlignment = Alignment.CenterVertically, content = content); return }
    val touch = rememberTouch(PillSwell)
    Box(modifier.height(44.dp).graphicsLayer { touch.grow(this) }.pointerInput(Unit) {
        awaitEachGesture {
            touch.press(awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial).position)
            try {
                while (true) {
                    val c = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.pressed } ?: break
                    touch.at = c.position
                }
            } finally { touch.release() }
        }
    }) {
        CompositionLocalProvider(LocalGlass provides page) {
            Box(Modifier.matchParentSize()) { Glass(null, { 0f }, { touch.swell * .3f }, 60f, { touch.at }) }
        }
        Row(Modifier.height(44.dp), verticalAlignment = Alignment.CenterVertically, content = content)
    }
}

/** A row of pills on a header; it scrolls inside one long piece of glass. [row] gets its size and its sides' padding. */
@Composable
internal fun PillStrip(row: @Composable (Modifier, PaddingValues) -> Unit) {
    val page = LocalPageGlass.current
    if (!Look.glass || page == null) { row(Modifier.fillMaxWidth().height(48.dp), PaddingValues(horizontal = 16.dp)); return }
    Box(Modifier.fillMaxWidth().height(48.dp).padding(horizontal = 12.dp, vertical = 2.dp)) {
        StillGlass(page, Modifier.matchParentSize())
        row(Modifier.fillMaxSize().clip(CircleShape), PaddingValues(horizontal = 6.dp))
    }
}

/** The blurred band behind a header that goes up by [lift] (px, 0 or less): it stays behind the clock. */
@Composable
internal fun HeaderBand(b: Backdrop, height: () -> Int, lift: () -> Float = { 0f }, alpha: () -> Float = { 1f }) {
    if (!Look.glass) return
    val status = WindowInsets.statusBars.getTop(LocalDensity.current)
    Box(Modifier.fillMaxWidth().layout { m, c ->
        val h = (height() + lift().toInt()).coerceAtLeast(status) + BandFade.roundToPx()
        val p = m.measure(c.copy(minHeight = h, maxHeight = h))
        layout(p.width, h) { p.place(0, 0) }
    }.graphicsLayer { this.alpha = alpha() }.glassBand(b))
}

/** A page with a [header] that stays: above its [list] in the classic theme, over it in glass, when the list starts that much lower. */
@Composable
internal fun HeadedPage(modifier: Modifier, header: @Composable () -> Unit, list: @Composable (top: androidx.compose.ui.unit.Dp) -> Unit) {
    if (!Look.glass) { Column(modifier.fillMaxSize()) { header(); Box(Modifier.weight(1f)) { list(0.dp) } }; return }
    val density = LocalDensity.current
    val status = WindowInsets.statusBars.getTop(density)
    var tall by remember { mutableIntStateOf(status + with(density) { 48.dp.roundToPx() }) }
    val b = rememberBackdrop()
    Box(modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().underGlass(b)) { list(with(density) { tall.toDp() }) }
        HeaderBand(b, { tall })
        CompositionLocalProvider(LocalPageGlass provides b) {
            Column(Modifier.fillMaxWidth().onSizeChanged { if (it.height > 0) tall = it.height }.pointerInput(Unit) { detectTapGestures { } }) { header() }
        }
    }
}

/** Put where a ⋯ menu belongs: it opens Fotky's glass menu out of what it lies in. False where that has no layer to be drawn in. */
@Composable
internal fun FlowingMenu(open: Boolean, onClose: () -> Unit, actions: List<MenuAction>): Boolean {
    val menus = LocalMenus.current?.takeIf { Look.glass } ?: return false
    val place = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val close by rememberUpdatedState(onClose)
    val lines by rememberUpdatedState(actions)
    Layout({}, Modifier.onGloballyPositioned { place[0] = it }) { _, _ -> layout(0, 0) {} }
    val mine = remember { booleanArrayOf(false) }
    LaunchedEffect(open) {
        if (!open) { if (mine[0]) menus.close(); return@LaunchedEffect }
        while (place[0]?.isAttached != true) withFrameNanos { }
        val from = (place[0]!!.parentLayoutCoordinates ?: place[0]!!).boundsInRoot()
        // as round as the buttons are, whatever it lies in
        val spot = if (from.width > 0f) from else Rect(from.topLeft, from.topLeft + Offset(1f, 1f))
        mine[0] = true
        menus.show(spot, lines.map { a -> Choice(a.label, a.icon, a.onClick) }) { mine[0] = false; close() }
    }
    DisposableEffect(Unit) { onDispose { if (mine[0]) menus.close() } }
    return true
}

// ─── Sheets and dialogs: windows of their own, which can't see the page's layers, so Android blurs what is behind them ───

private val SheetGlass = Color(0xFF2A2A2A)

/** The ground of a sheet or a dialog whose classic one is [classic]. */
@Composable
internal fun windowGround(classic: Color): Color = if (!Look.glass) classic else SheetGlass.copy(alpha = if (blursWindows()) 0.62f else 0.97f)

/** Its corners. */
internal fun windowCorners(classic: androidx.compose.ui.graphics.Shape, round: androidx.compose.ui.unit.Dp = 34.dp) = if (Look.glass) RoundedCornerShape(round) else classic

/** False on old phones, and while Android saves the battery. */
@Composable
private fun blursWindows(): Boolean =
    Build.VERSION.SDK_INT >= 31 && LocalContext.current.getSystemService(WindowManager::class.java).isCrossWindowBlurEnabled

/** Inside a sheet or a dialog: what is behind its window goes out of focus. */
@Composable
internal fun BlurBehind() {
    if (!Look.glass || Build.VERSION.SDK_INT < 31) return
    val view = LocalView.current
    val radius = with(LocalDensity.current) { 18.dp.roundToPx() }
    DisposableEffect(view) {
        var v: android.view.ViewParent? = view.parent
        while (v != null && v !is DialogWindowProvider) v = v.parent
        (v as? DialogWindowProvider ?: view as? DialogWindowProvider)?.window?.let { w ->
            w.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
            w.attributes = w.attributes.apply { blurBehindRadius = radius }
        }
        onDispose { }
    }
}

/** Every question the app asks. */
@Composable
internal fun AppAlert(
    onDismissRequest: () -> Unit, confirmButton: @Composable () -> Unit, modifier: Modifier = Modifier, dismissButton: (@Composable () -> Unit)? = null,
    title: (@Composable () -> Unit)? = null, text: (@Composable () -> Unit)? = null
) = AlertDialog(
    onDismissRequest, confirmButton = { BlurBehind(); confirmButton() }, modifier = modifier, dismissButton = dismissButton, title = title, text = text,
    shape = windowCorners(androidx.compose.material3.AlertDialogDefaults.shape), containerColor = windowGround(androidx.compose.material3.AlertDialogDefaults.containerColor)
)
