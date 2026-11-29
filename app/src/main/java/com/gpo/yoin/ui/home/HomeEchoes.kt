package com.gpo.yoin.ui.home

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gpo.yoin.R
import com.gpo.yoin.shared.echoes.EchoPickKind
import com.gpo.yoin.shared.release.CoverBandItem
import com.gpo.yoin.shared.release.YoinReleaseMarks
import com.gpo.yoin.ui.component.elasticPress
import com.gpo.yoin.ui.component.noRippleClickable
import com.gpo.yoin.ui.component.rememberExpressiveBackdropColors
import com.gpo.yoin.ui.component.seamFade
import com.gpo.yoin.ui.echoes.EchoCard
import com.gpo.yoin.ui.echoes.HomeEchoes
import com.gpo.yoin.ui.home.edit.homeEditCard
import com.gpo.yoin.ui.home.edit.homeEditInteractive
import kotlin.math.roundToInt

/*
 * Home's 回响 / Echoes (owner 2026-11-29; docs/design.md › 回响): on this day in years past, as a shelf. Off
 * until the user turns it on in Edit Home (it waits there badged "New"); on, it shows only on days with something
 * ([homeEchoesHasContent]). Every album stands on its cover-tinted Bun, Library's tile, with its label on the
 * shape's band above the cover ("Turns 3", "3 years ago") in the release kind's plain style: words, not a chip,
 * smaller than labelSmall, in a faded shade of the shape. A note or review adds its words beside the tile, on a
 * panel tinted toward the album's colour.
 */

/** Whether the section has anything to show today (an empty day leaves it out of the feed). */
internal fun homeEchoesHasContent(echoes: HomeEchoes?): Boolean = echoes != null && !echoes.copy.isEmpty

@Composable
internal fun EchoesSection(
    echoes: HomeEchoes,
    extractBackdropColors: Boolean,
    onCardClick: (EchoCard) -> Unit,
    frame: HomeFeedFrame,
    shelfScrollEnabled: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val cards = echoes.copy.cards
    val shelfRows = homeShelfRows()
    val shelfCell = homeShelfCellHeight()
    HomeShelf(
        title = stringResource(R.string.echoes_name),
        frame = frame,
        scrollEnabled = shelfScrollEnabled,
        cardWidth = homeShelfCoverSize(),
        cardCount = homeShelfColumnCount(cards.size),
        modifier = modifier,
    ) {
        homeShelfCards(cards, shelfRows, shelfCell, { "echoes:${it.key}" }) { index, card ->
            EchoShelfCard(
                card = card,
                coverUrl = echoes.coverUrls[card.key],
                extractBackdropColors = extractBackdropColors,
                onClick = { onCardClick(card) },
                modifier = Modifier.homeEditCard(index),
            )
        }
    }
}

@Composable
internal fun EchoShelfCard(
    card: EchoCard,
    coverUrl: String?,
    extractBackdropColors: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val size = homeShelfCoverSize()
    val words = card.words
    // The same read the backdrop makes (cached): the shape's colour, which the band label and the card take.
    val backdrop = rememberExpressiveBackdropColors(
        model = coverUrl,
        fallbackBaseColor = MaterialTheme.colorScheme.secondaryContainer,
        fallbackAccentColor = MaterialTheme.colorScheme.tertiaryContainer,
        enabled = extractBackdropColors,
    )
    val width = if (words != null) size + EchoWordsGap + EchoWordsWidth else size
    Column(
        modifier = modifier
            .width(width)
            .noRippleClickable(
                interactionSource = interactionSource,
                enabled = homeEditInteractive(),
                onClick = onClick,
            )
            .elasticPress(interactionSource),
    ) {
        Row(modifier = Modifier.height(size), horizontalArrangement = Arrangement.spacedBy(EchoWordsGap)) {
            Box(modifier = Modifier.size(size)) {
                WidgetBackdropArtwork(
                    model = coverUrl,
                    kind = WidgetShapeKind.Album,
                    contentDescription = card.title,
                    extractBackdropColors = extractBackdropColors,
                    interactionSource = interactionSource,
                    modifier = Modifier.fillMaxSize(),
                )
                EchoBandLabel(card.band, backdrop.baseColor, Modifier.fillMaxSize())
            }
            if (words != null) {
                EchoWords(card.detail, words, backdrop.baseColor, Modifier.width(EchoWordsWidth).fillMaxHeight())
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = card.title,
            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.seamFade(),
        )
        Text(
            text = if (card.kind == EchoPickKind.Listen) card.detail else card.subtitle,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.seamFade(),
        )
    }
}

/** A note's words beside its album: the panel's width and its gap to the tile. */
private val EchoWordsWidth = 148.dp
private val EchoWordsGap = 4.dp

/** The fraction of the tile the cover takes (WidgetBackdropArtwork's). */
private const val EchoCoverFraction = 0.72f

/**
 * [text] on the backdrop's band above the cover, placed by the release marks' own rule (:shared
 * YoinReleaseMarks.coverBand: start at the cover's start edge, slide toward the shape's top-start lobe only as
 * far as it needs, left out rather than cut) and styled as the release kind's plain label: no chip, a size under
 * labelSmall, white or black faded off the shape's [shape] colour.
 */
@Composable
private fun EchoBandLabel(text: String, shape: Color, modifier: Modifier = Modifier) {
    val ink = if (shape.luminance() > 0.45f) Color.Black.copy(alpha = 0.7f) else Color.White.copy(alpha = 0.86f)
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Layout(
        modifier = modifier,
        content = {
            Text(
                text = text,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, letterSpacing = 0.sp),
                color = ink,
                maxLines = 1,
                softWrap = false,
            )
        },
    ) { measurables, constraints ->
        val w = constraints.maxWidth
        val h = constraints.maxHeight
        val m = measurables.single()
        val band = (h * (1f - EchoCoverFraction)).roundToInt()
        val natural = m.maxIntrinsicWidth(band)
        val rule = YoinReleaseMarks.coverBand(
            width = w,
            height = h,
            coverFraction = EchoCoverFraction,
            stickerRoom = 0,
            gap = YoinReleaseMarks.bandGapDp.dp.roundToPx(),
            minTagWidth = YoinReleaseMarks.bandMinTagWidthDp.dp.roundToPx(),
            kind = CoverBandItem(natural, m.maxIntrinsicHeight(natural)),
            version = null,
            explicit = null,
        )
        val placed = rule.placed.firstOrNull()
        val placeable = placed?.let { m.measure(Constraints()) }
        layout(w, h) {
            if (placed != null && placeable != null) {
                val y = (rule.band - placeable.height) / 2
                placeable.place(if (rtl) w - placed.x - placeable.width else placed.x, y)
            }
        }
    }
}

/**
 * A note's or review's words, beside its album's tile: a tonal panel tinted toward the album's colour, joined to
 * the tile by its small start corners (the connected-group shape), the kind ("Review · 8.6") in primary over the
 * words in the user's type.
 */
@Composable
private fun EchoWords(detail: String, words: String, albumColor: Color, modifier: Modifier = Modifier) {
    val container = lerp(MaterialTheme.colorScheme.surfaceContainerHigh, albumColor, 0.16f)
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(topStart = 6.dp, bottomStart = 6.dp, topEnd = 20.dp, bottomEnd = 20.dp),
        color = container,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Column(modifier = Modifier.fillMaxSize().padding(horizontal = 10.dp, vertical = 6.dp)) {
            Text(
                text = detail,
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = words,
                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp, lineHeight = 17.sp),
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
