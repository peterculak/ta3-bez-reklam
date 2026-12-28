package com.ta3.downloader.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Icons drawn as YouTube's are (measured 2026-12-20): about 20 dp in a 24 dp square, a line of 1.8 dp with round ends and
 * corners. Material's have 2 dp lines with sharp corners.
 */
object YtIcons {
    private const val LINE = 1.8f

    /** [lines] are drawn, [solid] is filled (with its corners rounded by the same line). */
    private fun icon(name: String, lines: String? = null, solid: String? = null, line: Float = LINE, evenOdd: Boolean = false): Lazy<ImageVector> = lazy(LazyThreadSafetyMode.NONE) {
        val ink = SolidColor(Color.White)
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
            if (solid != null) addPath(
                addPathNodes(solid), if (evenOdd) PathFillType.EvenOdd else PathFillType.NonZero, fill = ink,
                stroke = ink, strokeLineWidth = line, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round
            )
            if (lines != null) addPath(addPathNodes(lines), stroke = ink, strokeLineWidth = line, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round)
        }.build()
    }

    private const val BELL = "M12 3.2 C8.4 3.2 6.2 5.8 6.2 9.2 V13.2 L4.4 16.2 C4.1 16.8 4.4 17.4 5.1 17.4 H18.9 C19.6 17.4 19.9 16.8 19.6 16.2 L17.8 13.2 V9.2 C17.8 5.8 15.6 3.2 12 3.2 Z"
    private const val CLAPPER = "M9.8 20.2 C10.3 21 11.1 21.4 12 21.4 C12.9 21.4 13.7 21 14.2 20.2"
    private const val HOUSE = "M4 10.2 L12 3.4 L20 10.2 V20.4 H14.6 V14.4 H9.4 V20.4 H4 Z"
    private const val SCREEN = "M4.6 7.2 H19.4 C20.3 7.2 21 7.9 21 8.8 V18.4 C21 19.3 20.3 20 19.4 20 H4.6 C3.7 20 3 19.3 3 18.4 V8.8 C3 7.9 3.7 7.2 4.6 7.2 Z"
    private const val AERIAL = "M8.4 3.4 L12 7 L15.6 3.4"
    private const val HEAD = "M16.2 7.8 A4.2 4.2 0 1 1 7.8 7.8 A4.2 4.2 0 1 1 16.2 7.8 Z"
    private const val SHOULDERS = "M4 20.4 C4 16.6 7.4 14.4 12 14.4 C16.6 14.4 20 16.6 20 20.4 Z"
    private const val HUB = "M15 12 A3 3 0 1 1 9 12 A3 3 0 1 1 15 12 Z"
    private const val CUPS = "M3.6 14.4 H6 C6.7 14.4 7.2 14.9 7.2 15.6 V19 C7.2 19.7 6.7 20.2 6 20.2 H5 C4.2 20.2 3.6 19.6 3.6 18.8 Z M20.4 14.4 H18 C17.3 14.4 16.8 14.9 16.8 15.6 V19 C16.8 19.7 17.3 20.2 18 20.2 H19 C19.8 20.2 20.4 19.6 20.4 18.8 Z"

    /** A wheel of six soft teeth, the first one up. */
    private val wheel: String = (0 until 72).joinToString(" ", postfix = " Z") { i ->
        val turn = i * 2 * PI / 72
        val far = 8.6 + 1.1 * cos(6 * turn)
        "${if (i == 0) "M" else "L"}${(12 + far * sin(turn)).toFloat()} ${(12 - far * cos(turn)).toFloat()}"
    }

    val Share by icon("share", "M13.8 4.4 L21.4 11.6 L13.8 18.8 V14.9 C8.8 14.7 5.2 15.8 2.7 19.2 C3.2 13 7.2 8.9 13.8 8.4 Z")
    val Download by icon("download", "M12 3.4 V15.6 M6.6 10.4 L12 15.8 L17.4 10.4 M4.6 20.4 H19.4")
    /** A ring with a full dot in it: recording. */
    val Scissors by icon("scissors", "M8.8 6.4 A2.6 2.6 0 1 1 3.6 6.4 A2.6 2.6 0 1 1 8.8 6.4 Z M8.8 17.6 A2.6 2.6 0 1 1 3.6 17.6 A2.6 2.6 0 1 1 8.8 17.6 Z M8.2 8.2 L20 18.4 M8.2 15.8 L20 5.6")
    val Record by icon("record", "M21 12 A9 9 0 1 1 3 12 A9 9 0 1 1 21 12 Z", "M15.6 12 A3.6 3.6 0 1 1 8.4 12 A3.6 3.6 0 1 1 15.6 12 Z")
    val Calendar by icon("calendar", "M5.4 5 H18.6 C19.7 5 20.4 5.7 20.4 6.8 V18.6 C20.4 19.7 19.7 20.4 18.6 20.4 H5.4 C4.3 20.4 3.6 19.7 3.6 18.6 V6.8 C3.6 5.7 4.3 5 5.4 5 Z M3.6 9.8 H20.4 M8 3 V6.4 M16 3 V6.4")
    val Stop by icon("stop", solid = "M7 7 H17 V17 H7 Z")
    val Downloaded by icon("downloaded", "M5.8 10.4 L10.2 14.8 L18.6 5.6 M4.6 20.4 H19.4")
    private const val CAPTION_BOX = "M3.6 4.2 H20.4 C21.2 4.2 21.9 4.9 21.9 5.7 V18.3 C21.9 19.1 21.2 19.8 20.4 19.8 H3.6 C2.8 19.8 2.1 19.1 2.1 18.3 V5.7 C2.1 4.9 2.8 4.2 3.6 4.2 Z"
    val Captions by icon(
        "captions", "$CAPTION_BOX M10.2 10.6 C9.9 10 9.3 9.7 8.6 9.7 C7.4 9.7 6.6 10.6 6.6 12 C6.6 13.4 7.4 14.3 8.6 14.3 C9.3 14.3 9.9 14 10.2 13.4 " +
            "M17.4 10.6 C17.1 10 16.5 9.7 15.8 9.7 C14.6 9.7 13.8 10.6 13.8 12 C13.8 13.4 14.6 14.3 15.8 14.3 C16.5 14.3 17.1 14 17.4 13.4"
    )
    /** The same, full, with the letters cut out of it: they are on. */
    val CaptionsOn by icon(
        "captions on", solid = "M3.6 3.3 H20.4 C21.7 3.3 22.8 4.4 22.8 5.7 V18.3 C22.8 19.6 21.7 20.7 20.4 20.7 H3.6 C2.3 20.7 1.2 19.6 1.2 18.3 V5.7 C1.2 4.4 2.3 3.3 3.6 3.3 Z " +
            "M11 10.4 C10.6 9.4 9.8 8.8 8.6 8.8 C6.8 8.8 5.7 10.1 5.7 12 C5.7 13.9 6.8 15.2 8.6 15.2 C9.8 15.2 10.6 14.6 11 13.6 L9.4 13 C9.2 13.4 9 13.5 8.6 13.5 C7.9 13.5 7.5 12.9 7.5 12 C7.5 11.1 7.9 10.5 8.6 10.5 C9 10.5 9.2 10.6 9.4 11 Z " +
            "M18.2 10.4 C17.8 9.4 17 8.8 15.8 8.8 C14 8.8 12.9 10.1 12.9 12 C12.9 13.9 14 15.2 15.8 15.2 C17 15.2 17.8 14.6 18.2 13.6 L16.6 13 C16.4 13.4 16.2 13.5 15.8 13.5 C15.1 13.5 14.7 12.9 14.7 12 C14.7 11.1 15.1 10.5 15.8 10.5 C16.2 10.5 16.4 10.6 16.6 11 Z",
        line = 0.01f, evenOdd = true
    )
    val Close by icon("close", "M5.4 5.4 L18.6 18.6 M18.6 5.4 L5.4 18.6")
    val Search by icon("search", "M17 10.4 A6.8 6.8 0 1 1 3.4 10.4 A6.8 6.8 0 1 1 17 10.4 Z M15.2 15.2 L20.8 20.8")
    val Bell by icon("bell", "$BELL $CLAPPER")
    val BellOn by icon("bell on", CLAPPER, BELL)
    val Sound by icon("sound", "M3.6 15 V12 A8.4 8.4 0 0 1 20.4 12 V15 $CUPS")
    val Video by icon("video", "M4.6 5.8 H14.4 C15.3 5.8 16 6.5 16 7.4 V16.6 C16 17.5 15.3 18.2 14.4 18.2 H4.6 C3.7 18.2 3 17.5 3 16.6 V7.4 C3 6.5 3.7 5.8 4.6 5.8 Z M16 10.8 L21.2 7.6 V16.4 L16 13.2")
    val Home by icon("home", HOUSE)
    val Trend by icon("trend", "M3.4 17.4 L9.2 11.4 L13 15 L20.4 7.4 M15.4 7.2 H20.6 V12.4")
    val Game by icon(
        "game", "M12 20 L4.4 14.6 C3.6 14 3.2 13.2 3.2 12.2 V8.4 C3.2 7.2 4.2 6.2 5.4 6.2 H8.6 L12 8.4 L15.4 6.2 H18.6 C19.8 6.2 20.8 7.2 20.8 8.4 V12.2 C20.8 13.2 20.4 14 19.6 14.6 Z " +
            "M7.8 9.6 V13 M6.1 11.3 H9.5 M15 11.3 H15.1 M17.4 11.3 H17.5"
    )
    val HomeOn by icon("home on", solid = HOUSE)
    val Tv by icon("tv", "$SCREEN $AERIAL M10.4 11 V16.2 L14.8 13.6 Z")
    val TvOn by icon("tv on", AERIAL, "$SCREEN M10.4 10.4 V16.8 L15.8 13.6 Z", evenOdd = true, line = 1.2f)
    /** Broadcasting: a dot with two waves on each side. */
    private const val WAVES = "M7.6 8.2 A5.6 5.6 0 0 0 7.6 15.8 M16.4 8.2 A5.6 5.6 0 0 1 16.4 15.8 M4.6 5.4 A9.6 9.6 0 0 0 4.6 18.6 M19.4 5.4 A9.6 9.6 0 0 1 19.4 18.6"
    val Live by icon("live", "$WAVES M13.6 12 A1.6 1.6 0 1 1 10.4 12 A1.6 1.6 0 1 1 13.6 12 Z")
    val LiveOn by icon("live on", WAVES, "M14.6 12 A2.6 2.6 0 1 1 9.4 12 A2.6 2.6 0 1 1 14.6 12 Z", line = 2.6f)
    /** YouTube's Shorts mark: two turned ribbons round a play triangle (outline when not chosen, filled when chosen). */
    private const val SHORTS = "M17.77 10.32 L16.57 9.82 L18 9.06 C19.84 8.1 20.53 5.83 19.56 4 C18.59 2.17 16.32 1.47 14.49 2.44 L6 6.94 C4.71 7.62 3.93 8.98 4 10.43 C4.07 11.85 4.93 13.1 6.22 13.68 C6.25 13.69 7.42 14.18 7.42 14.18 L6 14.93 C4.17 15.9 3.47 18.17 4.44 20 C5.41 21.83 7.68 22.53 9.51 21.56 L18.01 17.06 C19.3 16.38 20.07 15.02 20 13.57 C19.93 12.15 19.06 10.89 17.77 10.32 Z M10 14.65 V9.35 L15 12 Z"
    val Shorts by icon("shorts", SHORTS, line = 1.5f)
    val ShortsOn by icon("shorts on", solid = SHORTS, line = 0.6f, evenOdd = true)
    val Settings by icon("settings", "$wheel $HUB")
    val SettingsOn by icon("settings on", solid = "$wheel M16 12 A4 4 0 1 1 8 12 A4 4 0 1 1 16 12 Z", evenOdd = true)

    /** The person of Vy while nobody is signed in: head over shoulders, as YouTube's "You". */
    val Person by icon("person", "$HEAD $SHOULDERS")
    val PersonOn by icon("person on", solid = "$HEAD $SHOULDERS")
    /** Stop following: the person a little to the left, an x at its right foot. */
    val PersonOff by icon(
        "person off",
        "M14.2 7.8 A4.2 4.2 0 1 1 5.8 7.8 A4.2 4.2 0 1 1 14.2 7.8 Z M2 20.4 C2 16.6 5.4 14.4 10 14.4 C14.6 14.4 18 16.6 18 20.4 Z " +
            "M16.6 16.6 L20.8 20.8 M20.8 16.6 L16.6 20.8"
    )

    /** Save: YouTube's bookmark, outline, and solid once the video is in a playlist. */
    private const val BOOKMARK = "M6.4 3.4 H17.6 C18.3 3.4 18.8 3.9 18.8 4.6 V20.6 L12 15.8 L5.2 20.6 V4.6 C5.2 3.9 5.7 3.4 6.4 3.4 Z"
    val Bookmark by icon("bookmark", BOOKMARK)
    val BookmarkOn by icon("bookmark on", solid = BOOKMARK)
    /** Watch later: a clock. */
    val Clock by icon("clock", "M20.4 12 A8.4 8.4 0 1 1 3.6 12 A8.4 8.4 0 1 1 20.4 12 Z M12 7 V12 L15.4 14.2")
    /** Public: a globe. */
    val Globe by icon("globe", "M20.4 12 A8.4 8.4 0 1 1 3.6 12 A8.4 8.4 0 1 1 20.4 12 Z M3.6 12 H20.4 M12 3.6 C9.2 6.2 9.2 17.8 12 20.4 M12 3.6 C14.8 6.2 14.8 17.8 12 20.4")
    val Plus by icon("plus", "M12 4.4 V19.6 M4.4 12 H19.6")
    val Check by icon("check", "M4.8 12.6 L9.6 17.4 L19.2 7.4")

    val Down by icon("down", "M5.9 8.9 L12 15 L18.1 8.9")
    val Up by icon("up", "M5.9 15 L12 8.9 L18.1 15")
    /** To the whole screen: arrows to two corners. */
    val Full by icon("full", "M4.2 10.2 V4.2 H10.2 M4.4 4.4 L9.8 9.8 M19.8 13.8 V19.8 H13.8 M19.6 19.6 L14.2 14.2")

    val Play by icon("play", solid = "M6.2 3.6 V20.4 L20.6 12 Z", line = 1.6f)
    val Pause by icon("pause", solid = "M6.2 4 H8.8 V20 H6.2 Z M15.2 4 H17.8 V20 H15.2 Z", line = 1.6f)
    val Next by icon("next", "M20.4 4.6 V19.4", "M3.8 4.8 V19.2 L15.4 12 Z", line = 1.9f)
    val Previous by icon("previous", "M3.6 4.6 V19.4", "M20.2 4.8 V19.2 L8.6 12 Z", line = 1.9f)
}
