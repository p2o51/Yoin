package com.gpo.yoin.ui.detail

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.snap
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.gpo.yoin.R
import com.gpo.yoin.data.album.AlbumScrapbookAsk
import com.gpo.yoin.shared.albumabout.AlbumCreditItem
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.AboutPlaceholderLines
import com.gpo.yoin.ui.component.AboutReveal
import com.gpo.yoin.ui.component.AboutWorkingMark
import com.gpo.yoin.ui.component.aboutPresence
import com.gpo.yoin.ui.component.rememberAboutReducedMotion
import com.gpo.yoin.ui.component.dashedOutline
import com.gpo.yoin.ui.component.handPointer
import com.gpo.yoin.ui.component.seamFade
import com.gpo.yoin.ui.theme.YoinContainerShapes
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import hct.Hct

/*
 * The album About on the scrapbook paper (owner + Carbon 2026-11-25): the credits line under the title and
 * the editorial card after the opening. The sheet behind the card is AlbumAboutSheet.kt.
 */

/**
 * The album About card's roles: tertiary, like the Ask cards (51, 2026-11-25: what the listener writes and
 * what is objective or generated are two colours; stickies stay secondary, the review primary).
 */
@Immutable
internal data class AlbumAboutRoles(val container: Color, val content: Color, val mark: Color)

/**
 * The listener's own papers (review, album stickies, track notes): primary (51, 2026-11-25). [AlbumAboutRoles.mark]
 * is their ink, onPrimaryContainer, for time stamps, rails and mention pills on them.
 */
internal fun listenerPaperRoles(scheme: ColorScheme): AlbumAboutRoles =
    AlbumAboutRoles(container = scheme.primaryContainer, content = scheme.onPrimaryContainer, mark = scheme.onPrimaryContainer)

internal fun albumAboutRoles(scheme: ColorScheme): AlbumAboutRoles {
    val isDark = scheme.surface.luminance() < 0.5f
    if (isDark) {
        val hct = Hct.fromInt(scheme.tertiaryContainer.toArgb())
        if (hct.tone > DARK_ABOUT_MAX_CONTAINER_TONE) {
            return AlbumAboutRoles(
                container = Color(Hct.from(hct.hue, hct.chroma.coerceAtMost(DARK_ABOUT_MAX_CHROMA), DARK_ABOUT_CONTAINER_TONE).toInt()),
                content = Color(Hct.from(hct.hue, hct.chroma.coerceAtMost(DARK_ABOUT_INK_MAX_CHROMA), DARK_ABOUT_INK_TONE).toInt()),
                mark = Color(Hct.from(hct.hue, hct.chroma.coerceAtMost(DARK_ABOUT_MARK_MAX_CHROMA), DARK_ABOUT_MARK_TONE).toInt()),
            )
        }
    }
    return AlbumAboutRoles(
        container = scheme.tertiaryContainer,
        content = scheme.onTertiaryContainer,
        mark = scheme.tertiary,
    )
}

private const val DARK_ABOUT_MAX_CONTAINER_TONE = 45.0
private const val DARK_ABOUT_CONTAINER_TONE = 26.0
private const val DARK_ABOUT_MAX_CHROMA = 30.0
private const val DARK_ABOUT_INK_TONE = 90.0
private const val DARK_ABOUT_INK_MAX_CHROMA = 20.0
private const val DARK_ABOUT_MARK_TONE = 82.0
private const val DARK_ABOUT_MARK_MAX_CHROMA = 32.0

/*
 * On the card itself every mark (sparkle, label, Read all, dots) is in the card's own ink, onTertiaryContainer:
 * the tertiary mark is too faint on a cover's tertiaryContainer (device check 2026-11-25, dark theme), the
 * same reason the track sheet's Ask cards ink their pen and byline in their own content colour.
 */

/** Lines of the paragraph the paper shows; the rest is a tap away (owner: 3–4, so the page doesn't grow). */
internal const val AlbumAboutCardLines = 4

/** The credits line ([albumCreditsLine]); nothing at all when no item is known. */
@Composable
internal fun AlbumCreditsLine(items: List<AlbumCreditItem>, colors: ScrapbookColors, modifier: Modifier = Modifier) {
    val resources = LocalContext.current.resources
    val configuration = LocalConfiguration.current
    val line = remember(items, configuration) { albumCreditsLine(items, resources)?.text } ?: return
    Text(
        text = line,
        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.5.sp, lineHeight = 1.5.em, letterSpacing = 0.sp),
        color = colors.muted,
        modifier = modifier.widthIn(max = AlbumAboutCardMaxWidth).seamFade(),
    )
}

/**
 * The paragraph on a tertiary-role card, at most [AlbumAboutCardLines] lines with "Read all" when it runs
 * on. A tap opens [AlbumAboutSheet].
 *
 * Motion (51, 2026-11-28; the shared spec in AboutGenerating.kt): while the AI first writes it the card is
 * already its final size, its four lines held by shimmering placeholder lines and its ✦ turned into the
 * loading indicator's morph; the text then draws itself in. A card that turns up because the AI started on
 * it grows into the page, and the switch to the dashed ✦ circle or the Ask card (nothing known) crossfades
 * with the height on the spatial spring. [leaving] folds the card away (the first try failed and the piece
 * left the book) and then calls [onLeft].
 */
@Composable
internal fun AlbumAboutCard(
    piece: ScrapPiece.AlbumAbout,
    albumName: String,
    colors: ScrapbookColors,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leaving: Boolean = false,
    onLeft: () -> Unit = {},
    // Share as image (YOI-94): the glyph on the header, and a long-press's sheet. Null: neither.
    onShare: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
) {
    val reduced = rememberAboutReducedMotion()
    // Only a card the AI starts on while it is in view grows in; a cached one is simply there.
    val growIn = remember { piece.pending }
    val spatial = YoinMotion.defaultSpatialSpec<IntSize>(YoinMotionRole.Standard)
    AnimatedContent(
        targetState = piece,
        contentKey = { it.paperForm() },
        transitionSpec = {
            YoinMotion.fadeIn(YoinMotionRole.Standard) togetherWith YoinMotion.fadeOut(YoinMotionRole.Standard) using
                SizeTransform(clip = false) { _, _ -> if (reduced) snap() else spatial }
        },
        contentAlignment = Alignment.TopStart,
        modifier = modifier.aboutPresence(visible = !leaving, animateEnter = growIn, onGone = onLeft),
        label = "albumAboutForm",
    ) { shown ->
        when (shown.paperForm()) {
            AboutPaperForm.Ask -> {
                // No paragraph, but questions about the album: the newest as the Ask index card songs get.
                val ask = shown.asks.first()
                AskCard(
                    ask = AlbumScrapbookAsk(question = ask.question, title = ask.title, answer = ask.answer),
                    moreAsks = shown.asks.size - 1,
                    budget = ScrapbookRules.AnswerBudget,
                    tilt = shown.tilt,
                    colors = colors,
                    trackTitle = albumName,
                    onClick = onClick,
                    modifier = Modifier.wrapContentWidth(Alignment.Start).widthIn(max = AlbumAboutCardMaxWidth),
                )
            }
            AboutPaperForm.Empty -> EmptyAboutMark(colors = colors, onClick = onClick)
            AboutPaperForm.Card -> AboutParagraphCard(
                piece = shown,
                albumName = albumName,
                colors = colors,
                onClick = onClick,
                onShare = onShare,
                onLongClick = onLongClick,
            )
        }
    }
}

/** What the About piece looks like on the paper. */
private enum class AboutPaperForm { Card, Ask, Empty }

private fun ScrapPiece.AlbumAbout.paperForm(): AboutPaperForm = when {
    text != null || pending -> AboutPaperForm.Card
    asks.isNotEmpty() -> AboutPaperForm.Ask
    else -> AboutPaperForm.Empty
}

@Composable
private fun AboutParagraphCard(
    piece: ScrapPiece.AlbumAbout,
    albumName: String,
    colors: ScrapbookColors,
    onClick: () -> Unit,
    onShare: (() -> Unit)?,
    onLongClick: (() -> Unit)?,
) {
    val text = piece.text
    val description = stringResource(R.string.detail_scrap_cd_about, albumName, text.orEmpty())
    val readAll = stringResource(R.string.detail_scrap_cd_read_all)
    val shareLabel = stringResource(R.string.album_share_about)
    val haptics = rememberYoinHaptics()
    var overflowing by remember(text) { mutableStateOf(false) }
    Box(
        modifier = Modifier
            // The masonry hands a full-line piece the whole row: let go of that minimum first.
            .wrapContentWidth(Alignment.Start)
            .widthIn(max = AlbumAboutCardMaxWidth)
            .scrapLayer(piece.tilt, depth = 0.35f)
            .seamFade()
            .clip(YoinContainerShapes.Card)
            .background(colors.about)
            .semantics(mergeDescendants = true) { if (text != null) contentDescription = description }
            .handPointer(enabled = text != null)
            .combinedClickable(
                enabled = text != null,
                role = Role.Button,
                onClickLabel = readAll,
                onLongClickLabel = shareLabel.takeIf { onLongClick != null },
                onLongClick = onLongClick?.let { hold ->
                    {
                        haptics.performLongPress()
                        hold()
                    }
                },
                onClick = onClick,
            )
            .testTag(AlbumAboutCardTag)
            .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 14.dp),
    ) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                // The sparkle marks generated text; Apple's own notes go without it. While the AI writes, it is
                // the loading indicator's morph (the Ask bar's mark).
                if (!piece.fromService) {
                    AboutWorkingMark(working = text == null, color = colors.onAbout, size = AboutMarkSize) {
                        Icon(
                            imageVector = YoinSymbols.Sparkle,
                            contentDescription = null,
                            tint = colors.onAbout,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                    Spacer(Modifier.width(4.dp))
                }
                Text(
                    text = stringResource(R.string.detail_scrap_about),
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.2.sp),
                    color = colors.onAbout,
                )
                if (piece.fromService) {
                    // Apple Music's own notes say whose they are, on the paper too.
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = stringResource(R.string.settings_service_name_apple),
                        style = MaterialTheme.typography.labelMedium.copy(letterSpacing = 0.2.sp),
                        color = colors.onAbout.copy(alpha = 0.8f),
                    )
                }
            }
            val paragraphStyle = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.5.sp, lineHeight = 1.55.em)
            val readAllStyle = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp)
            AboutReveal(
                generating = text == null,
                placeholder = {
                    // The card's final size: four lines and the Read all line under them (a paragraph this long
                    // nearly always runs on), so nothing jumps when the text lands.
                    Column(modifier = Modifier.fillMaxWidth().padding(top = 6.dp)) {
                        AboutPlaceholderLines(
                            lines = AlbumAboutCardLines,
                            style = paragraphStyle,
                            color = colors.onAbout,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Text(
                            text = stringResource(R.string.detail_scrap_read_all),
                            style = readAllStyle,
                            color = Color.Transparent,
                            modifier = Modifier.padding(top = 6.dp).clearAndSetSemantics {},
                        )
                    }
                },
            ) {
                Column {
                    Text(
                        text = text.orEmpty(),
                        style = paragraphStyle,
                        color = colors.onAbout,
                        maxLines = AlbumAboutCardLines,
                        overflow = TextOverflow.Ellipsis,
                        onTextLayout = { overflowing = it.hasVisualOverflow },
                        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                    )
                    if (overflowing || piece.asks.isNotEmpty()) {
                        Text(
                            text = stringResource(R.string.detail_scrap_read_all),
                            style = readAllStyle,
                            color = colors.onAbout,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                    }
                }
            }
        }
        if (onShare != null && text != null) {
            // Over the header's end, in the card's own ink: the card keeps its size (YOI-94 A).
            AlbumShareGlyph(
                label = shareLabel,
                tint = colors.onAbout,
                onClick = onShare,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = 8.dp, y = (-12).dp)
                    .testTag(AlbumAboutShareGlyphTag),
            )
        }
    }
}

/** The ✦'s slot: room for the loading indicator's shapes while the AI writes. */
private val AboutMarkSize = 16.dp

/**
 * The album's About was asked for and came back empty: no card, only a 48dp dashed circle with the ✦ (the
 * blank review's pattern, in the generated text's tertiary). It opens the About sheet, where the AI can be
 * asked again or asked a question. No words of its own: TalkBack reads "About".
 */
@Composable
private fun EmptyAboutMark(colors: ScrapbookColors, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val about = stringResource(R.string.detail_scrap_about)
    Box(modifier = modifier, contentAlignment = Alignment.CenterStart) {
        Box(
            modifier = Modifier
                .seamFade()
                .size(48.dp)
                .clip(CircleShape)
                .dashedOutline(CircleShape, color = { colors.aboutMark }, width = 1.5.dp, gap = 5.dp)
                .handPointer()
                .clickable(role = Role.Button, onClick = onClick)
                .semantics { contentDescription = about },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = YoinSymbols.Sparkle,
                contentDescription = null,
                tint = colors.aboutMark,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

/** A card as wide as a reading column, never the whole tablet page. */
private val AlbumAboutCardMaxWidth = 560.dp
