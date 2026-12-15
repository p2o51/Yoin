package com.gpo.yoin.ui.nowplaying

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.gpo.yoin.R
import com.gpo.yoin.data.remote.ai.AiProvider
import com.gpo.yoin.shared.share.YoinShareCards
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.LocalSoftwareBitmaps
import com.gpo.yoin.ui.component.NoteMarkupText
import com.gpo.yoin.ui.component.ScoreEmblem
import com.gpo.yoin.ui.component.ScoreEmblemKind
import com.gpo.yoin.ui.component.ScoreEmblemSurface
import com.gpo.yoin.ui.component.markdownBoldAnnotatedString
import com.gpo.yoin.ui.component.rememberScoreEmblemColors
import com.gpo.yoin.ui.theme.GoogleSansFlex
import com.gpo.yoin.ui.theme.YoinContainerShapes

/*
 * YOI-94 design prototype (not wired to any entry yet): the album's About and the listener's album review as
 * share images, in the song share images' family (ShareCards.kt) — the same 360dp Card / 360 × 640 Story,
 * 24 padding, GSF rounded SemiBold for the hero, the Yoin mark at the foot and the sign at its end. About
 * reads tertiary (AI / objective text, ShareRole.Ai, opens on Mist), the review primary (the listener's own,
 * ShareRole.Own, opens on Soft), as their papers on the scrapbook do. Only the review renders draw them today.
 */

/** The album an image is about. */
@Immutable
internal data class AlbumShareAlbum(
    val title: String,
    val artist: String,
    val year: Int?,
    val coverArtUrl: String?,
)

/**
 * The album About as shared: the credits (the About sheet's receipt rows: label, value) and the paragraph,
 * cut to [albumAboutExcerpt]. [serviceName] set: the paragraph is the service's own notes (Apple Music), signed
 * with its name instead of the AI's.
 */
@Immutable
internal data class AlbumAboutShare(
    val album: AlbumShareAlbum,
    val credits: List<ShareCredit>,
    val paragraph: String?,
    val serviceName: String? = null,
    val aiProvider: AiProvider = AiProvider.Gemini,
)

/**
 * The listener's album review as shared: the score as the album page draws it (the emblem: the album rating,
 * else the track average; null draws none), the review (stored Markdown; null = the score alone) and when it
 * was written.
 */
@Immutable
internal data class AlbumReviewShare(
    val album: AlbumShareAlbum,
    val score: Double?,
    val scoreKind: ScoreEmblemKind,
    val trackRated: List<Boolean>,
    val review: String?,
    val writtenAt: Long?,
)

/** The most credits an About image lists (the rest stay on the page). */
internal const val AlbumAboutShareCredits = 4

/**
 * The longest paragraph an About image carries, in weighted characters (a CJK character counts 2): about 200
 * Chinese characters or 400 Latin ones, ten-odd lines on the 360dp card.
 */
internal const val AlbumAboutExcerptBudget = 400

/**
 * The About paragraph trimmed for an image: whole paragraphs while they fit [budget]; a first paragraph longer
 * than that ends at its last sentence inside the budget, or (no sentence ends past 40% of it) at the budget's
 * last word with "…". Markdown marks stay as written.
 */
internal fun albumAboutExcerpt(text: String, budget: Int = AlbumAboutExcerptBudget): String {
    val paragraphs = text.trim().split(Regex("""\n\s*\n|\n""")).map(String::trim).filter(String::isNotEmpty)
    if (paragraphs.isEmpty()) return ""
    val kept = mutableListOf<String>()
    var used = 0
    for (paragraph in paragraphs) {
        val weight = weightedLength(paragraph)
        if (used + weight <= budget) {
            kept += paragraph
            used += weight
        } else {
            if (kept.isEmpty()) kept += cutParagraph(paragraph, budget)
            break
        }
    }
    return kept.joinToString("\n\n")
}

private fun cutParagraph(paragraph: String, budget: Int): String {
    // The longest prefix within the budget.
    var used = 0
    var end = 0
    while (end < paragraph.length) {
        val w = charWeight(paragraph[end])
        if (used + w > budget) break
        used += w
        end++
    }
    val prefix = paragraph.substring(0, end)
    val sentenceEnd = prefix.indices.lastOrNull { i ->
        val c = prefix[i]
        val next = paragraph.getOrNull(i + 1)
        c in CjkSentenceEnds || (c in LatinSentenceEnds && (next == null || next.isWhitespace() || next in Closers))
    }
    if (sentenceEnd != null && weightedLength(prefix.substring(0, sentenceEnd + 1)) >= budget * 2 / 5) {
        var stop = sentenceEnd + 1
        while (stop < paragraph.length && paragraph[stop] in Closers) stop++
        return paragraph.substring(0, stop)
    }
    val wordEnd = prefix.lastIndexOf(' ').takeIf { it > prefix.length / 2 && prefix.none(::isCjk) } ?: prefix.length
    return prefix.substring(0, wordEnd).trimEnd(',', '，', '、', ';', '；', ':', '：', ' ') + "…"
}

private const val CjkSentenceEnds = "。！？…"
private const val LatinSentenceEnds = ".!?"
private const val Closers = "”’\"'）)」』"

private fun weightedLength(text: String): Int = text.sumOf(::charWeight)

private fun charWeight(c: Char): Int = if (isCjk(c)) 2 else 1

private fun isCjk(c: Char): Boolean {
    val block = Character.UnicodeBlock.of(c)
    return block == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS ||
        block == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS_EXTENSION_A ||
        block == Character.UnicodeBlock.CJK_SYMBOLS_AND_PUNCTUATION ||
        block == Character.UnicodeBlock.HALFWIDTH_AND_FULLWIDTH_FORMS ||
        block == Character.UnicodeBlock.HIRAGANA ||
        block == Character.UnicodeBlock.KATAKANA ||
        block == Character.UnicodeBlock.HANGUL_SYLLABLES
}

/** The album About image at its logical size in [format] and [tone] (About opens on Mist, as a song's About). */
@Composable
internal fun AlbumAboutShareImage(
    share: AlbumAboutShare,
    format: LyricsShareFormat,
    modifier: Modifier = Modifier,
    tone: ShareTone = ShareRole.Ai.defaultTone,
    exportLayer: GraphicsLayer? = null,
) {
    AlbumShareFrame(format, tone, ShareRole.Ai, modifier, exportLayer) { colors, story ->
        AlbumAboutBody(share, colors, story)
    }
}

/** The album review image at its logical size in [format] and [tone] (the listener's words open on Soft). */
@Composable
internal fun AlbumReviewShareImage(
    share: AlbumReviewShare,
    format: LyricsShareFormat,
    modifier: Modifier = Modifier,
    tone: ShareTone = ShareRole.Own.defaultTone,
    exportLayer: GraphicsLayer? = null,
) {
    AlbumShareFrame(format, tone, ShareRole.Own, modifier, exportLayer) { colors, story ->
        AlbumReviewBody(share, colors, story)
    }
}

/** As [ShareImage]: font scale 1, software covers, the format's size; a Story centres the card on the backdrop. */
@Composable
private fun AlbumShareFrame(
    format: LyricsShareFormat,
    tone: ShareTone,
    role: ShareRole,
    modifier: Modifier,
    exportLayer: GraphicsLayer?,
    body: @Composable (ShareCardColors, Boolean) -> Unit,
) {
    val density = LocalDensity.current
    CompositionLocalProvider(
        LocalDensity provides Density(density.density, fontScale = 1f),
        LocalSoftwareBitmaps provides true,
    ) {
        val colors = tone.colors(MaterialTheme.colorScheme, role)
        val logicalSize = when (format) {
            LyricsShareFormat.Card -> Modifier.width(LyricsCardDesignWidth)
            LyricsShareFormat.Story -> Modifier.size(LyricsStoryDesignSize)
        }
        Box(
            modifier = modifier
                .then(logicalSize)
                .testTag(ShareImageTag)
                .then(if (exportLayer != null) Modifier.recordForExport(exportLayer, format) else Modifier),
        ) {
            when (format) {
                LyricsShareFormat.Card -> Box(Modifier.fillMaxWidth().background(colors.card).padding(AlbumCardPadding)) {
                    body(colors, false)
                }
                LyricsShareFormat.Story -> Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(colors.backdrop)
                        .padding(horizontal = StoryHorizontalMargin, vertical = StoryVerticalMargin),
                    contentAlignment = Alignment.Center,
                ) {
                    ZoomToFit(maxZoom = YoinShareCards.storyMaxZoom(ShareLayout.AboutReceipt)) {
                        Box(
                            Modifier
                                .clip(YoinContainerShapes.Panel)
                                .background(colors.card)
                                .padding(AlbumCardPadding),
                        ) { body(colors, true) }
                    }
                }
            }
        }
    }
}

/**
 * About: the eyebrow (✦ 关于这张专辑), the album as the hero with its cover beside it (the song About's liner),
 * the credits as a dashed receipt, the paragraph, then the mark and who wrote it.
 */
@Composable
private fun AlbumAboutBody(share: AlbumAboutShare, colors: ShareCardColors, story: Boolean) {
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (share.serviceName == null) {
                        Icon(YoinSymbols.Sparkle, contentDescription = null, tint = colors.secondary, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(4.dp))
                    }
                    Text(
                        text = stringResource(R.string.album_share_about_eyebrow),
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = colors.secondary,
                    )
                }
                Text(
                    text = share.album.title,
                    style = lyricHeroStyle(if (share.album.title.length > 18) 26f else 32f, 1.12f),
                    color = colors.content,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 4.dp),
                )
                AlbumByline(share.album, colors, Modifier.padding(top = 6.dp))
            }
            Spacer(Modifier.width(16.dp))
            ShareCover(share.album.coverArtUrl, if (story) 84.dp else 76.dp, colors.content, shape = RoundedCornerShape(8.dp))
        }
        val credits = share.credits.take(AlbumAboutShareCredits)
        if (credits.isNotEmpty()) {
            Column(Modifier.padding(top = 16.dp)) {
                credits.forEachIndexed { i, credit ->
                    if (i > 0) DashedRule(color = colors.content.copy(alpha = 0.3f))
                    Row(verticalAlignment = Alignment.Top, modifier = Modifier.padding(vertical = 8.dp)) {
                        Text(
                            text = credit.label,
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.secondary,
                            modifier = Modifier.width(80.dp).padding(top = 2.dp, end = 12.dp),
                        )
                        Text(
                            text = markdownBoldAnnotatedString(credit.value),
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                            color = colors.content,
                            textAlign = TextAlign.End,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
        share.paragraph?.let(::albumAboutExcerpt)?.takeIf(String::isNotEmpty)?.let { paragraph ->
            Text(
                text = markdownBoldAnnotatedString(paragraph),
                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 15.sp, lineHeight = 23.sp),
                color = colors.content,
                modifier = Modifier.padding(top = if (credits.isEmpty()) 18.dp else 12.dp),
            )
        }
        Spacer(Modifier.height(24.dp))
        ShareFoot(colors, sign = { AboutSign(share, colors) })
    }
}

/** "✦ 由 Gemini 整理", or "来自 Apple Music" for the service's own notes. */
@Composable
private fun AboutSign(share: AlbumAboutShare, colors: ShareCardColors) {
    val service = share.serviceName
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (service == null) {
            Icon(YoinSymbols.Sparkle, contentDescription = null, tint = colors.secondary, modifier = Modifier.size(14.dp))
            Spacer(Modifier.width(4.dp))
        }
        Text(
            text = if (service == null) {
                YoinShareCards.aiSign(stringResource(R.string.np_share_ai_sign), stringResource(shareAiProviderName(share.aiProvider)))
            } else {
                stringResource(R.string.album_share_from_service, service)
            },
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Normal),
            color = colors.secondary,
            textAlign = TextAlign.End,
        )
    }
}

/** The artist, then the year, quieter. */
@Composable
private fun AlbumByline(album: AlbumShareAlbum, colors: ShareCardColors, modifier: Modifier = Modifier, style: TextStyle? = null) {
    val by = listOfNotNull(album.artist.takeIf(String::isNotBlank), album.year?.toString()).joinToString(" · ")
    if (by.isEmpty()) return
    Text(
        text = by,
        style = style ?: MaterialTheme.typography.bodyMedium,
        color = colors.secondary,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier,
    )
}

/**
 * The review: the cover with the score emblem hanging off its corner (the scrapbook's opening), the album beside
 * it, the listener's words at a note's size, then the mark and "写于 …". The score alone draws the cover and the
 * emblem larger; a review without a score draws no emblem (never the empty mould).
 */
@Composable
private fun AlbumReviewBody(share: AlbumReviewShare, colors: ShareCardColors, story: Boolean) {
    val review = share.review?.trim()?.takeIf(String::isNotEmpty)
    val scoreOnly = review == null
    val coverSize = when {
        scoreOnly -> 200.dp
        story -> 128.dp
        else -> 112.dp
    }
    val emblemSize = if (scoreOnly) 96.dp else 72.dp
    val hasEmblem = share.score != null && share.scoreKind != ScoreEmblemKind.Unrated
    Column(Modifier.fillMaxWidth()) {
        if (scoreOnly) {
            Box(Modifier.fillMaxWidth().padding(top = 8.dp), contentAlignment = Alignment.Center) {
                CoverWithScore(share, coverSize, emblemSize, hasEmblem, colors)
            }
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.fillMaxWidth().padding(top = if (hasEmblem) 36.dp else 20.dp),
            ) {
                Text(
                    text = share.album.title,
                    style = lyricHeroStyle(24f, 1.18f),
                    color = colors.content,
                    textAlign = TextAlign.Center,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
                AlbumByline(share.album, colors, Modifier.padding(top = 6.dp))
            }
        } else {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val gap = if (hasEmblem) emblemSize * 0.36f + 14.dp else 16.dp
                // The album's name keeps ReviewTitleMinWidth beside the cover: a story zoomed in lays the card out
                // narrower, and the cover gives way first.
                val cover = min(coverSize, maxWidth - gap - ReviewTitleMinWidth).coerceAtLeast(ReviewCoverMin)
                Row(verticalAlignment = Alignment.Top) {
                    CoverWithScore(share, cover, emblemSize, hasEmblem, colors)
                    Spacer(Modifier.width(gap))
                    Column(Modifier.weight(1f).padding(top = 2.dp)) {
                        Text(
                            text = share.album.title,
                            style = lyricHeroStyle(if (share.album.title.length > 16) 19f else 22f, 1.2f),
                            color = colors.content,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                        AlbumByline(share.album, colors, Modifier.padding(top = 4.dp), MaterialTheme.typography.bodySmall)
                    }
                }
            }
            NoteMarkupText(
                text = review,
                style = TextStyle(
                    fontFamily = GoogleSansFlex,
                    fontSize = reviewSizeSp(review).sp,
                    lineHeight = 1.42.em,
                    fontWeight = FontWeight.Normal,
                ),
                color = colors.content,
                mentionColor = colors.content,
                interactive = false,
                modifier = Modifier.padding(top = if (hasEmblem) 30.dp else 20.dp),
            )
        }
        Spacer(Modifier.height(24.dp))
        val writtenAt = share.writtenAt?.takeIf { review != null }
        ShareFoot(
            colors,
            sign = writtenAt?.let { at ->
                {
                    val locale = LocalConfiguration.current.locales[0]
                    Text(
                        text = stringResource(R.string.np_share_note_written, shareNoteDate(at, locale)),
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Normal),
                        color = colors.secondary,
                        textAlign = TextAlign.End,
                    )
                }
            },
        )
    }
}

/** A short review reads large, a long one at a note's size (as a Poster's lead, by length). */
private fun reviewSizeSp(review: String): Float {
    val weight = weightedLength(review)
    return when {
        weight <= 40 -> 24f
        weight <= 120 -> 21f
        else -> 18f
    }
}

/** The cover with the emblem hanging off its bottom-right corner, as page 2's opening draws it. */
@Composable
private fun CoverWithScore(share: AlbumReviewShare, coverSize: Dp, emblemSize: Dp, hasEmblem: Boolean, colors: ShareCardColors) {
    Box {
        ShareCover(share.album.coverArtUrl, coverSize, colors.content, shape = RoundedCornerShape(10.dp))
        if (hasEmblem) {
            ScoreEmblem(
                score = share.score,
                kind = share.scoreKind,
                trackRated = share.trackRated,
                colors = rememberScoreEmblemColors(share.album.coverArtUrl),
                size = emblemSize,
                surface = ScoreEmblemSurface.Artwork,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .offset(x = emblemSize * 0.36f, y = emblemSize * 0.36f),
            )
        }
    }
}

private val AlbumCardPadding = 24.dp

/** The least the album name gets beside the review's cover, and the least that cover shrinks to. */
private val ReviewTitleMinWidth = 132.dp
private val ReviewCoverMin = 72.dp
