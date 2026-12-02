package com.gpo.yoin.ui.component.doodle

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.gpo.yoin.ui.theme.YoinTheme

/**
 * The empty, waiting and error states' doodles (owner 2026-12-02: "find other places it could go; draw separate
 * ones"), in the hand of Smart assist's header and the Note page's doodles ([Doodle]). Each says what its state is:
 * - [LyricsMissing]: a lyric sheet with its title and nothing under it but blank dashes, a pencil laid down at the
 *   end of them (Now Playing's lyrics page, no lyrics);
 * - [NoResults]: a magnifier over an empty record sleeve, three dots in the lens (Library search found nothing);
 * - [EmptyLibrary]: a record crate holding only its divider card (Library, a view with nothing in it);
 * - [Offline]: a plug whose cable is cut on its way to a note, sparks at the cut (a page that could not load);
 * - [Memories]: a blank polaroid taped up over an envelope, a caret on its caption (Memories, nothing kept yet; also
 *   the Memories widget);
 * - [EmptyPlaylist]: a cassette with a blank label and an empty window (a playlist with no songs);
 * - [Elsewhere]: two record sleeves, one passing its record over, three service dots on the other, arrows both ways
 *   (the landing page for links to and from friends' music apps; see [ElsewhereDoodle]).
 * Decorative: the words beside each doodle say the same, so it carries no semantics.
 */
internal enum class EmptyDoodle { LyricsMissing, NoResults, EmptyLibrary, Offline, Memories, EmptyPlaylist, Elsewhere }

/** [doodle], drawing itself in (still under reduced motion). Size it at the box's aspect ratio ([doodleSize]). */
@Composable
internal fun EmptyStateDoodle(doodle: EmptyDoodle, modifier: Modifier = Modifier) {
    val marks = remember(doodle) { doodle.marks() }
    Doodle(marks = marks, modifier = modifier, key = doodle)
}

/**
 * [content] in a column with [doodle] over it, [spacing] apart, centred in [modifier]'s box. The doodle is as wide
 * as [widest] allows and drops out when the box can't hold it over [reserve] (the room [content] needs): a
 * landscape phone, a short window, the keyboard up.
 */
@Composable
internal fun EmptyDoodleColumn(
    doodle: EmptyDoodle,
    reserve: Dp,
    modifier: Modifier = Modifier,
    widest: Dp = DoodleMaxWidth,
    spacing: Dp = 16.dp,
    contentAlignment: Alignment = Alignment.Center,
    horizontalAlignment: Alignment.Horizontal = Alignment.CenterHorizontally,
    content: @Composable ColumnScope.() -> Unit,
) {
    BoxWithConstraints(modifier = modifier, contentAlignment = contentAlignment) {
        val size = doodleSize(maxWidth, maxHeight, reserve = reserve + spacing, widest = widest)
        Column(horizontalAlignment = horizontalAlignment) {
            if (size != null) {
                EmptyStateDoodle(doodle, Modifier.size(size))
                Spacer(Modifier.height(spacing))
            }
            content()
        }
    }
}

// All coordinates are in the 260 × 170 box. Paper fills pop first, outlines draw round, writing and
// details follow, motion ticks and sparkles last — the order the Note doodles draw in.
internal fun EmptyDoodle.marks(): List<DoodleMark> = when (this) {
    EmptyDoodle.LyricsMissing -> lyricsMissing()
    EmptyDoodle.NoResults -> noResults()
    EmptyDoodle.EmptyLibrary -> emptyLibrary()
    EmptyDoodle.Offline -> offline()
    EmptyDoodle.Memories -> memories()
    EmptyDoodle.EmptyPlaylist -> emptyPlaylist()
    EmptyDoodle.Elsewhere -> elsewhere()
}

private fun lyricsMissing(): List<DoodleMark> = listOf(
    // The sheet, tilted the other way from the Note page's sticky note.
    DoodleMark.Fill(
        "M50 20 C95 21 141 29 186 30 C184 70 179 109 178 148 C133 144 87 145 42 140 C45 100 46 59 50 20 Z",
        DoodleInk.Paper, delayMs = 0,
    ),
    DoodleMark.Line("M50 20 C95 21 141 29 186 30 C184 70 179 109 178 148", DoodleInk.Secondary, DoodleWeight.Outline, 100, long = true),
    DoodleMark.Line("M178 148 C133 144 87 145 42 140 C45 100 46 59 50 20", DoodleInk.Secondary, DoodleWeight.Outline, 550, long = true),
    // The title, written; under it only blanks.
    DoodleMark.Line("M64 48 C88 44 118 50 150 47", DoodleInk.Primary, DoodleWeight.Line, 1_000),
    DoodleMark.Line("M62 78 C67 77.6 72 78.2 78 77.8", DoodleInk.Outline, DoodleWeight.Line, 1_300),
    DoodleMark.Line("M90 78.4 C95 78 100 78.6 106 78.2", DoodleInk.Outline, DoodleWeight.Line, 1_400),
    DoodleMark.Line("M118 78.6 C123 78.2 128 78.8 134 78.4", DoodleInk.Outline, DoodleWeight.Line, 1_500),
    DoodleMark.Line("M60 104 C65 103.6 70 104.2 76 103.8", DoodleInk.Outline, DoodleWeight.Line, 1_600),
    DoodleMark.Line("M88 104.4 C93 104 98 104.6 104 104.2", DoodleInk.Outline, DoodleWeight.Line, 1_700),
    // The pencil, laid down where the next line would start.
    DoodleMark.Fill("M120 112 L129.7 97.9 L185.4 58.9 L192.2 68.7 L136.5 107.7 Z", DoodleInk.Paper, delayMs = 1_850),
    DoodleMark.Line(
        "M120 112 L129.7 97.9 L185.4 58.9 L192.2 68.7 L136.5 107.7 L120 112",
        DoodleInk.Secondary, DoodleWeight.Outline, 1_900, long = true,
    ),
    DoodleMark.Line("M129.7 97.9 L136.5 107.7", DoodleInk.Secondary, DoodleWeight.Outline, 2_300),
    DoodleMark.Fill("M120 112 L126.2 110.4 L123.7 106.8 Z", DoodleInk.Primary, delayMs = 2_350),
    DoodleMark.Fill("M185.4 58.9 L192.2 68.7 L184 74.4 L177.2 64.6 Z", DoodleInk.Tertiary, delayMs = 2_400),
    DoodleMark.Line("M200 50 l7 -7", DoodleInk.Tertiary, DoodleWeight.Outline, 2_600),
    DoodleMark.Line("M206 64 l10 -1", DoodleInk.Tertiary, DoodleWeight.Outline, 2_700),
)

private fun noResults(): List<DoodleMark> = listOf(
    // The sleeve, with its round die-cut and nothing in it.
    DoodleMark.Fill(
        "M40 28 C76 25 112 25 148 22 C150 58 151 96 154 132 C118 133 82 137 46 138 C44 102 42 64 40 28 Z",
        DoodleInk.Paper, delayMs = 0,
    ),
    DoodleMark.Line("M40 28 C76 25 112 25 148 22 C150 58 151 96 154 132", DoodleInk.Secondary, DoodleWeight.Outline, 100, long = true),
    DoodleMark.Line("M154 132 C118 133 82 137 46 138 C44 102 42 64 40 28", DoodleInk.Secondary, DoodleWeight.Outline, 550, long = true),
    DoodleMark.Line(circle(97f, 80f, 15f), DoodleInk.Outline, DoodleWeight.Outline, 900),
    // The magnifier over its edge.
    DoodleMark.Line(
        "M160 66 C176.6 65 190 79.4 190 96 C190 112.6 176.6 126 160 126 C143.4 126 130 112.6 130 96 C130 79.4 143.4 66.6 160 66",
        DoodleInk.Primary, DoodleWeight.Ribbon, 1_100, long = true,
    ),
    DoodleMark.Line("M182 118 C190 126 200 136 208 144", DoodleInk.Secondary, DoodleWeight.Bold, 1_800),
    DoodleMark.Line("M142 90 C143 82 148 76 155 74", DoodleInk.Tertiary, DoodleWeight.Outline, 2_050),
    // Three dots in the lens: looked, nothing.
    DoodleMark.Fill(doodleDot(149f, 101f, 2.6f), DoodleInk.Outline, delayMs = 2_250),
    DoodleMark.Fill(doodleDot(160f, 101f, 2.6f), DoodleInk.Outline, delayMs = 2_350),
    DoodleMark.Fill(doodleDot(171f, 101f, 2.6f), DoodleInk.Outline, delayMs = 2_450),
    DoodleMark.Line("M196 62 l8 -8", DoodleInk.Tertiary, DoodleWeight.Outline, 2_600),
    DoodleMark.Line("M202 78 l10 -2", DoodleInk.Tertiary, DoodleWeight.Outline, 2_700),
)

private fun emptyLibrary(): List<DoodleMark> = listOf(
    // Back rim and sides of the crate (behind everything).
    DoodleMark.Line("M56 84 L76 62 C122 61 168 60 214 58 L200 80", DoodleInk.Secondary, DoodleWeight.Outline, 900, long = true),
    // The divider card, the only thing in it (its foot hidden by the front).
    DoodleMark.Fill(
        "M116 92 L119 52 L130 52 C131 44 134 41 140 41 L152 42 C157 42 159 46 159 53 L172 54 L169 94 Z",
        DoodleInk.Paper, delayMs = 1_400,
    ),
    DoodleMark.Line(
        "M116 92 L119 52 L130 52 C131 44 134 41 140 41 L152 42 C157 42 159 46 159 53 L172 54 L169 94",
        DoodleInk.Primary, DoodleWeight.Line, 1_500, long = true,
    ),
    // The front.
    DoodleMark.Fill(
        "M56 84 C104 83 152 81 200 80 C199 102 197 124 196 146 C150 147 106 147 60 148 C59 126 57 106 56 84 Z",
        DoodleInk.Paper, delayMs = 0,
    ),
    DoodleMark.Line("M56 84 C104 83 152 81 200 80 C199 102 197 124 196 146", DoodleInk.Secondary, DoodleWeight.Outline, 100, long = true),
    DoodleMark.Line("M196 146 C150 147 106 147 60 148 C59 126 57 106 56 84", DoodleInk.Secondary, DoodleWeight.Outline, 550, long = true),
    DoodleMark.Line("M214 58 C213 80 211 102 210 124 L196 146", DoodleInk.Secondary, DoodleWeight.Outline, 1_250),
    DoodleMark.Line("M58 120 C104 119 150 118 197 116", DoodleInk.Outline, DoodleWeight.Outline, 2_000),
    DoodleMark.Line("M112 98 C124 96.6 140 96.6 152 97", DoodleInk.Outline, DoodleWeight.Bold, 2_150),
    // A sparkle over it, and dust.
    DoodleMark.Fill(doodleSparkle(Offset(226f, 34f), 10f), DoodleInk.Tertiary, delayMs = 2_350, rotationDegrees = 12f),
    DoodleMark.Line("M96 40 l-4 -9", DoodleInk.Tertiary, DoodleWeight.Outline, 2_500),
    DoodleMark.Line("M82 50 l-9 -4", DoodleInk.Tertiary, DoodleWeight.Outline, 2_600),
)

private fun offline(): List<DoodleMark> = listOf(
    // The plug.
    DoodleMark.Fill("M44 88 C53 87 61 87 70 86 C71 95 71 105 72 114 C63 115 55 115 46 116 C45 106 45 97 44 88 Z", DoodleInk.Paper, delayMs = 0),
    DoodleMark.Line(
        "M44 88 C53 87 61 87 70 86 C71 95 71 105 72 114 C63 115 55 115 46 116 C45 106 45 97 44 88",
        DoodleInk.Secondary, DoodleWeight.Outline, 100, long = true,
    ),
    DoodleMark.Line("M44 95 L30 95.5", DoodleInk.Secondary, DoodleWeight.Line, 650),
    DoodleMark.Line("M45 108 L31 108.5", DoodleInk.Secondary, DoodleWeight.Line, 750),
    // Its cable, cut halfway; the rest of it runs on into the note.
    DoodleMark.Line("M72 100 C86 100 90 82 104 84 C114 86 114 100 120 98", DoodleInk.Primary, DoodleWeight.Ribbon, 900, long = true),
    DoodleMark.Line("M142 92 C150 88 152 112 166 114 C176 116 180 120 190 122", DoodleInk.Primary, DoodleWeight.Ribbon, 1_500, long = true),
    DoodleMark.Fill("M190 124 a10 7.5 0 1 0 20 0 a10 7.5 0 1 0 -20 0 Z", DoodleInk.Secondary, delayMs = 2_000, rotationDegrees = -22f),
    DoodleMark.Line("M209 121 L208 76", DoodleInk.Secondary, DoodleWeight.Line, 2_100),
    DoodleMark.Line("M208 76 C220 80 226 90 220 102", DoodleInk.Secondary, DoodleWeight.Line, 2_350),
    // Sparks at the cut.
    DoodleMark.Line("M126 86 l-3 -9", DoodleInk.Tertiary, DoodleWeight.Outline, 2_550),
    DoodleMark.Line("M131 96 l6 -1", DoodleInk.Tertiary, DoodleWeight.Outline, 2_650),
    DoodleMark.Line("M136 104 l3 9", DoodleInk.Tertiary, DoodleWeight.Outline, 2_750),
)

private fun memories(): List<DoodleMark> = listOf(
    // An envelope behind (it arrives after the polaroid, so it reads as tucked under it).
    DoodleMark.Fill("M150 64 C177 66 203 70 230 72 C229 91 227 109 226 128 C199 126 173 124 146 122 C147 103 149 83 150 64 Z", DoodleInk.Paper, delayMs = 1_300),
    DoodleMark.Line(
        "M150 64 C177 66 203 70 230 72 C229 91 227 109 226 128 C199 126 173 124 146 122 C147 103 149 83 150 64",
        DoodleInk.Secondary, DoodleWeight.Outline, 1_400, long = true,
    ),
    DoodleMark.Line("M150 66 C163 77 177 88 190 98 C203 90 216 82 229 74", DoodleInk.Secondary, DoodleWeight.Outline, 1_800),
    // The polaroid, blank.
    DoodleMark.Fill(
        "M48 26 C85 23 121 21 158 18 C161 62 163 106 166 150 C129 153 93 155 56 158 C53 114 51 70 48 26 Z",
        DoodleInk.Paper, delayMs = 0,
    ),
    DoodleMark.Line("M48 26 C85 23 121 21 158 18 C161 62 163 106 166 150", DoodleInk.Secondary, DoodleWeight.Outline, 100, long = true),
    DoodleMark.Line("M166 150 C129 153 93 155 56 158 C53 114 51 70 48 26", DoodleInk.Secondary, DoodleWeight.Outline, 550, long = true),
    DoodleMark.Line(
        "M60 36 C89 34 119 32 148 30 C150 59 152 89 154 118 C125 120 95 122 66 124 C64 95 62 65 60 36",
        DoodleInk.Outline, DoodleWeight.Outline, 900, long = true,
    ),
    // A bit of tape, a glint in the empty photo, and a caret on the caption, waiting.
    DoodleMark.Fill("M88 13 L128 8 L130 24 L90 29 Z", DoodleInk.Outline, delayMs = 2_000),
    DoodleMark.Fill(doodleSparkle(Offset(126f, 58f), 10f), DoodleInk.Tertiary, delayMs = 2_150, rotationDegrees = 12f),
    DoodleMark.Line("M236 58 l8 -8", DoodleInk.Tertiary, DoodleWeight.Outline, 2_300),
    DoodleMark.Line("M242 74 l10 -2", DoodleInk.Tertiary, DoodleWeight.Outline, 2_400),
    DoodleMark.Caret("M76 131 L77 147", DoodleInk.Primary, DoodleWeight.Line, 2_500),
)

private fun emptyPlaylist(): List<DoodleMark> = listOf(
    // The cassette.
    DoodleMark.Fill(
        "M40 38 C98 36 156 34 214 32 C216 69 217 105 218 142 C160 144 102 146 44 148 C43 111 41 75 40 38 Z",
        DoodleInk.Paper, delayMs = 0,
    ),
    DoodleMark.Line("M40 38 C98 36 156 34 214 32 C216 69 217 105 218 142", DoodleInk.Secondary, DoodleWeight.Outline, 100, long = true),
    DoodleMark.Line("M218 142 C160 144 102 146 44 148 C43 111 41 75 40 38", DoodleInk.Secondary, DoodleWeight.Outline, 550, long = true),
    DoodleMark.Fill(doodleDot(52f, 48f, 2.4f), DoodleInk.Outline, delayMs = 900),
    DoodleMark.Fill(doodleDot(203f, 43f, 2.4f), DoodleInk.Outline, delayMs = 950),
    // Its label, blank but for the line a name would go on.
    DoodleMark.Line(
        "M58 52 C104 50 150 48 196 46 C197 63 197 80 198 98 C152 99 106 101 60 102 C59 85 59 69 58 52",
        DoodleInk.Secondary, DoodleWeight.Outline, 1_050, long = true,
    ),
    DoodleMark.Line("M72 80 C110 79 148 77 184 76", DoodleInk.Outline, DoodleWeight.Line, 1_550),
    // The window, its reels with no tape wound on them.
    DoodleMark.Line(
        "M90 112 C114 111 140 111 166 110 C167 116 167 122 168 128 C142 129 116 129 92 130 C91 124 91 118 90 112",
        DoodleInk.Secondary, DoodleWeight.Outline, 1_750,
    ),
    DoodleMark.Line(circle(110f, 120f, 6.5f), DoodleInk.Primary, DoodleWeight.Line, 2_050),
    DoodleMark.Line(circle(148f, 119.5f, 6.5f), DoodleInk.Primary, DoodleWeight.Line, 2_150),
    DoodleMark.Line("M80 147 L88 134 C118 133 146 133 174 132 L182 145", DoodleInk.Secondary, DoodleWeight.Outline, 2_300),
    DoodleMark.Line("M222 26 l8 -8", DoodleInk.Tertiary, DoodleWeight.Outline, 2_500),
    DoodleMark.Line("M228 42 l10 -2", DoodleInk.Tertiary, DoodleWeight.Outline, 2_600),
)

private fun elsewhere(): List<DoodleMark> = listOf(
    // A record half out of the left sleeve (behind it), on its way over.
    DoodleMark.Fill(doodleDot(106f, 88f, 26f), DoodleInk.Secondary, delayMs = 600),
    DoodleMark.Line(circle(106f, 88f, 17f), DoodleInk.Outline, DoodleWeight.Outline, 700),
    DoodleMark.Fill(doodleDot(106f, 88f, 6f), DoodleInk.Tertiary, delayMs = 800),
    DoodleMark.Fill(
        "M24 52 C52 49 78 47 106 44 C108 71 110 99 112 126 C85 129 57 131 30 134 C28 107 26 79 24 52 Z",
        DoodleInk.Paper, delayMs = 0,
    ),
    DoodleMark.Line(
        "M24 52 C52 49 78 47 106 44 C108 71 110 99 112 126 C85 129 57 131 30 134 C28 107 26 79 24 52",
        DoodleInk.Secondary, DoodleWeight.Outline, 100, long = true,
    ),
    // The friend's sleeve, three service dots on it.
    DoodleMark.Fill(
        "M150 40 C177 43 205 45 232 48 C230 75 228 103 226 130 C199 127 171 125 144 122 C146 95 148 67 150 40 Z",
        DoodleInk.Paper, delayMs = 950,
    ),
    DoodleMark.Line(
        "M150 40 C177 43 205 45 232 48 C230 75 228 103 226 130 C199 127 171 125 144 122 C146 95 148 67 150 40",
        DoodleInk.Secondary, DoodleWeight.Outline, 1_050, long = true,
    ),
    DoodleMark.Fill(doodleDot(171f, 86f, 4.5f), DoodleInk.Primary, delayMs = 1_550),
    DoodleMark.Fill(doodleDot(187f, 87f, 4.5f), DoodleInk.Secondary, delayMs = 1_650),
    DoodleMark.Fill(doodleDot(203f, 88f, 4.5f), DoodleInk.Tertiary, delayMs = 1_750),
    // Passed over, and passed back.
    DoodleMark.Line("M66 34 C96 12 146 10 186 28", DoodleInk.Primary, DoodleWeight.Ribbon, 1_900, long = true),
    DoodleMark.Line("M186 28 l-5 -9", DoodleInk.Primary, DoodleWeight.Ribbon, 2_400),
    DoodleMark.Line("M186 28 l-10 2", DoodleInk.Primary, DoodleWeight.Ribbon, 2_450),
    DoodleMark.Line("M194 144 C164 164 108 164 74 146", DoodleInk.Tertiary, DoodleWeight.Ribbon, 2_550, long = true),
    DoodleMark.Line("M74 146 l10 -1", DoodleInk.Tertiary, DoodleWeight.Ribbon, 3_050),
    DoodleMark.Line("M74 146 l4.5 9", DoodleInk.Tertiary, DoodleWeight.Ribbon, 3_100),
)

/**
 * The doodle for the landing page about links between Yoin and friends' music apps (owner 2026-12-02; the page is
 * on its own branch): drop it over the page's title, sized with [doodleSize].
 */
@Composable
internal fun ElsewhereDoodle(modifier: Modifier = Modifier) {
    EmptyStateDoodle(EmptyDoodle.Elsewhere, modifier)
}

/** A circle of [r] around ([cx], [cy]) as four cubics from the top, clockwise (drawn as one stroke). */
private fun circle(cx: Float, cy: Float, r: Float): String {
    val k = r * 0.552f
    return "M$cx ${cy - r} " +
        "C${cx + k} ${cy - r} ${cx + r} ${cy - k} ${cx + r} $cy " +
        "C${cx + r} ${cy + k} ${cx + k} ${cy + r} $cx ${cy + r} " +
        "C${cx - k} ${cy + r} ${cx - r} ${cy + k} ${cx - r} $cy " +
        "C${cx - r} ${cy - k} ${cx - k} ${cy - r} $cx ${cy - r}"
}

@Preview(name = "Empty-state doodles", showBackground = true, widthDp = 520)
@Composable
private fun EmptyDoodlesPreview() {
    YoinTheme {
        Surface {
            FlowRow(
                modifier = Modifier.padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                EmptyDoodle.entries.forEach { doodle ->
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        EmptyStateDoodle(doodle, Modifier.size(220.dp, 144.dp))
                        Text(doodle.name, style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
    }
}
