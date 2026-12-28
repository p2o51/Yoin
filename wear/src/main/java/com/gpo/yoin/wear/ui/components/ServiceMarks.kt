package com.gpo.yoin.wear.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp
import com.gpo.yoin.symbols.YoinSymbolStrokeWidth
import com.gpo.yoin.symbols.YoinSymbols

// The phone's service marks (app/…/ui/settings/ServiceMarks.kt), copied as they are for the watch's account
// switcher: brand artwork stays with the apps, not in Yoin Symbols (AGENTS.md "Icons"), and :wear can't reach
// :app's code. Keep the two in step; if the marks ever move into Yoin Symbols, both use that.

internal object ServiceMarks {

    /** Spotify: three arcs, widest on top, each leaning a little clockwise (no outer round). */
    val Spotify: ImageVector by lazy {
        mark("Spotify") {
            stroke("M4.16 7.76 C9.2 6 15.6 6.48 19.92 9.12")
            stroke("M5.04 12.48 C9.28 11.2 14.64 11.52 18.32 13.68")
            stroke("M5.92 17.12 C9.52 16.16 13.52 16.48 16.72 18.08")
        }
    }

    /** Apple Music: two eighth notes joined by a heavy slanted beam. */
    val AppleMusic: ImageVector by lazy {
        mark("AppleMusic") {
            // Note heads, on the same outline weight as MusicNote's.
            stroke(
                "M7.55 14.75 C8.903 14.75 10 15.847 10 17.2 C10 18.553 8.903 19.65 7.55 19.65 C6.197 19.65 5.1 18.553 5.1 17.2 C5.1 15.847 6.197 14.75 7.55 14.75 Z"
            )
            stroke(
                "M16.05 12.95 C17.403 12.95 18.5 14.047 18.5 15.4 C18.5 16.753 17.403 17.85 16.05 17.85 C14.697 17.85 13.6 16.753 13.6 15.4 C13.6 14.047 14.697 12.95 16.05 12.95 Z"
            )
            // Stems up to the beam.
            stroke("M10 17.2 L10 8.6")
            stroke("M18.5 15.4 L18.5 6.7")
            // The beam: filled, its stroke rounds the corners.
            fillStroke("M10 6.35 L18.5 4.45 L18.5 6.7 L10 8.6 Z")
        }
    }

    /** Plex: a home server, two boxes with a light each (not Plex's own mark). */
    val Plex: ImageVector by lazy {
        mark("Plex") {
            stroke(
                "M6.25 4.25 H17.75 A2.5 2.5 0 0 1 20.25 6.75 V8.25 A2.5 2.5 0 0 1 17.75 10.75 H6.25 A2.5 2.5 0 0 1 3.75 8.25 V6.75 A2.5 2.5 0 0 1 6.25 4.25 Z"
            )
            stroke(
                "M6.25 13.25 H17.75 A2.5 2.5 0 0 1 20.25 15.75 V17.25 A2.5 2.5 0 0 1 17.75 19.75 H6.25 A2.5 2.5 0 0 1 3.75 17.25 V15.75 A2.5 2.5 0 0 1 6.25 13.25 Z"
            )
            dot("M7.4 7.5 L7.4 7.5")
            dot("M7.4 16.5 L7.4 16.5")
        }
    }
}

private class MarkScope(private val builder: ImageVector.Builder) {
    private val ink = SolidColor(Color.Black)

    fun stroke(pathData: String, width: Float = YoinSymbolStrokeWidth) {
        builder.addPath(
            pathData = addPathNodes(pathData),
            fill = null,
            stroke = ink,
            strokeLineWidth = width,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        )
    }

    /** A round dot, 2 wide: a zero-length line, round-capped. */
    fun dot(pathData: String) = stroke(pathData, width = 2f)

    fun fillStroke(pathData: String) {
        builder.addPath(
            pathData = addPathNodes(pathData),
            fill = ink,
            stroke = ink,
            strokeLineWidth = YoinSymbolStrokeWidth,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        )
    }
}

private fun mark(name: String, block: MarkScope.() -> Unit): ImageVector {
    val builder = ImageVector.Builder(
        name = "ServiceMarks.$name",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    )
    MarkScope(builder).block()
    return builder.build()
}

/** A service's mark as the phone's account cards show it (Subsonic: the cloud). */
fun serviceMark(provider: String): ImageVector = when (provider) {
    "spotify" -> ServiceMarks.Spotify
    "applemusic" -> ServiceMarks.AppleMusic
    "plex" -> ServiceMarks.Plex
    else -> YoinSymbols.Cloud
}
