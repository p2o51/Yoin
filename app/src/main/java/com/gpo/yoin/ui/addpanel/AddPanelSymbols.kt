package com.gpo.yoin.ui.addpanel

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

/**
 * The add panel's icons that Yoin Symbols doesn't have yet (Inbox v3, drawn with it: 24 units, a round 1.5 line).
 * They belong in the yoin-symbols library; this file goes once a release of it carries them.
 */
internal object AddPanelSymbols {
    /** 听歌识曲: a new note and the sound it makes. */
    val Listen: ImageVector by lazy {
        line(
            "Listen",
            "M7.1 13.9 C8.65 13.9 9.9 15.15 9.9 16.7 C9.9 18.25 8.65 19.5 7.1 19.5 C5.55 19.5 4.3 18.25 4.3 16.7 C4.3 15.15 5.55 13.9 7.1 13.9 Z",
            "M9.9 16.7 L9.9 4.5 C12.2 4.5 14.5 5.9 14.5 8.6",
            "M14.3 12.4 C15.5 13.9 15.5 16.3 14.3 17.8",
            "M17.3 10 C19.9 12.9 19.9 17.3 17.3 20.2",
        )
    }

    /** 音频: a file with a sound in it. */
    val AudioFile: ImageVector by lazy {
        line(
            "AudioFile",
            "M13.4 3.75 L9.35 3.75 C7.67 3.75 6.83 3.75 6.188 4.077 C5.624 4.365 5.165 4.824 4.877 5.388 C4.55 6.03 4.55 6.87 4.55 8.55 " +
                "L4.55 15.45 C4.55 17.13 4.55 17.97 4.877 18.612 C5.165 19.176 5.624 19.635 6.188 19.923 C6.83 20.25 7.67 20.25 9.35 20.25 " +
                "L14.65 20.25 C16.33 20.25 17.17 20.25 17.812 19.923 C18.376 19.635 18.835 19.176 19.123 18.612 " +
                "C19.45 17.97 19.45 17.13 19.45 15.45 L19.45 9.8 Z",
            "M13.4 3.75 L13.4 7.4 C13.4 8.73 14.47 9.8 15.8 9.8 L19.45 9.8",
            "M8.5 13.4 L8.5 15.4",
            "M12 11.9 L12 16.9",
            "M15.5 13.4 L15.5 15.4",
        )
    }

    /** 粘贴: a clipboard with words on it. */
    val Paste: ImageVector by lazy {
        line(
            "Paste",
            "M8.9 5.25 L8.35 5.25 C7.23 5.25 6.67 5.25 6.242 5.468 C5.866 5.66 5.56 5.966 5.368 6.342 C5.15 6.77 5.15 7.33 5.15 8.45 " +
                "L5.15 17.05 C5.15 18.17 5.15 18.73 5.368 19.158 C5.56 19.534 5.866 19.84 6.242 20.032 C6.67 20.25 7.23 20.25 8.35 20.25 " +
                "L15.65 20.25 C16.77 20.25 17.33 20.25 17.758 20.032 C18.134 19.84 18.44 19.534 18.632 19.158 " +
                "C18.85 18.73 18.85 18.17 18.85 17.05 L18.85 8.45 C18.85 7.33 18.85 6.77 18.632 6.342 C18.44 5.966 18.134 5.66 17.758 5.468 " +
                "C17.33 5.25 16.77 5.25 15.65 5.25 L15.1 5.25",
            "M10.4 3.75 L13.6 3.75 C14.43 3.75 15.1 4.42 15.1 5.25 C15.1 6.08 14.43 6.75 13.6 6.75 L10.4 6.75 " +
                "C9.57 6.75 8.9 6.08 8.9 5.25 C8.9 4.42 9.57 3.75 10.4 3.75 Z",
            "M9 11.5 L15 11.5",
            "M9 15.25 L12.75 15.25",
        )
    }

    /** 分词: a word between the corners of what is being looked at. */
    val Words: ImageVector by lazy {
        line(
            "Words",
            Corners,
            "M20 15.5 L20 17 C20 18.657 18.657 20 17 20 L15.5 20",
            "M8.5 9 L15.5 9",
            "M12 9 L12 15.5",
        )
    }

    /** Google Lens: three of the corners, an eye in them. */
    val Lens: ImageVector by lazy {
        line(
            "Lens",
            Corners,
            "M12 8.75 C13.795 8.75 15.25 10.205 15.25 12 C15.25 13.795 13.795 15.25 12 15.25 C10.205 15.25 8.75 13.795 8.75 12 C8.75 10.205 10.205 8.75 12 8.75 Z",
            // The dot in the fourth corner.
            "M18 17.25 C18.414 17.25 18.75 17.586 18.75 18 C18.75 18.414 18.414 18.75 18 18.75 C17.586 18.75 17.25 18.414 17.25 18 " +
                "C17.25 17.586 17.586 17.25 18 17.25 Z",
        )
    }

    private const val Corners = "M4 8.5 L4 7 C4 5.343 5.343 4 7 4 L8.5 4 M15.5 4 L17 4 C18.657 4 20 5.343 20 7 L20 8.5 " +
        "M8.5 20 L7 20 C5.343 20 4 18.657 4 17 L4 15.5"

    /** On to the photo's results. */
    val Next: ImageVector by lazy { line("Next", "M4.5 12 L19.25 12", "M13.4 6.15 L19.25 12 L13.4 17.85", mirrored = true) }

    /** Hands the field's words on. */
    val Up: ImageVector by lazy { line("Up", "M12 19.5 L12 4.75", "M6.15 10.6 L12 4.75 L17.85 10.6") }

    /** 分词's ↓: the words chosen go into the list under them. */
    val Down: ImageVector by lazy { line("Down", "M12 4.5 L12 19.25", "M17.85 13.4 L12 19.25 L6.15 13.4") }

    /** 换一首: one goes, another comes. */
    val Swap: ImageVector by lazy {
        line("Swap", "M4.75 8.25 L19.25 8.25", "M8.5 4.5 L4.75 8.25 L8.5 12", "M4.75 15.75 L19.25 15.75", "M15.5 12 L19.25 15.75 L15.5 19.5")
    }

    private fun line(name: String, vararg paths: String, mirrored: Boolean = false): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f, autoMirror = mirrored).apply {
            for (path in paths) {
                addPath(
                    pathData = PathParser().parsePathString(path).toNodes(),
                    stroke = SolidColor(Color.Black),
                    strokeLineWidth = 1.5f,
                    strokeLineCap = StrokeCap.Round,
                    strokeLineJoin = StrokeJoin.Round,
                )
            }
        }.build()
}
