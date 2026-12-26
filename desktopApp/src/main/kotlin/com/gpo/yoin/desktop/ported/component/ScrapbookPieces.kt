/*
 * Ported from app/src/main/java/com/gpo/yoin/ui/detail/AlbumScrapbookPage.kt (Ticket, TrackCluster's
 * notes clipping, stickyFoldPath) and ui/detail/AlbumScrapbookNotes.kt (Sticky, DashedSticky), Android.
 * Changes: notes read through [NoteMarkupText] (mentions as pills that open, light Markdown, to-dos that tick), no Ask /
 * About cards or fact tags; right-click menus and in-place editing instead of long-press sheets (the host passes the
 * gestures in); tilts still come from :shared ScrapbookTilt so both apps lean alike.
 */
package com.gpo.yoin.desktop.ported.component

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gpo.yoin.desktop.notes.NoteMarkupText
import com.gpo.yoin.desktop.ported.theme.YoinMotion
import com.gpo.yoin.ui.theme.withTabularFigures
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.ratingLabel

/** The scrapbook's inks, from the album's tinted scheme. */
data class ScrapbookColors(
    val paper: Color,
    val dots: Color,
    val sticky: Color,
    val onSticky: Color,
    val stickyFold: Color,
    val ticket: Color,
    val onTicket: Color,
    val ticketNow: Color,
    val onTicketNow: Color,
    val ink: Color,
    val onInk: Color,
    val clipping: Color,
    val onClipping: Color,
    val muted: Color,
    val outline: Color,
)

@Composable
fun scrapbookColors(): ScrapbookColors {
    val c = MaterialTheme.colorScheme
    return ScrapbookColors(
        paper = c.surfaceContainerLow,
        dots = c.outlineVariant.copy(alpha = 0.55f),
        sticky = c.primaryContainer,
        onSticky = c.onPrimaryContainer,
        stickyFold = c.primary.copy(alpha = 0.22f),
        ticket = c.surfaceContainerHighest,
        onTicket = c.onSurface,
        ticketNow = c.secondaryContainer,
        onTicketNow = c.onSecondaryContainer,
        ink = c.primary,
        onInk = c.onPrimary,
        clipping = c.surfaceContainerHigh,
        onClipping = c.onSurface,
        muted = c.onSurfaceVariant,
        outline = c.outline,
    )
}

/** A piece's lean, around its centre, with a little depth (Android scrapLayer). */
fun Modifier.scrapTilt(degrees: Float) = graphicsLayer { rotationZ = degrees }

/** Dot paper behind the scrapbook (prototype .sb dotted paper). */
fun Modifier.dotPaper(color: Color, step: androidx.compose.ui.unit.Dp = 14.dp) = drawBehind {
    val s = step.toPx()
    val r = 1.dp.toPx()
    var y = s / 2
    while (y < size.height) {
        var x = s / 2
        while (x < size.width) {
            drawCircle(color, r, Offset(x, y))
            x += s
        }
        y += s
    }
}

private val StickyShape = RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp, bottomStart = 6.dp, bottomEnd = 0.dp)
private val StickyFold = 14.dp

internal fun stickyFoldPath(size: Size, f: Float, r: Float): Path = Path().apply {
    val x = size.width - f
    val y = size.height - f
    moveTo(x, size.height)
    lineTo(x, y + r)
    quadraticTo(x, y, x + r, y)
    lineTo(size.width, y)
    close()
}

/** One album note: primaryContainer paper with a folded corner. */
@Composable
fun Sticky(text: String, meta: String?, tilt: Float, colors: ScrapbookColors, modifier: Modifier = Modifier, onToggle: ((line: Int) -> Unit)? = null) {
    Column(
        modifier
            .scrapTilt(tilt)
            .clip(StickyShape)
            .background(colors.sticky)
            .drawBehind { drawPath(stickyFoldPath(size, StickyFold.toPx(), 4.dp.toPx()), colors.stickyFold) }
            .padding(start = 18.dp, end = 18.dp, top = 14.dp, bottom = 18.dp),
    ) {
        NoteMarkupText(text, style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.5.sp), color = colors.onSticky, mentionColor = colors.ink, onToggleChecklist = onToggle)
        if (meta != null) {
            Spacer(Modifier.height(6.dp))
            Text(meta, style = MaterialTheme.typography.labelSmall, color = colors.onSticky.copy(alpha = 0.7f))
        }
    }
}

/** "Write an album note": a dashed sticky outline with the note glyph. */
@Composable
fun DashedSticky(colors: ScrapbookColors, onClick: () -> Unit, modifier: Modifier = Modifier, label: String? = null) {
    Box(
        modifier
            .size(width = 64.dp, height = 56.dp)
            .clip(StickyShape)
            .drawBehind {
                drawRoundRect(
                    colors.outline,
                    cornerRadius = CornerRadius(6.dp.toPx()),
                    style = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 5.dp.toPx()))),
                )
            }
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(YoinSymbols.Note, contentDescription = label, tint = colors.muted, modifier = Modifier.size(22.dp))
    }
}

private val TicketShape = RoundedCornerShape(10.dp)
private val TicketStub = 52.dp

/**
 * A ticket stub: the number in a perforated stub, then title, duration and plays, and the score in the
 * album ink. [best] fills it with the ink (the album's top-rated track); [playing] tints it.
 */
@Composable
fun Ticket(
    number: Int?,
    title: String,
    meta: String?,
    score: Float?,
    liked: Boolean,
    best: Boolean,
    playing: Boolean,
    tilt: Float,
    colors: ScrapbookColors,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val container by animateColorAsState(
        when {
            best -> colors.ink
            playing -> colors.ticketNow
            else -> colors.ticket
        },
        YoinMotion.defaultEffectsSpec(),
    )
    val ink by animateColorAsState(
        when {
            best -> colors.onInk
            playing -> colors.onTicketNow
            else -> colors.onTicket
        },
        YoinMotion.defaultEffectsSpec(),
    )
    val scoreInk = if (best || playing) ink else colors.ink
    Box(modifier.scrapTilt(tilt)) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 60.dp).clip(TicketShape).background(container)
                .pointerHoverIcon(PointerIcon.Hand).clickable(onClick = onClick)
                .drawBehind {
                    val x = TicketStub.toPx()
                    drawLine(
                        ink.copy(alpha = 0.24f), Offset(x, 8.dp.toPx()), Offset(x, size.height - 8.dp.toPx()),
                        strokeWidth = 1.5.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx())),
                    )
                },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                (number ?: 0).toString().padStart(2, '0'),
                style = MaterialTheme.typography.titleMedium.withTabularFigures().copy(fontWeight = FontWeight.Medium, fontSize = 18.sp),
                color = ink.copy(alpha = 0.72f),
                textAlign = TextAlign.Center,
                modifier = Modifier.width(TicketStub),
            )
            Column(Modifier.weight(1f).padding(start = 12.dp, end = 8.dp, top = 10.dp, bottom = 10.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold), color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (meta != null) Text(meta, style = MaterialTheme.typography.labelSmall.withTabularFigures(), color = ink.copy(alpha = 0.72f), maxLines = 1)
            }
            if (score != null) {
                Text(
                    ratingLabel(score) ?: "",
                    style = MaterialTheme.typography.titleMedium.withTabularFigures().copy(fontWeight = FontWeight.SemiBold, fontSize = if (best) 22.sp else 16.sp),
                    color = scoreInk,
                    modifier = Modifier.padding(end = 14.dp),
                )
            }
        }
        if (liked) {
            Icon(
                YoinSymbols.FavoriteFilled, contentDescription = null, tint = colors.ink,
                modifier = Modifier.align(Alignment.TopStart).padding(start = 6.dp, top = 2.dp).size(14.dp),
            )
        }
    }
}

/** A song's notes under its ticket: a clipping with a rule down its start, each line led by its second. */
@Composable
fun NotesClipping(
    lines: List<Pair<String?, String>>,
    tilt: Float,
    colors: ScrapbookColors,
    modifier: Modifier = Modifier,
    onLine: ((Int) -> Unit)? = null,
    lineModifier: (Int) -> Modifier = { Modifier },
    onToggle: ((index: Int, line: Int) -> Unit)? = null,
) {
    Row(
        modifier.scrapTilt(tilt).clip(RoundedCornerShape(12.dp)).background(colors.clipping)
            .padding(start = 12.dp, end = 14.dp, top = 10.dp, bottom = 10.dp),
    ) {
        Box(Modifier.width(3.dp).heightIn(min = 24.dp).align(Alignment.CenterVertically).clip(RoundedCornerShape(2.dp)).background(colors.ink))
        Column(Modifier.padding(start = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            lines.forEachIndexed { i, (time, text) ->
                Row(
                    lineModifier(i).then(if (onLine != null) Modifier.pointerHoverIcon(PointerIcon.Hand).clickable { onLine(i) } else Modifier),
                ) {
                    if (time != null) {
                        Text(
                            time,
                            style = MaterialTheme.typography.labelMedium.withTabularFigures().copy(fontWeight = FontWeight.SemiBold),
                            color = colors.muted,
                            modifier = Modifier.width(44.dp).padding(top = 1.dp),
                        )
                    }
                    NoteMarkupText(
                        text, style = MaterialTheme.typography.bodyMedium, color = colors.onClipping, mentionColor = colors.ink,
                        onToggleChecklist = onToggle?.let { t -> { line -> t(i, line) } },
                    )
                }
            }
        }
    }
}
