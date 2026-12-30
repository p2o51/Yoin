package com.gpo.yoin.ui.nowplaying

import androidx.compose.animation.EnterExitState
import com.gpo.yoin.ui.component.handPointer
import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.res.Resources
import android.graphics.Bitmap
import android.os.Environment
import android.provider.MediaStore
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroup
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ButtonGroupScope
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.allowHardware
import com.gpo.yoin.R
import com.gpo.yoin.shared.share.ShareInk
import com.gpo.yoin.shared.share.ShareInkSource
import com.gpo.yoin.shared.share.ShareZoomSearch
import com.gpo.yoin.shared.share.YoinShareCards
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.heldWhile
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.theme.GoogleSansFlexRounded
import com.gpo.yoin.ui.theme.ProvideYoinMotionRole
import com.gpo.yoin.ui.theme.YoinArtworkShapes
import com.gpo.yoin.ui.theme.YoinContainerShapes
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import com.gpo.yoin.ui.theme.YoinShapeTokens
import com.gpo.yoin.ui.theme.YoinTheme
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The shapes a pick can be shared as (owner L6, 2026-10-05: spotoolfy's poster plus Spotify's story size): Card,
 * the image alone (spotoolfy's poster width, 720 × 2 px); Story, 9:16 with the image on a backdrop or as a poster.
 */
internal typealias LyricsShareFormat = com.gpo.yoin.shared.share.ShareFormat

/**
 * Whose words an image carries, which decides its colour role (owner 2026-11-25): the lyrics keep today's
 * pairings; About is AI / objective text and reads tertiary (as the app's Ask / About cards); a Note is the
 * listener's own and reads primary (as their album review). Its tones are [ShareRole.tones].
 */
internal typealias ShareRole = com.gpo.yoin.shared.share.ShareRole

/**
 * The image's colour pairings — spotoolfy's four poster styles, read from the playing palette (Now Playing's
 * theme is already the cover's), offered on every tab (owner 2026-11-26); About and Note add Paper (a white card,
 * the role as ink, in dark mode too). Each tab opens on its role's colour: About on Mist (tertiary), the lyrics
 * and a note on Soft (primary). The pairings are [YoinShareCards.toneColors].
 */
internal typealias ShareTone = com.gpo.yoin.shared.share.ShareTone

/** One tone's colours: the card, its text, its secondary text, the story's backdrop and the ink on it. */
internal data class ShareCardColors(
    val card: Color,
    val content: Color,
    val secondary: Color,
    val backdrop: Color,
    val onBackdrop: Color = content,
)

/**
 * [this] tone's colours for [role] from [scheme] ([YoinShareCards.toneColors]): the same on every tab, but for
 * [ShareTone.Paper], inked in the role's colour (a lyrics card asked for it draws [ShareTone.Mist]).
 */
internal fun ShareTone.colors(scheme: ColorScheme, role: ShareRole = ShareRole.Lyrics): ShareCardColors {
    fun resolve(ink: ShareInk): Color {
        val base = when (ink.source) {
            ShareInkSource.Primary -> scheme.primary
            ShareInkSource.OnPrimary -> scheme.onPrimary
            ShareInkSource.PrimaryContainer -> scheme.primaryContainer
            ShareInkSource.OnPrimaryContainer -> scheme.onPrimaryContainer
            ShareInkSource.Tertiary -> scheme.tertiary
            ShareInkSource.OnTertiary -> scheme.onTertiary
            ShareInkSource.TertiaryContainer -> scheme.tertiaryContainer
            ShareInkSource.OnTertiaryContainer -> scheme.onTertiaryContainer
            ShareInkSource.White -> PaperCard
        }
        return ink.tone?.let { tone -> Color(YoinShareCards.retone(base.toArgb(), tone)) } ?: base
    }
    val colors = YoinShareCards.toneColors(this, role)
    val content = resolve(colors.content)
    return ShareCardColors(
        card = resolve(colors.card),
        content = content,
        secondary = content.copy(alpha = CardSecondaryAlpha),
        backdrop = resolve(colors.backdrop),
        onBackdrop = resolve(YoinShareCards.onBackdrop(this, role)),
    )
}

/** Paper's card: white, whatever the theme. */
internal val PaperCard = Color.White

/** The role colour at its light-theme tone (T40), the same hue and chroma: Paper's ink in both themes. */
internal fun paperInk(role: Color): Color = Color(YoinShareCards.retone(role.toArgb(), YoinShareCards.paperInkTone))

/** The card's logical width; exported at [LyricsCardExportWidthPx]. */
internal val LyricsCardDesignWidth = YoinShareCards.cardDesignWidthDp.dp

/** The story's logical size; exported at [LyricsStoryExportWidthPx] × [LyricsStoryExportHeightPx]. */
internal val LyricsStoryDesignSize = DpSize(YoinShareCards.storyDesignWidthDp.dp, YoinShareCards.storyDesignHeightDp.dp)

/** spotoolfy's poster: 720 logical px at 2×. */
internal const val LyricsCardExportWidthPx = YoinShareCards.cardExportWidthPx

/** The common 9:16 story canvas. */
internal const val LyricsStoryExportWidthPx = YoinShareCards.storyExportWidthPx
internal const val LyricsStoryExportHeightPx = YoinShareCards.storyExportHeightPx

/**
 * The PNG's pixel size for content laid out at [laidOutWidthPx] ×
 * [laidOutHeightPx]: a fixed width per format (so the image doesn't depend
 * on the phone's density), the card's height following its content.
 */
internal fun lyricsShareExportSize(
    format: LyricsShareFormat,
    laidOutWidthPx: Float,
    laidOutHeightPx: Float,
): IntSize = YoinShareCards.exportSize(format, laidOutWidthPx, laidOutHeightPx).let { IntSize(it.width, it.height) }

/**
 * Uniform scale that fits a [childWidth] × [childHeight] layout into
 * [maxWidth] × [maxHeight] (px; [Constraints.Infinity] = unbounded) without
 * ever enlarging it.
 */
internal fun lyricsShareFitScale(
    childWidth: Int,
    childHeight: Int,
    maxWidth: Int,
    maxHeight: Int,
    // A preview on a wide sheet may draw larger than the image's logical size (it is not the PNG).
    maxScale: Float = 1f,
): Float = YoinShareCards.fitScale(childWidth, childHeight, maxWidth, maxHeight, maxScale)

/**
 * Gallery file name (spotoolfy: `lyrics_poster_<title>_<ms>`): "Yoin - <title> - <ms>.png" for every style
 * (lyrics, About, Note), the song title with the characters file systems refuse dropped, capped
 * ([YoinShareCards.fileTitle]).
 */
internal fun shareFileName(
    songTitle: String?,
    nowMs: Long,
    resources: Resources? = null,
): String {
    val title = YoinShareCards.fileTitle(songTitle)
    val stamp = nowMs.toString()
    return if (title.isEmpty()) {
        if (resources == null) {
            "Yoin $nowMs.png" // i18n-allow: LyricsShareCardTest asserts this name
        } else {
            resources.getString(R.string.np_share_file_untitled, stamp)
        }
    } else if (resources == null) {
        "Yoin - $title - $nowMs.png" // i18n-allow: LyricsShareCardTest asserts this name
    } else {
        resources.getString(R.string.np_share_file_named, title, stamp)
    }
}

/**
 * The lyrics' Classic image ([ShareLayout.LyricsClassic]) at its logical size, in the chosen [format] and
 * [tone] — [ShareImage] with a lyric pick, kept for the callers and tests that only know lines.
 */
@Composable
internal fun LyricsShareImage(
    format: LyricsShareFormat,
    tone: ShareTone,
    lines: List<LyricLine>,
    passageStarts: Set<Int> = emptySet(),
    showTranslation: Boolean,
    songTitle: String,
    artist: String,
    coverArtUrl: String?,
    modifier: Modifier = Modifier,
    exportLayer: GraphicsLayer? = null,
    layout: ShareLayout = ShareLayout.LyricsClassic,
) {
    ShareImage(
        content = ShareContent(
            song = ShareSong(songId = "", title = songTitle, artist = artist, coverArtUrl = coverArtUrl),
            lyrics = LyricsSharePick(lines, passageStarts, showTranslation),
        ),
        layout = layout,
        format = format,
        tone = tone,
        modifier = modifier,
        exportLayer = exportLayer,
    )
}

/**
 * The shareable card: the tone's container, cover + title + artist, the
 * picked lines in the rounded GSF cut the current lyric line uses, and the
 * Yoin mark. [shape]: rounded where it sits on the story's backdrop; the Card
 * format's PNG takes it square ([LyricsShareImage]).
 */
@Composable
internal fun LyricsShareCard(
    lines: List<LyricLine>,
    passageStarts: Set<Int> = emptySet(),
    showTranslation: Boolean,
    songTitle: String,
    artist: String,
    coverArtUrl: String?,
    modifier: Modifier = Modifier,
    colors: ShareCardColors = ShareTone.Soft.colors(MaterialTheme.colorScheme),
    shape: Shape = YoinContainerShapes.Panel,
    story: Boolean = false,
) {
    val context = LocalContext.current
    val lineStyle = lyricsCardLineStyle(lines)
    Column(
        modifier = modifier
            .testTag(LyricsShareCardTag)
            .clip(shape)
            .background(colors.card)
            .padding(24.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (coverArtUrl != null) {
                AsyncImage(
                    // Software bitmap: the card is exported through a graphics
                    // layer readback.
                    model = remember(coverArtUrl) {
                        ImageRequest.Builder(context)
                            .data(coverArtUrl)
                            .allowHardware(false)
                            .build()
                    },
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(44.dp)
                        .clip(YoinArtworkShapes.Thumb),
                )
                Spacer(modifier = Modifier.width(12.dp))
            }
            // Title + artist sit flush: one text cluster.
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = songTitle,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.content,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (artist.isNotBlank()) {
                    Text(
                        text = artist,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.secondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(20.dp))
        Column {
            lines.forEachIndexed { i, line ->
                // A skipped stretch of the song reads as a stanza break.
                val gap = when {
                    i == 0 -> 0.dp
                    i in passageStarts -> CardPassageGap
                    else -> CardLineGap
                }
                Column(modifier = Modifier.padding(top = gap)) {
                    Text(text = line.text, style = lineStyle, color = colors.content)
                    val translation = line.translation
                    if (showTranslation && !translation.isNullOrBlank()) {
                        Text(
                            text = translation,
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                            color = colors.content.copy(alpha = CardTranslationAlpha),
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                }
            }
        }
        Spacer(modifier = Modifier.height(24.dp))
        // The mark and "Yoin" (or the code); on a story the brand sits on the backdrop under the card.
        ShareFoot(colors, frame = if (story) ShareFrame.StoryCard else ShareFrame.Card)
    }
}

/** Fewer, shorter lines read large; a long pick steps the size down. */
@Composable
internal fun lyricsCardLineStyle(lines: List<LyricLine>): TextStyle =
    MaterialTheme.typography.titleLarge.copy(
        fontFamily = GoogleSansFlexRounded,
        fontWeight = FontWeight.SemiBold,
        fontSize = lyricsCardLineSize(lines),
        lineHeight = 1.3.em,
    )

/**
 * The picked lines' size on the 360dp card: a calm step down from the old
 * headline sizes (owner 2026-10-05: 28sp read "too big, odd" — about a dozen
 * Latin letters a line). Short picks 22sp, medium 19sp, long 17sp.
 */
internal fun lyricsCardLineSize(lines: List<LyricLine>): TextUnit =
    YoinShareCards.cardLineSizeSp(lines.map { it.text }).sp

/** Card / Story, as the NP tab group's pills. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun ShareFormatToggle(
    selected: LyricsShareFormat,
    onSelect: (LyricsShareFormat) -> Unit,
    modifier: Modifier = Modifier,
) {
    val cardLabel = stringResource(R.string.np_share_format_card)
    val storyLabel = stringResource(R.string.np_share_format_story)
    val interactions = remember { LyricsShareFormat.entries.associateWith { MutableInteractionSource() } }
    ProvideYoinMotionRole(role = YoinMotionRole.Standard) {
        ButtonGroup(
            overflowIndicator = { _ -> },
            modifier = modifier
                .fillMaxWidth()
                .height(44.dp),
            expandedRatio = ButtonGroupDefaults.ExpandedRatio,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LyricsShareFormat.entries.forEach { format ->
                customItem(
                    buttonGroupContent = {
                        LyricsShareFormatButton(
                            label = when (format) {
                                LyricsShareFormat.Card -> cardLabel
                                LyricsShareFormat.Story -> storyLabel
                            },
                            isSelected = format == selected,
                            interactionSource = interactions.getValue(format),
                            onClick = { onSelect(format) },
                            modifier = Modifier.weight(1f),
                        )
                    },
                    menuContent = { _ -> },
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ButtonGroupScope.LyricsShareFormatButton(
    label: String,
    isSelected: Boolean,
    interactionSource: MutableInteractionSource,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val container by animateColorAsState(
        targetValue = if (isSelected) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.primaryContainer
        },
        animationSpec = YoinMotion.defaultEffectsSpec(),
        label = "shareFormatContainer",
    )
    val content by animateColorAsState(
        targetValue = if (isSelected) {
            MaterialTheme.colorScheme.onPrimary
        } else {
            MaterialTheme.colorScheme.onPrimaryContainer
        },
        animationSpec = YoinMotion.defaultEffectsSpec(),
        label = "shareFormatContent",
    )
    FilledTonalButton(
        onClick = onClick,
        modifier = modifier
            .fillMaxHeight()
            .animateWidth(interactionSource)
            .semantics { selected = isSelected }
            .handPointer(),
        interactionSource = interactionSource,
        shape = YoinShapeTokens.Full,
        colors = ButtonDefaults.filledTonalButtonColors(
            containerColor = container,
            contentColor = content,
        ),
        elevation = null,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge.copy(
                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
            ),
        )
    }
}

/** [role]'s tones as swatches of the card colour; the picked one squares off and wears a check. */
@Composable
internal fun ShareToneSwatches(
    role: ShareRole,
    selected: ShareTone,
    onSelect: (ShareTone) -> Unit,
    modifier: Modifier = Modifier,
) {
    val softLabel = stringResource(R.string.np_cd_tone_soft)
    val deepLabel = stringResource(R.string.np_cd_tone_deep)
    val vividLabel = stringResource(R.string.np_cd_tone_vivid)
    val mistLabel = stringResource(R.string.np_cd_tone_mist)
    val paperLabel = stringResource(R.string.np_cd_tone_paper)
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = modifier.selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ShareTone.entries.forEach { tone ->
            // Only some tabs have the last tone: it fades in and out at the row's end.
            AnimatedVisibility(
                visible = tone in role.tones(),
                enter = YoinMotion.fadeIn(role = YoinMotionRole.Standard),
                exit = YoinMotion.fadeOut(role = YoinMotionRole.Standard),
                label = "shareTone",
            ) {
                val stays = transition.targetState != EnterExitState.PostExit
                LyricsCardToneSwatch(
                    colors = heldWhile(live = stays, value = tone.colors(scheme, role)),
                    label = when (tone) {
                        ShareTone.Soft -> softLabel
                        ShareTone.Deep -> deepLabel
                        ShareTone.Vivid -> vividLabel
                        ShareTone.Mist -> mistLabel
                        ShareTone.Paper -> paperLabel
                    },
                    // Paper is the lowest surface: a ring of its ink keeps it from vanishing into the sheet.
                    ring = tone == ShareTone.Paper,
                    selected = heldWhile(live = stays, value = tone == selected),
                    onClick = { onSelect(tone) },
                    modifier = if (stays) Modifier else Modifier.clearAndSetSemantics { },
                    enabled = stays,
                )
            }
        }
    }
}

@Composable
private fun LyricsCardToneSwatch(
    colors: ShareCardColors,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    ring: Boolean = false,
    enabled: Boolean = true,
) {
    val corner by animateDpAsState(
        targetValue = if (selected) SwatchSelectedCorner else SwatchSize / 2,
        animationSpec = YoinMotion.defaultSpatialSpec(role = YoinMotionRole.Expressive),
        label = "toneSwatchCorner",
    )
    Box(
        modifier = modifier
            .size(SwatchTouchSize)
            .handPointer(enabled = enabled)
            .selectable(
                selected = selected,
                enabled = enabled,
                interactionSource = null,
                indication = ripple(bounded = false, radius = SwatchTouchSize / 2),
                role = Role.RadioButton,
                onClick = onClick,
            )
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(SwatchSize)
                .drawBehind {
                    val radius = CornerRadius(corner.toPx().coerceAtLeast(0f))
                    drawRoundRect(color = colors.card, cornerRadius = radius)
                    if (ring) {
                        val stroke = SwatchRingWidth.toPx()
                        drawRoundRect(
                            color = colors.content,
                            topLeft = Offset(stroke / 2f, stroke / 2f),
                            size = Size(size.width - stroke, size.height - stroke),
                            cornerRadius = CornerRadius((radius.x - stroke / 2f).coerceAtLeast(0f)),
                            style = Stroke(width = stroke),
                        )
                    }
                },
        )
        AnimatedVisibility(
            visible = selected,
            enter = YoinMotion.fadeIn(role = YoinMotionRole.Standard) +
                YoinMotion.scaleIn(role = YoinMotionRole.Expressive, initialScale = 0.6f),
            exit = YoinMotion.fadeOut(role = YoinMotionRole.Standard) +
                YoinMotion.scaleOut(role = YoinMotionRole.Standard, targetScale = 0.6f),
        ) {
            Icon(
                imageVector = YoinSymbols.Check,
                contentDescription = null,
                tint = colors.content,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

/**
 * Lays the content out at its own size and scales it down — never up — to
 * fit the incoming bounds and [maxHeight]: a preview of exactly what will be
 * exported. Static content only (a placement-layer scale).
 */
internal fun Modifier.scaleDownToFit(
    maxHeight: Dp = Dp.Infinity,
    maxScale: Float = 1f,
): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(Constraints())
    val heightCap = if (maxHeight == Dp.Infinity) {
        constraints.maxHeight
    } else {
        min(constraints.maxHeight, maxHeight.roundToPx())
    }
    val scale = lyricsShareFitScale(placeable.width, placeable.height, constraints.maxWidth, heightCap, maxScale)
    val width = constraints.constrainWidth((placeable.width * scale).roundToInt())
    val height = constraints.constrainHeight((placeable.height * scale).roundToInt())
    layout(width, height) {
        placeable.placeWithLayer(0, 0) {
            scaleX = scale
            scaleY = scale
            transformOrigin = TransformOrigin(0f, 0f)
        }
    }
}

/**
 * Fills the incoming width and fits the incoming height by ZOOMING: [content] is laid out at width / zoom
 * (wider when zooming out, so lines wrap less; narrower when zooming in) and drawn back at `zoom`, the
 * largest zoom up to [maxZoom] whose height fits. A plain shrink would narrow the card to a sliver for a
 * long pick; this keeps it the frame's width. A story lets short content grow up to
 * [YoinShareCards.storyMaxZoom]. [fillHeight] stretches the content to the frame's height at that zoom
 * (a poster's foot sits at the bottom).
 *
 * No intrinsic measurements (owner device check 2026-11-25: a note's mention chip holds a SubcomposeLayout,
 * which can't answer them, and the story crashed): each layout pass measures the content once, at the zoom
 * being tried, with an unbounded height, and reports whether it fit to a [ZoomSearch]; the search moves to
 * the next zoom (another pass, a frame later) until it settles. Until then the content is drawn invisibly
 * — never at a zoom about to change — and always scaled to fit, so no line is ever cut.
 */
@Composable
internal fun ZoomToFit(
    maxZoom: Float,
    modifier: Modifier = Modifier,
    fillHeight: Boolean = false,
    content: @Composable () -> Unit,
) {
    val own = remember(maxZoom) { ZoomSearch(maxZoom) }
    val search = LocalStoryZoom.current?.search(maxZoom) ?: own
    // A static preview renders one frame: show the zoom being tried (scaled to fit) rather than nothing.
    val gate = !LocalInspectionMode.current
    Layout(content = content, modifier = modifier) { measurables, constraints ->
        val measurable = measurables.firstOrNull() ?: return@Layout layout(0, 0) {}
        if (!constraints.hasBoundedWidth || !constraints.hasBoundedHeight) {
            val placeable = measurable.measure(constraints)
            return@Layout layout(placeable.width, placeable.height) { placeable.place(0, 0) }
        }
        val frameWidth = constraints.maxWidth
        val frameHeight = constraints.maxHeight
        search.frame(frameWidth, frameHeight)
        val zoom = search.zoom
        val logicalWidth = (frameWidth / zoom).roundToInt()
        val minHeight = if (fillHeight) (frameHeight / zoom).toInt() else 0
        val placeable = measurable.measure(
            Constraints(minWidth = logicalWidth, maxWidth = logicalWidth, minHeight = minHeight),
        )
        search.measured(YoinShareCards.storyFits(placeable.height, zoom, frameHeight), placeable.height)
        // Even the furthest zoom can fall short (a pathological pick): shrink the rest.
        val scale = min(zoom, frameHeight.toFloat() / placeable.height)
        layout(
            constraints.constrainWidth((placeable.width * scale).roundToInt()),
            constraints.constrainHeight((placeable.height * scale).roundToInt()),
        ) {
            placeable.placeWithLayer(0, 0) {
                scaleX = scale
                scaleY = scale
                transformOrigin = TransformOrigin(0f, 0f)
                alpha = if (search.settled || !gate) 1f else 0f
            }
        }
    }
}

/**
 * One image's story zoom, shared by its copies in another tone: they lay out alike, so the new one is there at the
 * zoom already found instead of searching (invisibly) while it fades in.
 */
@Stable
internal class StoryZoom {
    private var found: Pair<Float, ZoomSearch>? = null

    val settled: Boolean get() = found?.second?.settled == true

    fun search(maxZoom: Float): ZoomSearch =
        found?.takeIf { it.first == maxZoom }?.second ?: ZoomSearch(maxZoom).also { found = maxZoom to it }
}

/** The zooms of one content's layouts, kept while its sheet is open: the preview and the thumbnail share theirs. */
@Stable
internal class StoryZooms {
    private val zooms = HashMap<ShareLayout, StoryZoom>()

    fun of(layout: ShareLayout): StoryZoom = zooms.getOrPut(layout) { StoryZoom() }
}

/** Null outside a share image: the content searches for itself. */
internal val LocalStoryZoom = staticCompositionLocalOf<StoryZoom?> { null }

/**
 * The zoom search ([ShareZoomSearch]: [maxZoom] first, then 1, then halvings of the bracket that fits), one
 * measurement a layout pass. Its zoom and settled flag are mirrored into snapshot state, so a step is a relayout.
 */
@Stable
internal class ZoomSearch(maxZoom: Float) {
    private val search = ShareZoomSearch(maxZoom)

    var zoom: Float by mutableFloatStateOf(search.zoom)
        private set
    var settled: Boolean by mutableStateOf(search.settled)
        private set

    /** The frame being fitted; a new size starts over. */
    fun frame(width: Int, height: Int) = sync { search.frame(width, height) }

    /** The content measured [height] tall at [zoom] and [fits] (or not); moves to the next zoom or settles. */
    fun measured(fits: Boolean, height: Int) = sync { search.measured(fits, height) }

    /** One step of the search for the zoom just tried. */
    fun report(fits: Boolean) = sync { search.report(fits) }

    private inline fun sync(step: () -> Unit) {
        step()
        if (zoom != search.zoom) zoom = search.zoom
        if (settled != search.settled) settled = search.settled
    }
}

/**
 * The zoom [ZoomSearch] settles on when [fits] answers at once (fits is monotonic: a smaller zoom is a
 * wider, shorter layout drawn smaller): [maxZoom] when even that fits; [LyricsStoryMinZoom] when nothing does.
 */
internal fun lyricsStoryZoom(maxZoom: Float = 1f, fits: (zoom: Float) -> Boolean): Float =
    YoinShareCards.storyZoom(maxZoom, fits)

/** Furthest a story zooms out: below this the type is too small to read on a phone. */
internal const val LyricsStoryMinZoom = YoinShareCards.storyMinZoom

/**
 * Records the content into [layer] at the format's export size (content
 * scaled up to it), then draws that same recording scaled back down — so the
 * preview and the PNG can't differ. Each axis is scaled to fill the export
 * exactly: the Card's height is rounded to whole pixels, and one uniform
 * scale left up to half a pixel of it undrawn — a see-through last row in
 * the PNG. The two scales differ by under a pixel over the image.
 */
internal fun Modifier.recordForExport(layer: GraphicsLayer, format: LyricsShareFormat): Modifier =
    drawWithContent {
        if (size.width <= 0f || size.height <= 0f) {
            drawContent()
            return@drawWithContent
        }
        val export = lyricsShareExportSize(format, size.width, size.height)
        val scaleX = export.width / size.width
        val scaleY = export.height / size.height
        layer.record(size = export) {
            scale(scaleX, scaleY, pivot = Offset.Zero) { this@drawWithContent.drawContent() }
        }
        scale(1f / scaleX, 1f / scaleY, pivot = Offset.Zero) { drawLayer(layer) }
    }

/** The layer's current recording as a bitmap; null before it has drawn once. */
internal suspend fun GraphicsLayer.exportImage(): ImageBitmap? = try {
    if (size.width <= 0 || size.height <= 0) null else toImageBitmap()
} catch (e: CancellationException) {
    throw e
} catch (_: Exception) {
    null
}

private fun ImageBitmap.toSoftwareBitmap(): Bitmap = asAndroidBitmap().let { raw ->
    if (raw.config == Bitmap.Config.HARDWARE) raw.copy(Bitmap.Config.ARGB_8888, false) else raw
}

/**
 * Writes [image] to the app cache and opens the system share sheet on it
 * (through the app's FileProvider — authority `<package>.fileprovider`,
 * paths in `res/xml/file_paths.xml`), with [caption] as the text for apps
 * that take one. False when anything fails.
 */
internal suspend fun shareImageFile(context: Context, image: ImageBitmap, caption: String?): Boolean = try {
    val uri = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, ShareCacheDir).apply { mkdirs() }
        dir.listFiles { file -> file.name.startsWith(ShareFilePrefix) }?.forEach(File::delete)
        val file = File(dir, "$ShareFilePrefix${System.currentTimeMillis()}.png")
        FileOutputStream(file).use { out -> image.toSoftwareBitmap().compress(Bitmap.CompressFormat.PNG, 100, out) }
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    }
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "image/png"
        putExtra(Intent.EXTRA_STREAM, uri)
        if (caption != null) putExtra(Intent.EXTRA_TEXT, caption)
        // ClipData lets the chooser preview the image and carries the grant.
        clipData = ClipData.newRawUri(null, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(send, null))
    true
} catch (e: CancellationException) {
    throw e
} catch (_: Exception) {
    false
}

/** Saves [image] as a PNG in Pictures/Yoin. False when anything fails. */
internal suspend fun saveImageToGallery(context: Context, image: ImageBitmap, displayName: String): Boolean =
    saveToGallery(context, displayName, "image/png") { out -> image.toSoftwareBitmap().compress(Bitmap.CompressFormat.PNG, 100, out) }

/**
 * What [write] writes, as a picture in Pictures/Yoin through MediaStore — the app's own
 * contribution, so no storage permission. False when anything fails (or [write] says so); a
 * half-written entry is removed.
 */
internal suspend fun saveToGallery(context: Context, displayName: String, mimeType: String, write: (OutputStream) -> Boolean): Boolean = try {
    withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, displayName)
            put(MediaStore.Images.Media.MIME_TYPE, mimeType)
            put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/$GalleryFolder")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val collection = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val uri = resolver.insert(collection, values) ?: return@withContext false
        try {
            val written = resolver.openOutputStream(uri)?.use(write) == true
            if (written) {
                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            } else {
                resolver.delete(uri, null, null)
            }
            written
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        }
    }
} catch (e: CancellationException) {
    throw e
} catch (_: Exception) {
    false
}

internal const val LyricsShareCardTag = "lyricsShareCard"

private const val ShareCacheDir = "shared"
private const val ShareFilePrefix = "yoin-share-"
private const val GalleryFolder = YoinShareCards.galleryFolder

/** Artist line on the card. */
internal const val CardSecondaryAlpha = YoinShareCards.secondaryAlpha

/** Translation lines on the card. */
internal const val CardTranslationAlpha = 0.76f

/** Between picked lines; a new passage (the pick skipped lines) opens a stanza-sized gap. */
private val CardLineGap = 6.dp
private val CardPassageGap = 20.dp

/** The story's card sits clear of the top / bottom chrome stories draw over the image. */
internal val StoryHorizontalMargin = YoinShareCards.storyMarginHorizontalDp.dp
internal val StoryVerticalMargin = YoinShareCards.storyMarginVerticalDp.dp

private val SwatchSize = 36.dp
private val SwatchTouchSize = 48.dp
private val SwatchSelectedCorner = 10.dp
private val SwatchRingWidth = 2.dp

private val PreviewLines = listOf(
    LyricLine(startMs = 1_000L, text = "A placeholder lyric line", translation = "一行占位歌词"),
    LyricLine(startMs = 4_000L, text = "And a second, slightly longer one"),
)

@Preview
@Composable
private fun LyricsShareCardPreview() {
    YoinTheme {
        LyricsShareCard(
            lines = PreviewLines,
            showTranslation = false,
            songTitle = "That's So True",
            artist = "Gracie Abrams",
            coverArtUrl = null,
        )
    }
}

@Preview(widthDp = 360, heightDp = 640)
@Composable
private fun LyricsShareStoryPreview() {
    YoinTheme {
        LyricsShareImage(
            format = LyricsShareFormat.Story,
            tone = ShareTone.Vivid,
            lines = PreviewLines,
            showTranslation = true,
            songTitle = "That's So True",
            artist = "Gracie Abrams",
            coverArtUrl = null,
        )
    }
}
