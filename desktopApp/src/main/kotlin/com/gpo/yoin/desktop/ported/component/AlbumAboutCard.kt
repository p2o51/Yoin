/*
 * Ported from app/src/main/java/com/gpo/yoin/ui/detail/AlbumAboutCard.kt and AlbumCredits.kt (Android): the album
 * About on the scrapbook paper — the credits line under the title, and the About piece after the opening: the
 * paragraph on a tertiary card (four lines, Read all), the newest question as its card when there's no paragraph, or
 * the dashed ✦ circle when the AI was asked and knew nothing. Changes: read only (the Mac has no AI; the rows come from
 * the phone through cloud sync, [com.gpo.yoin.desktop.data.AlbumAboutView]), so Read all opens the card in place,
 * with the questions under the paragraph, instead of the About sheet; no generating states; Apple Music's own notes
 * aren't read on the Mac yet; the dark-theme tone fix is a blend, not HCT.
 */
package com.gpo.yoin.desktop.ported.component

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.gpo.yoin.desktop.data.AlbumAboutView
import com.gpo.yoin.desktop.ported.theme.YoinContainerShapes
import com.gpo.yoin.desktop.ported.theme.YoinMotion
import com.gpo.yoin.desktop.res.Res
import com.gpo.yoin.desktop.res.album_about
import com.gpo.yoin.desktop.res.album_about_asked
import com.gpo.yoin.desktop.res.album_about_empty
import com.gpo.yoin.desktop.res.album_about_from_phone
import com.gpo.yoin.desktop.res.album_about_from_service
import com.gpo.yoin.desktop.res.album_about_read_all
import com.gpo.yoin.desktop.res.album_about_service_apple
import com.gpo.yoin.desktop.res.album_about_show_less
import com.gpo.yoin.desktop.res.album_released
import com.gpo.yoin.desktop.res.credit_first_released
import com.gpo.yoin.desktop.res.credit_label
import com.gpo.yoin.desktop.res.credit_mastering
import com.gpo.yoin.desktop.res.credit_mixing
import com.gpo.yoin.desktop.res.credit_producer
import com.gpo.yoin.desktop.res.credit_recorded
import com.gpo.yoin.desktop.res.credit_source
import com.gpo.yoin.desktop.res.credit_time_place
import com.gpo.yoin.shared.albumabout.AlbumAboutAsk
import com.gpo.yoin.shared.albumabout.AlbumCreditItem
import com.gpo.yoin.shared.albumabout.AlbumCreditLabels
import com.gpo.yoin.shared.albumabout.YoinAlbumAbout
import com.gpo.yoin.symbols.YoinSymbols
import org.jetbrains.compose.resources.stringResource

/** Test tags of the About on the scrapbook. */
object AlbumAboutTags {
    const val CREDITS = "albumabout.credits"
    const val RELEASED = "albumabout.released"
    const val CARD = "albumabout.card"
    const val READ_ALL = "albumabout.readall"
    const val EMPTY = "albumabout.empty"
    const val SERVICE = "albumabout.service"
}

/** Lines of the paragraph the paper shows; the rest is a click away (Android `AlbumAboutCardLines`). */
const val AlbumAboutCardLines = 4

/** The words the credits line is built with (Android `resourceAlbumCreditLabels`). */
@Composable
fun albumCreditLabels(): AlbumCreditLabels = AlbumCreditLabels(
    label = stringResource(Res.string.credit_label),
    producer = stringResource(Res.string.credit_producer),
    mastering = stringResource(Res.string.credit_mastering),
    mixing = stringResource(Res.string.credit_mixing),
    recorded = stringResource(Res.string.credit_recorded),
    source = stringResource(Res.string.credit_source),
    firstReleased = stringResource(Res.string.credit_first_released),
    // Kept in code: a resource can't hold the leading space of ", ".
    nameSeparator = if (java.util.Locale.getDefault().language == "zh") "、" else ", ",
    timeAndPlace = stringResource(Res.string.credit_time_place),
)

/**
 * Under the scrapbook's title: when the album came out ([releaseDate], the service's), then the credits line (Android
 * `AlbumCreditsLine`: the label from the service, producer · mastering · recorded … from the phone's About). Each is
 * left out when unknown, never a placeholder.
 */
@Composable
fun AlbumCreditsBlock(items: List<AlbumCreditItem>, releaseDate: String?, colors: ScrapbookColors, modifier: Modifier = Modifier) {
    val labels = albumCreditLabels()
    val dateText = items.firstNotNullOfOrNull { it.date }?.let { com.gpo.yoin.desktop.pages.releaseDateText(it) }
    val line = remember(items, labels, dateText) { YoinAlbumAbout.creditsLine(items, labels, dateText)?.text }
    val released = com.gpo.yoin.desktop.pages.releaseDateText(releaseDate)
    if (line == null && released == null) return
    val style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.5.sp, lineHeight = 1.5.em, letterSpacing = 0.sp)
    Column(modifier.widthIn(max = 560.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        released?.let { Text(stringResource(Res.string.album_released, it), style = style, color = colors.muted, modifier = Modifier.testTag(AlbumAboutTags.RELEASED)) }
        line?.let { Text(it, style = style, color = colors.muted, modifier = Modifier.testTag(AlbumAboutTags.CREDITS)) }
    }
}

/**
 * The About piece (Android `AlbumAboutCard`), after the opening and before the songs: what [view] holds, in Android's
 * forms. Nothing for an album the phone never asked about.
 */
@Composable
fun AlbumAboutPiece(view: AlbumAboutView, tilt: Float, modifier: Modifier = Modifier) {
    when (view.form) {
        AlbumAboutView.Form.CARD, AlbumAboutView.Form.ASK -> AboutCard(view, tilt, modifier)
        AlbumAboutView.Form.EMPTY -> EmptyAboutMark(modifier)
        AlbumAboutView.Form.NONE -> Unit
    }
}

@Composable
private fun AboutCard(view: AlbumAboutView, tilt: Float, modifier: Modifier) {
    val c = MaterialTheme.colorScheme
    // Android `albumAboutRoles`: in the dark a light tertiaryContainer (some seeds give one) is taken down to a deep
    // tone with a light ink, so the card doesn't glare off the dark paper (HCT there; a blend toward black here).
    val dark = c.surface.luminance() < 0.5f
    val glaring = dark && c.tertiaryContainer.luminance() > 0.2f
    val container = if (glaring) androidx.compose.ui.graphics.lerp(c.tertiaryContainer, androidx.compose.ui.graphics.Color.Black, 0.74f) else c.tertiaryContainer
    val ink = if (glaring) androidx.compose.ui.graphics.lerp(c.tertiaryContainer, androidx.compose.ui.graphics.Color.White, 0.55f) else c.onTertiaryContainer
    val content = view.content
    var open by remember(view) { mutableStateOf(false) }
    var overflowing by remember(view) { mutableStateOf(false) }
    // No paragraph: the newest question is the card (Android's Ask form); open, every question follows.
    val blurb = view.blurb
    val lead: AlbumAboutAsk? = if (blurb == null) content.asks.firstOrNull() else null
    val more = if (blurb == null) content.asks.drop(1) else content.asks
    val canOpen = overflowing || more.isNotEmpty() || open
    val paragraph = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.5.sp, lineHeight = 1.55.em)
    val labelStyle = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp)
    Column(
        modifier
            .wrapContentWidth(Alignment.Start)
            .widthIn(max = 560.dp)
            .scrapTilt(if (open) 0f else tilt)
            .clip(YoinContainerShapes.Card)
            .background(container)
            .testTag(AlbumAboutTags.CARD)
            .then(if (canOpen) Modifier.pointerHoverIcon(PointerIcon.Hand).clickable { open = !open } else Modifier)
            .animateContentSize(YoinMotion.spatialSpring())
            .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            // The sparkle marks generated text (the phone's AI's); Apple's own notes go without it and say whose they are.
            if (!view.fromService) {
                Icon(YoinSymbols.Sparkle, null, tint = ink, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(4.dp))
            }
            Text(stringResource(Res.string.album_about), style = labelStyle.copy(letterSpacing = 0.2.sp), color = ink)
            if (view.fromService) {
                Spacer(Modifier.width(10.dp))
                Text(
                    stringResource(Res.string.album_about_service_apple),
                    style = MaterialTheme.typography.labelMedium.copy(letterSpacing = 0.2.sp), color = ink.copy(alpha = 0.8f),
                    modifier = Modifier.testTag(AlbumAboutTags.SERVICE),
                )
            }
        }
        if (blurb != null) {
            Text(
                blurb, style = paragraph, color = ink,
                maxLines = if (open) Int.MAX_VALUE else AlbumAboutCardLines, overflow = TextOverflow.Ellipsis,
                onTextLayout = { if (!open) overflowing = it.hasVisualOverflow },
                modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
            )
        } else if (lead != null) {
            AskBlock(lead, open, ink, paragraph) { if (!open) overflowing = it }
        }
        if (open && more.isNotEmpty()) {
            if (blurb != null) {
                Text(stringResource(Res.string.album_about_asked), style = labelStyle, color = ink.copy(alpha = 0.8f), modifier = Modifier.padding(top = 14.dp))
            }
            more.forEach { AskBlock(it, open = true, ink, paragraph) {} }
        }
        if (open) {
            val sources = buildList {
                if (view.fromService) add(Res.string.album_about_from_service)
                if (!view.fromService || more.isNotEmpty()) add(Res.string.album_about_from_phone)
            }
            sources.forEachIndexed { i, source ->
                Text(
                    stringResource(source), style = MaterialTheme.typography.bodySmall,
                    color = ink.copy(alpha = 0.7f), modifier = Modifier.padding(top = if (i == 0) 12.dp else 2.dp),
                )
            }
        }
        if (canOpen) {
            Text(
                stringResource(if (open) Res.string.album_about_show_less else Res.string.album_about_read_all),
                style = labelStyle, color = ink, modifier = Modifier.padding(top = 6.dp).testTag(AlbumAboutTags.READ_ALL),
            )
        }
    }
}

/** One question and its answer (Android's Ask card text): the question in the label weight, the answer under it. */
@Composable
private fun AskBlock(
    ask: AlbumAboutAsk,
    open: Boolean,
    ink: androidx.compose.ui.graphics.Color,
    paragraph: androidx.compose.ui.text.TextStyle,
    onOverflow: (Boolean) -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        Text(
            ask.title ?: ask.question, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold), color = ink,
            maxLines = if (open) Int.MAX_VALUE else 2, overflow = TextOverflow.Ellipsis,
        )
        if (ask.title != null && open) {
            Text(ask.question, style = MaterialTheme.typography.bodySmall, color = ink.copy(alpha = 0.75f), modifier = Modifier.padding(top = 2.dp))
        }
        Text(
            ask.answer, style = paragraph, color = ink,
            maxLines = if (open) Int.MAX_VALUE else AlbumAboutCardLines - 1, overflow = TextOverflow.Ellipsis,
            onTextLayout = { onOverflow(it.hasVisualOverflow) },
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}

/**
 * Asked and nothing came back (Android `EmptyAboutMark`): a 48 dp dashed circle with the ✦ in the generated text's
 * tertiary. On the phone it opens the About sheet to try again; the Mac can't, so it says where to do it.
 */
@Composable
private fun EmptyAboutMark(modifier: Modifier) {
    val mark = MaterialTheme.colorScheme.tertiary
    com.gpo.yoin.desktop.shell.Tip(stringResource(Res.string.album_about_empty)) {
        Box(
            modifier
                .size(48.dp)
                .clip(CircleShape)
                .testTag(AlbumAboutTags.EMPTY)
                .drawBehind {
                    drawCircle(
                        mark, radius = size.minDimension / 2 - 1.dp.toPx(),
                        style = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 5.dp.toPx()))),
                    )
                },
            contentAlignment = Alignment.Center,
        ) {
            Icon(YoinSymbols.Sparkle, null, tint = mark, modifier = Modifier.size(20.dp))
        }
    }
}
