package com.gpo.yoin.ui.component

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.AlignmentLine
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gpo.yoin.shared.release.CoverBandItem
import com.gpo.yoin.shared.release.CoverBandRole
import com.gpo.yoin.shared.release.LabelRunKind
import com.gpo.yoin.shared.release.YoinReleaseMarks
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import kotlin.math.roundToInt

/*
 * Owner 2026-11-26 (PR #343): with the Expressive backdrop shape
 * behind a cover (Home's tiles, Library's grid), the cover sits in the
 * bottom-end [coverFraction] of its square and the shape shows in a band
 * above it and a strip beside it. The album's version tag ("全景声") and its
 * Explicit "E" sit in that top band, start-aligned with the cover's start
 * edge and centred in the band: on the shape, never on the art, and the
 * title under the cover stays clean (no tag, no badge, no extra line or
 * height). The cover's top-end corner is the memory sticker's, so the row
 * stops short of it. A band too short for the tag keeps only the E; one too
 * short for the E shows nothing (TalkBack still reads the title's card).
 *
 * Owner 2026-11-29: the kind and the version are words, not tags — plain
 * text with no chip, a size under labelSmall with no letter-spacing, in a
 * shade of the shape (white, or black on a bright shape, faded; :shared's
 * bandLabelInk keeps it at 3 : 1 or more), joined "EP · 全景声". The E stays
 * the band's one solid block. The album page's header is unchanged.
 */

/** Space kept free at the band's end for the memory sticker on the cover's top-end corner. */
private val StickerRoom = YoinReleaseMarks.bandStickerRoomDp.dp
private val BadgeGap = YoinReleaseMarks.bandGapDp.dp

/** The E's size on the band: about the tag's cap height, a touch larger so it reads at a glance. */
private val BandBadgeTextSize = YoinReleaseMarks.bandBadgeTextSp.sp

@Composable
internal fun CoverBandBadges(
    version: String?,
    explicit: Boolean,
    coverFraction: Float,
    // The shape's colour under the band (the cover's palette base): the labels' ink is read off it.
    bandColor: Color,
    modifier: Modifier = Modifier,
    // The cover's top-end corner holds a memory sticker: the row stops short of it.
    stickerRoom: Boolean = false,
    // The release's kind worth a tag ("EP", "Single"; coverKindTag), first in the row.
    kind: String? = null,
) {
    val tag = version?.trim()?.takeIf(String::isNotEmpty)
    if (tag == null && kind == null && !explicit) return
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val badgeStyle = MaterialTheme.typography.labelSmall.copy(fontSize = BandBadgeTextSize)
    val labelStyle = releaseLabelStyle().copy(color = bandLabelInk(bandColor))
    // Slots: kind, then the "·" and the version (the dot only after a kind), then the E — composed only
    // when present, so map them by role.
    val dotted = kind != null && tag != null
    val slots = buildList {
        if (kind != null) add(Slot.Kind)
        if (dotted) add(Slot.Dot)
        if (tag != null) add(Slot.Version)
        if (explicit) add(Slot.Explicit)
    }
    Layout(
        modifier = modifier,
        content = {
            if (kind != null) BandLabel(kind, labelStyle)
            if (dotted) BandLabel(YoinReleaseMarks.labelDot, labelStyle, Modifier.clearAndSetSemantics {})
            if (tag != null) BandLabel(tag, labelStyle)
            // In the page's surface colour, its E cut out to the shape's (the cover's) colour: on a
            // palette-tinted shape the list's onSurfaceVariant square could sink into the tint. The one
            // block on the band; the kind and the version are words beside it.
            if (explicit) ExplicitBadge(textStyle = badgeStyle, color = MaterialTheme.colorScheme.surface)
        },
    ) { measurables, constraints ->
        val w = constraints.maxWidth
        val h = constraints.maxHeight
        val band = (h * (1f - coverFraction)).roundToInt()
        val bySlot = slots.zip(measurables).toMap()
        val gap = BadgeGap.roundToPx()
        // The dot and the gap after it travel with the version: "EP · 全景声" is the kind, then "· 全景声".
        val dotRoom = bySlot[Slot.Dot]?.let { it.maxIntrinsicWidth(band) + gap } ?: 0
        // Each mark's natural size (intrinsics: a measurable is measured once, below, at the width the rule
        // gives it), then the rule — :shared's (golden release-marks.json), so HarmonyOS lays the band out the
        // same: start at the cover's start edge, slide toward the shape's top-start lobe only as far as the row
        // needs, stop as short of the shape's top-end curve; kept in the order E, kind, version (the version
        // may be cut, never below MinTagWidth; the others whole or left out).
        fun item(slot: Slot, extra: Int = 0) = bySlot[slot]?.let { m ->
            val natural = m.maxIntrinsicWidth(band)
            CoverBandItem(natural + extra, m.maxIntrinsicHeight(natural))
        }
        val rule = YoinReleaseMarks.coverBand(
            width = w,
            height = h,
            coverFraction = coverFraction,
            stickerRoom = if (stickerRoom) StickerRoom.roundToPx() else 0,
            gap = gap,
            minTagWidth = MinTagWidth.roundToPx(),
            kind = item(Slot.Kind),
            version = item(Slot.Version, extra = dotRoom),
            explicit = item(Slot.Explicit),
        )
        val kindPlaced = rule.placed.any { it.role == CoverBandRole.Kind }
        var e: Placeable? = null
        // (x, measured) per drawn piece.
        val pieces = rule.placed.flatMap { p ->
            when (p.role) {
                CoverBandRole.Kind -> listOf(p.x to bySlot.getValue(Slot.Kind).measure(Constraints()))
                CoverBandRole.Explicit -> listOf(p.x to bySlot.getValue(Slot.Explicit).measure(Constraints()).also { e = it })
                CoverBandRole.Version -> {
                    val version = bySlot.getValue(Slot.Version)
                    val dot = bySlot[Slot.Dot]
                    if (dot != null && kindPlaced) {
                        listOf(
                            p.x to dot.measure(Constraints()),
                            p.x + dotRoom to version.measure(Constraints(maxWidth = (p.width - dotRoom).coerceAtLeast(0))),
                        )
                    } else {
                        // No kind before it (dropped on a short band): the version alone, no leading dot.
                        listOf(p.x to version.measure(Constraints(maxWidth = p.width)))
                    }
                }
            }
        }
        // The words share one baseline, set so the capitals' middle is the band's middle (where the E's is): each
        // centred in its own line box, a CJK word sat lower than a Latin one (owner 2026-11-30).
        val baseline = (rule.band + labelCapHeight(labelStyle).toPx()) / 2f
        layout(w, h) {
            pieces.forEach { (x, placeable) ->
                val first = placeable[FirstBaseline]
                val y = if (placeable === e || first == AlignmentLine.Unspecified) {
                    (rule.band - placeable.height) / 2
                } else {
                    (baseline - first).roundToInt()
                }
                // Mirrored by hand: the cover sits bottom-end, so in RTL the band starts at the right.
                placeable.place(if (rtl) w - x - placeable.width else x, y)
            }
        }
    }
}

private enum class Slot { Kind, Dot, Version, Explicit }

/**
 * A label on the band: plain text, no chip (owner 2026-11-29). White, or black on a bright shape, at the
 * shared rule's alpha ([bandLabelInk]), so it reads as a shade of the shape and stays apart from the solid E.
 */
@Composable
private fun BandLabel(text: String, style: TextStyle, modifier: Modifier = Modifier) {
    Text(
        text = releaseLabelText(text),
        style = style,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier,
    )
}

/** Below this a version tag is dropped rather than cut to an ellipsis. */
private val MinTagWidth = YoinReleaseMarks.bandMinTagWidthDp.dp

/**
 * A list row's kind ("EP", "Single"; coverKindTag) and version as one plain label ("EP · 全景声"), then the
 * "E", at the row's end, vertically centred, so the title stays clean and the row keeps its height. The label
 * is capped so it never squeezes the title.
 */
@Composable
fun RowEndBadges(version: String?, explicit: Boolean, modifier: Modifier = Modifier, kind: String? = null) {
    val label = YoinReleaseMarks.joinLabels(listOfNotNull(kind, version))
    if (label == null && !explicit) return
    val style = releaseLabelStyle()
    Layout(
        modifier = modifier,
        content = {
            if (label != null) {
                Text(
                    text = releaseLabelText(label),
                    style = style,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = YoinReleaseMarks.rowLabelAlpha),
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = RowLabelMaxWidth),
                )
            }
            if (explicit) ExplicitBadge(textStyle = MaterialTheme.typography.labelSmall.copy(fontSize = BandBadgeTextSize))
        },
    ) { measurables, constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val text = if (label != null) measurables[0].measure(loose) else null
        val badge = if (explicit) measurables.last().measure(loose) else null
        val gap = if (text != null && badge != null) BadgeGap.roundToPx() else 0
        val height = maxOf(text?.height ?: 0, badge?.height ?: 0)
        val width = (text?.width ?: 0) + gap + (badge?.width ?: 0)
        // The label's capitals and the E share one middle (the row's), as on the band.
        val baseline = (height + labelCapHeight(style).toPx()) / 2f
        layout(width, height) {
            text?.placeRelative(0, (baseline - text[FirstBaseline]).roundToInt())
            badge?.placeRelative(width - badge.width, (height - badge.height) / 2)
        }
    }
}

/** A row's label never grows past this. */
private val RowLabelMaxWidth = 112.dp

/**
 * The release labels' type (owner 2026-11-29): a size under labelSmall, Medium, no letter-spacing — a quiet
 * word, not a tag.
 */
@Composable
internal fun releaseLabelStyle(): TextStyle = MaterialTheme.typography.labelSmall.copy(
    fontSize = YoinReleaseMarks.labelTextSp.sp,
    lineHeight = YoinReleaseMarks.labelLineHeightSp.sp,
    fontWeight = FontWeight.Medium,
    letterSpacing = 0.sp,
)

/**
 * [text] set as one line on one baseline (owner 2026-11-30): its CJK runs a size down so the ideographs stand
 * about as tall as the Latin capitals (GSF has no Han; the fallback's fill the em), and the "·" lifted to the
 * capitals' middle — :shared's runs and factors, as iOS and HarmonyOS set it.
 */
internal fun releaseLabelText(text: String): AnnotatedString = buildAnnotatedString {
    YoinReleaseMarks.labelRuns(text).forEach { run ->
        when (run.kind) {
            LabelRunKind.Latin -> append(run.text)
            LabelRunKind.Cjk -> withStyle(
                SpanStyle(
                    fontSize = (YoinReleaseMarks.labelTextSp * YoinReleaseMarks.labelCjkScale).sp,
                    baselineShift = BaselineShift(YoinReleaseMarks.labelCjkRiseEm),
                ),
            ) { append(run.text) }
            LabelRunKind.Dot -> withStyle(
                SpanStyle(baselineShift = BaselineShift(YoinReleaseMarks.labelDotRiseEm)),
            ) { append(run.text) }
        }
    }
}

/** The labels' Latin cap height (GSF), what a label is centred by. */
private fun Density.labelCapHeight(style: TextStyle) = (style.fontSize.toPx() * YoinReleaseMarks.capHeightEm).toDp()

/**
 * The band labels' ink over [band]: :shared's rule (white at 80 % where that keeps 3 : 1, else black at 64 %),
 * on the effects spring as the shape's own colour hands off from the theme's fallback to the cover's.
 */
@Composable
internal fun bandLabelInk(band: Color): Color {
    val ink = YoinReleaseMarks.bandLabelInk(band.copy(alpha = 1f).toArgb())
    val target = (if (ink.light) Color.White else Color.Black).copy(alpha = ink.alpha)
    val animated by animateColorAsState(
        targetValue = target,
        animationSpec = YoinMotion.defaultEffectsSpec(role = YoinMotionRole.Standard),
        label = "bandLabelInk",
    )
    return animated
}
