package com.gpo.yoin.ui.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.openin.MusicLinkMetadata
import com.gpo.yoin.data.openin.OpenInPrompt
import com.gpo.yoin.data.openin.OpenInTarget
import com.gpo.yoin.shared.openin.YoinMusicLink
import com.gpo.yoin.shared.openin.YoinMusicLinkKind
import com.gpo.yoin.shared.openin.YoinMusicLinkService
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.seamFade
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.MotionProfile
import com.gpo.yoin.ui.nowplaying.DoodleDrawing
import com.gpo.yoin.ui.nowplaying.DoodleInk
import com.gpo.yoin.ui.nowplaying.DoodleMark
import com.gpo.yoin.ui.nowplaying.NoteDoodleViewBoxHeight
import com.gpo.yoin.ui.nowplaying.NoteDoodleViewBoxWidth
import com.gpo.yoin.ui.openin.OpenInCardBody
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import com.gpo.yoin.ui.theme.YoinMotionSpeed
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

/*
 * The top of Settings › Smart assist (智慧辅助, prototype 2026-12-02). Two options for the owner to compare:
 * A [AssistHeader.Doodle]: a hand-drawn doodle in the Note empty state's hand (same engine, inks and springs);
 * B [AssistHeader.Scenes]: a calm band that loops through what assist is for, one scene at a time, each
 * drawn with the app's own pieces (the clipboard card, the translation unroll).
 */

internal enum class AssistHeader { Doodle, Scenes }

/** Which header the page shows; the prototype's renders set it, the app uses the doodle. */
internal val LocalAssistHeader = staticCompositionLocalOf { AssistHeader.Doodle }

@Composable
internal fun SmartAssistHeader(modifier: Modifier = Modifier, style: AssistHeader = LocalAssistHeader.current) {
    when (style) {
        AssistHeader.Doodle -> AssistDoodleHeader(modifier)
        AssistHeader.Scenes -> AssistScenesHeader(modifier)
    }
}

// ── A: the doodle ──────────────────────────────────────────────────────

/**
 * A lyric sheet with a translation under each line and a sparkle at its corner; a ribbon pulled out of the
 * sheet loops once (the link) and lands as a note. Draws itself, then rests, like the Note doodles. The caption
 * under it is the page's one line of explanation.
 */
@Composable
private fun AssistDoodleHeader(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.fillMaxWidth().testTag(AssistHeaderTag),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            val width = minOf(maxWidth * 0.78f, 300.dp)
            val marks = remember { assistDoodleMarks() }
            DoodleDrawing(
                marks = marks,
                viewBoxWidth = NoteDoodleViewBoxWidth,
                modifier = Modifier
                    .size(width, width * (NoteDoodleViewBoxHeight / NoteDoodleViewBoxWidth))
                    .clearAndSetSemantics {},
            )
        }
        HeaderCaption(stringResource(R.string.settings_assist_caption))
    }
}

// Coordinates in the Note doodles' 260 × 170 box.
private fun assistDoodleMarks(): List<DoodleMark> = listOf(
    // The lyric sheet, tilted like the Note's sticky note.
    DoodleMark.Fill("M30 34 L142 24 L150 138 L40 148 Z", DoodleInk.Paper, delayMs = 0),
    DoodleMark.Line("M30 34 L142 24 L150 138 L128 140", DoodleInk.Secondary, width = 2.4f, delayMs = 100, long = true),
    DoodleMark.Line("M128 140 L40 148 L30 34", DoodleInk.Secondary, width = 2.4f, delayMs = 500, long = true),
    DoodleMark.Line("M128 140 C130 130 134 124 149 121", DoodleInk.Secondary, width = 2.4f, delayMs = 850),
    // Two lyric lines, each with its translation under it (thinner, the tertiary ink).
    DoodleMark.Line("M48 58 C72 54 100 57 126 51", DoodleInk.Primary, width = 3f, delayMs = 1_000),
    DoodleMark.Line("M50 71 C64 69 80 71 98 68", DoodleInk.Tertiary, width = 2.2f, delayMs = 1_250),
    DoodleMark.Line("M50 94 C76 90 102 93 130 87", DoodleInk.Primary, width = 3f, delayMs = 1_450),
    DoodleMark.Line("M52 107 C66 105 84 107 104 104", DoodleInk.Tertiary, width = 2.2f, delayMs = 1_700),
    // The sparkle at the sheet's corner pops in.
    DoodleMark.Fill(
        "M156 8 C157.6 16.4 159.6 18.4 168 20 C159.6 21.6 157.6 23.6 156 32 C154.4 23.6 152.4 21.6 144 20 " +
            "C152.4 18.4 154.4 16.4 156 8 Z",
        DoodleInk.Tertiary, delayMs = 1_900, rotationDegrees = 12f,
    ),
    DoodleMark.Fill("M174 38 a3.5 3.5 0 1 0 7 0 a3.5 3.5 0 1 0 -7 0 Z", DoodleInk.Primary, delayMs = 2_050),
    // The ribbon: out of the sheet, one loop (the link), down into a note.
    DoodleMark.Line(
        "M150 98 C164 100 170 80 182 76 C196 72 202 90 192 98 C182 106 174 88 186 78 C198 68 214 76 214 92 L214 104",
        DoodleInk.Primary, width = 3.2f, delayMs = 2_100, long = true,
    ),
    DoodleMark.Fill(
        "M196 122 a10 7.5 0 1 0 20 0 a10 7.5 0 1 0 -20 0 Z",
        DoodleInk.Secondary, delayMs = 3_000, rotationDegrees = -22f,
    ),
    DoodleMark.Line("M215 119 L214 104", DoodleInk.Secondary, width = 3f, delayMs = 3_050),
    DoodleMark.Line("M232 70 l8 -8", DoodleInk.Tertiary, width = 2.4f, delayMs = 3_250),
    DoodleMark.Line("M238 86 l10 -2", DoodleInk.Tertiary, width = 2.4f, delayMs = 3_350),
)

// ── B: the scenes ──────────────────────────────────────────────────────

private enum class AssistScene { Link, Lyrics, About, Home }

/**
 * One scene at a time on a quiet band: the clipboard card reads a copied link into a song; a lyric line
 * unrolls its translation; a question about the song gets its answer; Home says hello. Each plays its own
 * small beat, stays a moment, then gives way: the scene and its caption lift and fade, and only then does the
 * next rise in on the spatial spring (fade-through: two scenes never overlap). Loops. Reduced motion: no loop, the first scene at rest.
 * Decorative for accessibility: the rows below say the same.
 */
@Composable
private fun AssistScenesHeader(modifier: Modifier = Modifier) {
    val still = LocalInspectionMode.current || LocalMotionProfile.current == MotionProfile.AdaptiveReduced
    var index by remember { mutableIntStateOf(0) }
    val shown = remember { MutableTransitionState(true) }
    LaunchedEffect(still) {
        if (still) return@LaunchedEffect
        while (true) {
            delay(SceneDwellMs - SceneSwapMs)
            shown.targetState = false
            snapshotFlow { shown.isIdle && !shown.currentState }.first { it }
            index = (index + 1) % AssistScene.entries.size
            shown.targetState = true
            delay(SceneSwapMs)
        }
    }
    val scene = AssistScene.entries[index]
    Column(
        modifier = modifier.fillMaxWidth().testTag(AssistHeaderTag).clearAndSetSemantics {},
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(SceneBandHeight)
                .background(MaterialTheme.colorScheme.surfaceContainerLow, RoundedCornerShape(28.dp)),
            contentAlignment = Alignment.Center,
        ) {
            SceneStage(shown = shown, scene = scene, still = still)
        }
        // The caption keeps its line while it fades (the rows under the header never move).
        val captionAlpha by animateFloatAsState(
            targetValue = if (shown.targetState) 1f else 0f,
            animationSpec = if (shown.targetState) YoinMotion.defaultEffectsSpec() else YoinMotion.fastEffectsSpec(),
            label = "assistCaption",
        )
        HeaderCaption(
            text = stringResource(
                when (scene) {
                    AssistScene.Link -> R.string.assist_scene_link_caption
                    AssistScene.Lyrics -> R.string.assist_scene_lyrics_caption
                    AssistScene.About -> R.string.assist_scene_about_caption
                    AssistScene.Home -> R.string.assist_scene_home_caption
                },
            ),
            modifier = Modifier.graphicsLayer { alpha = captionAlpha },
        )
    }
}

/** The band's scene, coming and going with [shown]; outside the header's Column so it is not its child. */
@Composable
private fun SceneStage(shown: MutableTransitionState<Boolean>, scene: AssistScene, still: Boolean) {
    AnimatedVisibility(
        visibleState = shown,
        enter = YoinMotion.slideInVertically(role = YoinMotionRole.Standard) { it / 6 } +
            YoinMotion.fadeIn(role = YoinMotionRole.Standard),
        exit = YoinMotion.slideOutVertically(role = YoinMotionRole.Standard, speed = YoinMotionSpeed.Fast) {
            -it / 10
        } + YoinMotion.fadeOut(role = YoinMotionRole.Standard, speed = YoinMotionSpeed.Fast),
        label = "assistScene",
    ) {
        // Keyed so each scene plays its own beat from the start when it comes in.
        key(scene) {
            Box(Modifier.padding(horizontal = 20.dp).widthIn(max = 420.dp), contentAlignment = Alignment.Center) {
                when (scene) {
                    AssistScene.Link -> LinkScene(still)
                    AssistScene.Lyrics -> LyricsScene(still)
                    AssistScene.About -> AboutScene(still)
                    AssistScene.Home -> HomeScene(still)
                }
            }
        }
    }
}

/** A beat inside a scene: false until [delayMs] after the scene comes in (true at once when [still]). */
@Composable
private fun rememberBeat(delayMs: Long, still: Boolean): Boolean {
    var on by remember { mutableStateOf(still) }
    LaunchedEffect(Unit) {
        if (on) return@LaunchedEffect
        delay(delayMs)
        on = true
    }
    return on
}

/** The clipboard card as the app shows it: "Spotify link in clipboard", then the song once it's read. */
@Composable
private fun LinkScene(still: Boolean) {
    val read = rememberBeat(LinkReadMs, still)
    val prompt = remember(read) {
        OpenInPrompt(
            serial = 1,
            link = YoinMusicLink(
                YoinMusicLinkService.Spotify,
                YoinMusicLinkKind.Track,
                "4uLU6hMCjMI75M1A2tKUQC",
                storefront = null,
                url = "https://open.spotify.com/track/4uLU6hMCjMI75M1A2tKUQC",
            ),
            target = OpenInTarget.Hit("demo", "Spotify", MediaId.PROVIDER_SPOTIFY),
            metadata = if (read) MusicLinkMetadata(YoinMusicLinkKind.Track, "Slow Light", "Mira Sol") else null,
        )
    }
    OpenInCardBody(
        prompt = prompt,
        currentProvider = MediaId.PROVIDER_SPOTIFY,
        menuOpen = false,
        onMenuOpenChange = {},
        onAccept = {},
        onAcceptProfile = {},
        onDismiss = {},
        modifier = Modifier.width(SceneCardWidth),
    )
}

/** Two lyric lines; under each, its translation unrolls with the lyrics page's own motion. */
@Composable
private fun LyricsScene(still: Boolean) {
    val first = rememberBeat(LyricsFirstMs, still)
    val second = rememberBeat(LyricsSecondMs, still)
    Column(modifier = Modifier.width(SceneCardWidth), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        LyricWithTranslation(
            line = stringResource(R.string.assist_scene_lyric_1),
            translation = stringResource(R.string.assist_scene_lyric_1_translation),
            shown = first,
            current = true,
        )
        LyricWithTranslation(
            line = stringResource(R.string.assist_scene_lyric_2),
            translation = stringResource(R.string.assist_scene_lyric_2_translation),
            shown = second,
            current = false,
        )
    }
}

@Composable
private fun LyricWithTranslation(line: String, translation: String, shown: Boolean, current: Boolean) {
    val ink = MaterialTheme.colorScheme.onSurface.copy(alpha = if (current) 1f else 0.45f)
    Column {
        Text(
            text = line,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
            color = ink,
            maxLines = 1,
        )
        AnimatedVisibility(visible = shown, enter = YoinMotion.translationEnter(), exit = YoinMotion.translationExit()) {
            Text(
                text = translation,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = if (current) 1f else 0.6f),
                maxLines = 1,
            )
        }
    }
}

/** A question about the song, then the answer under a sparkle. */
@Composable
private fun AboutScene(still: Boolean) {
    val answered = rememberBeat(AboutAnswerMs, still)
    Column(modifier = Modifier.width(SceneCardWidth), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = stringResource(R.string.assist_scene_about_question),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier
                .align(Alignment.End)
                .background(MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(20.dp))
                .padding(horizontal = 14.dp, vertical = 8.dp),
        )
        AnimatedVisibility(
            visible = answered,
            enter = YoinMotion.expandVertically(role = YoinMotionRole.Standard, expandFrom = Alignment.Top) +
                YoinMotion.fadeIn(role = YoinMotionRole.Standard),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(
                    imageVector = YoinSymbols.Sparkle,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.size(20.dp),
                )
                Text(
                    text = stringResource(R.string.assist_scene_about_answer),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 3,
                )
            }
        }
    }
}

/** Home's greeting arriving under a sparkle. */
@Composable
private fun HomeScene(still: Boolean) {
    val greeted = rememberBeat(HomeGreetMs, still)
    Column(
        modifier = Modifier.width(SceneCardWidth),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            imageVector = YoinSymbols.LightMode,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.tertiary,
            modifier = Modifier.size(24.dp),
        )
        AnimatedVisibility(
            visible = greeted,
            enter = YoinMotion.slideInVertically(role = YoinMotionRole.Expressive) { it / 3 } +
                YoinMotion.fadeIn(role = YoinMotionRole.Standard),
        ) {
            Text(
                text = stringResource(R.string.assist_scene_home_greeting),
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
            )
        }
    }
}

@Composable
private fun HeaderCaption(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        maxLines = 2,
        modifier = modifier.fillMaxWidth().padding(horizontal = 8.dp).seamFade(),
    )
}

/** Test tag of the header (renders crop to it). */
internal const val AssistHeaderTag = "assist-header"

private val SceneBandHeight: Dp = 200.dp
private val SceneCardWidth: Dp = 320.dp

/** How long each scene stays before the next one comes in (its own beat plays inside). */
internal const val SceneDwellMs = 3_200L
/** About how long a change takes: the next scene's dwell starts once it has come in. */
private const val SceneSwapMs = 450L
private const val LinkReadMs = 1_000L
private const val LyricsFirstMs = 500L
private const val LyricsSecondMs = 1_100L
private const val AboutAnswerMs = 900L
private const val HomeGreetMs = 400L
