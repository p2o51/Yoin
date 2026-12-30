package com.gpo.yoin.ui.settings

import com.gpo.yoin.ui.component.handPointer
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.symbols.rememberExpandSymbolPainter
import com.gpo.yoin.ui.component.ExpressiveTextField
import com.gpo.yoin.ui.component.seamDissolve
import com.gpo.yoin.ui.component.seamFade
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.theme.YoinContainerShapes
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import com.gpo.yoin.ui.theme.YoinShapeTokens
import kotlin.math.roundToInt

// Shared building blocks for Settings and its service setup pages, after
// Pixel Settings (Android 16 Expressive): a quiet primary label over a stack
// of rows, each row its own segment (M3 Expressive's 2dp segmented gap, no
// dividers), plain line icons, and in-place expansion for the few settings
// that need fields. Keeps both pages one visual family.
//
// Segment radii follow Pixel's SettingsLib (measured on the user's reference
// and the Pixel Tablet's SettingsGoogle.apk): 20dp outer, 4dp inner, 28dp for
// the open row of the two-pane list. M3 Compose's `segmentedShapes` reads
// 16dp and gives a lone row 4dp all round, so the shapes are built here.

/**
 * The shape of the segment a row sits in, so a clickable or selected row
 * clips its ripple / fill to exactly that segment.
 */
internal val LocalSettingsRowShape = staticCompositionLocalOf<Shape> { YoinContainerShapes.Panel }

/** The shape a selected row takes (all corners round, detached from its neighbours). */
internal val LocalSettingsRowSelectedShape = staticCompositionLocalOf<Shape> { SettingsSelectedRowShape }

private val SettingsSegmentOuterRadius = 20.dp
private val SettingsSegmentInnerRadius = 4.dp
private val SettingsSelectedRowShape = RoundedCornerShape(28.dp)

/** First / middle / last / only: outer corners round, inner corners tight (circular, so they can animate). */
internal fun settingsSegmentShape(index: Int, count: Int): Shape {
    val top = if (index == 0) SettingsSegmentOuterRadius else SettingsSegmentInnerRadius
    val bottom = if (index == count - 1) SettingsSegmentOuterRadius else SettingsSegmentInnerRadius
    return RoundedCornerShape(topStart = top, topEnd = top, bottomEnd = bottom, bottomStart = bottom)
}

@DslMarker
internal annotation class SettingsGroupDsl

/** Collects the rows of a [SettingsGroup]; each [item] becomes one segment. */
@SettingsGroupDsl
internal class SettingsGroupScope {
    internal class Row(val key: Any, val paintsOwnSegment: Boolean, val content: @Composable () -> Unit)

    internal val items = mutableListOf<Row>()

    /**
     * One row. Give data-driven rows a [key] (an id) so a row's state stays
     * with it when rows above it come and go. [paintsOwnSegment]: the row
     * draws its own background (a selectable row that changes colour and
     * shape when selected) — the segment behind it stays clear.
     */
    fun item(key: Any? = null, paintsOwnSegment: Boolean = false, content: @Composable () -> Unit) {
        items += Row(key ?: IndexKey(items.size), paintsOwnSegment, content)
    }

    private data class IndexKey(val index: Int)
}

/** A labelled group: small primary-tinted label, then its rows as segments. */
@Composable
internal fun SettingsGroup(
    title: String,
    modifier: Modifier = Modifier,
    trailingLabel: String? = null,
    content: SettingsGroupScope.() -> Unit,
) {
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SettingsGroupLabel(title = title, trailingLabel = trailingLabel)
        SettingsSegments(content = content)
    }
}

/**
 * A group's rows without the label: each one a segment on the row surface,
 * shaped by its position ([settingsSegmentShape]). When a row's position
 * changes (a row above or below comes or goes) its corners settle on the
 * spatial spring instead of snapping.
 *
 * A row that comes opens under the one above it, a row that goes closes
 * there, still showing what it showed, and its gap goes with it
 * (SettingsRowMotion.kt). Rows in another order are simply there: opaque cards
 * passing over each other would cut their texts. So key rows that come and
 * go, and let a row read the values it was built with. [rowsMove] false: a
 * list typed into a search field just shows what matches.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun SettingsSegments(
    modifier: Modifier = Modifier,
    rowsMove: Boolean = true,
    content: SettingsGroupScope.() -> Unit,
) {
    val items = SettingsGroupScope().apply(content).items
    val rowColor = settingsSurfaces().row
    val state = rememberSettingsRows()
    state.move = rowsMove
    // Read here: a row that has closed is dropped on the next pass.
    // What the pass itself turns is not read as state, or it would run twice.
    val rows = key(state.gone) { Snapshot.withoutReadObservation { state.update(items, animate = state.animates) } }
    val oneCard = state.oneCard
    CompositionLocalProvider(LocalSettingsRows provides state) {
        Layout(
            modifier = modifier.fillMaxWidth(),
            content = {
                rows.forEach { row ->
                    key(row.key) {
                        SettingsSegment(
                            row,
                            row.item,
                            // The corners of the row that goes become those of the one that comes.
                            if (row in oneCard) state.cardStands.index else row.index,
                            if (row in oneCard) state.cardStands.count else row.count,
                            rowColor,
                            cornersMove = state.animates && !state.reordered,
                            swaps = row in oneCard,
                            onGone = { state.gone++ },
                        )
                    }
                }
                oneCard.firstOrNull()?.shape?.let { Box(Modifier.seamDissolve().background(rowColor, it)) }
            },
        ) { measurables, constraints ->
            val gap = ListItemDefaults.SegmentedGap.roundToPx()
            val tops = FloatArray(rows.size)
            var bottom = 0f
            fun measure(i: Int) = measurables[i].measure(
                constraints.copy(
                    minWidth = 0,
                    minHeight = 0,
                    maxHeight = if (constraints.hasBoundedHeight) {
                        (constraints.maxHeight - bottom.roundToInt()).coerceAtLeast(0)
                    } else {
                        Constraints.Infinity
                    },
                ),
            )
            // Rows on one card all lie where the first of them does; its height goes from the one's to the other's.
            val placeables = arrayOfNulls<Placeable>(rows.size)
            var card: Placeable? = null
            var cardTop = 0f
            rows.forEachIndexed { i, row ->
                if (placeables[i] != null) return@forEachIndexed
                if (row !in oneCard) {
                    tops[i] = bottom
                    // A row's gap opens and closes with it, whichever row it is.
                    placeables[i] = measure(i).also { bottom += it.height + gap * row.unfold.fraction }
                    return@forEachIndexed
                }
                var height = 0f
                var width = 0
                var open = 0f
                oneCard.forEach { on ->
                    val at = rows.indexOf(on)
                    tops[at] = bottom
                    val placeable = measure(at)
                    placeables[at] = placeable
                    height += placeable.height * on.unfold.fraction
                    width = maxOf(width, placeable.width)
                    open += on.unfold.fraction
                }
                cardTop = bottom
                card = measurables.getOrNull(rows.size)
                    ?.measure(Constraints.fixed(constraints.constrainWidth(width), height.roundToInt()))
                bottom += height + gap * open.coerceAtMost(1f)
            }
            val height = constraints.constrainHeight((bottom - gap).roundToInt().coerceAtLeast(0))
            layout(constraints.constrainWidth(placeables.maxOfOrNull { it?.width ?: 0 } ?: 0), height) {
                // Placed first, it lies under the texts.
                card?.placeRelative(0, cardTop.roundToInt())
                placeables.forEachIndexed { i, placeable -> placeable?.placeRelative(0, tops[i].roundToInt()) }
            }
        }
    }
}

/** One segment. [item], [index] and [count] are [row]'s as this pass has them; a leaving row keeps its last. */
@Composable
private fun SettingsSegment(
    row: SettingsRowState,
    item: SettingsGroupScope.Row,
    index: Int,
    count: Int,
    rowColor: Color,
    cornersMove: Boolean,
    swaps: Boolean,
    onGone: () -> Unit,
) {
    UnfoldEffect(row.unfold, onGone)
    val shape = animateShapeAsState(remember(index, count) { settingsSegmentShape(index, count) }, cornersMove)
    row.shape = shape
    Surface(
        // Under the bar a segment breaks up (dots, the tide or the cookie lip); its text fades.
        modifier = Modifier.fillMaxWidth().then(if (swaps) Modifier else Modifier.endFade(row)).seamDissolve(),
        shape = shape,
        color = if (item.paintsOwnSegment || swaps) Color.Transparent else rowColor,
    ) {
        // Inside the segment: its corners are cut from the height it has right now.
        val way = if (swaps) {
            Modifier.unfolding(row.unfold, goneAt = if (row.unfold.shown) SwapComesAt else SwapGoneAt, whole = true)
        } else {
            Modifier.unfolding(row.unfold)
        }
        Box(modifier = way, propagateMinConstraints = true) {
            CompositionLocalProvider(LocalSettingsRowShape provides shape, content = item.content)
        }
    }
}

/**
 * The group label on its own, for groups whose body isn't segments (e.g. a full-bleed card row). [mark]: a small sign
 * right after the title.
 */
@Composable
internal fun SettingsGroupLabel(
    title: String,
    modifier: Modifier = Modifier,
    trailingLabel: String? = null,
    mark: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            // Pixel sets the label 8dp inside the rows' edge.
            .padding(horizontal = 8.dp)
            .seamFade(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier
                .weight(1f, fill = mark == null)
                .semantics { heading() },
        )
        mark?.invoke()
        if (trailingLabel != null) {
            Text(
                text = trailingLabel,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * The icon that leads a settings row. A plain line icon (Pixel's sub-page
 * rows); with a [tone] — only where the row IS a service — the pastel
 * service circle instead.
 */
@Composable
internal fun SettingsRowIcon(
    icon: ImageVector,
    modifier: Modifier = Modifier,
    tone: SettingsTone? = null,
    tint: Color = Color.Unspecified,
) {
    if (tone == null) {
        Box(modifier = modifier.size(40.dp), contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint.takeOrElse { MaterialTheme.colorScheme.onSurfaceVariant },
                modifier = Modifier.size(24.dp),
            )
        }
        return
    }
    Surface(
        modifier = modifier.size(40.dp),
        shape = YoinShapeTokens.Full,
        color = tone.iconContainer,
        contentColor = tone.iconContent,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(imageVector = icon, contentDescription = null, modifier = Modifier.size(24.dp))
        }
    }
}

/**
 * One settings row: icon · title/summary · optional trailing control. [checked]: the row is a switch (its
 * trailing [androidx.compose.material3.Switch] draws it with `onCheckedChange = null`), so TalkBack hears
 * "Switch, on / off" on the whole row rather than a plain button.
 *
 * A [summary] that comes, goes or wraps to another number of lines takes the row's height with it.
 */
@Composable
internal fun SettingsItem(
    icon: ImageVector,
    title: String,
    modifier: Modifier = Modifier,
    summary: String? = null,
    summaryDetail: String? = null,
    summaryContent: (@Composable ColumnScope.() -> Unit)? = null,
    onClick: (() -> Unit)? = null,
    iconTone: SettingsTone? = null,
    checked: Boolean? = null,
    trailing: (@Composable RowScope.() -> Unit)? = null,
    // In place of [icon]'s column: a 40dp badge of the row's own (a music service's mark or monogram).
    leading: (@Composable () -> Unit)? = null,
    // The row's ink where it isn't the usual one: a row on a tinted card, or one that signs the person out.
    contentColor: Color = Color.Unspecified,
) {
    val haptics = rememberYoinHaptics()
    val rows = LocalSettingsRows.current ?: rememberSettingsRows()
    val height = remember { SettingsRowHeight() }
    if (trailing == null) height.trailing = 0
    val heightSpec = YoinMotion.defaultSpatialSpec<Float>(role = YoinMotionRole.Standard)
    val animates = remember(rows) { { rows.animates } }
    // A line with another under it ends at its own bottom while it moves; one that had it still does.
    val hadSummary = remember { booleanArrayOf(false) }
    val hadDetail = remember { booleanArrayOf(false) }
    if (summary != null || summaryContent != null) hadSummary[0] = true
    if (summaryDetail != null) hadDetail[0] = true
    val row: @Composable () -> Unit = {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .followLines(height, least = SettingsRowMinHeight, padding = SettingsRowPadding)
                .heightIn(min = SettingsRowMinHeight)
                .padding(horizontal = 16.dp, vertical = SettingsRowPadding),
            horizontalArrangement = Arrangement.spacedBy(SettingsRowIconGap),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (leading != null) leading() else SettingsRowIcon(icon, tone = iconTone, tint = contentColor)
            Column(
                modifier = Modifier.weight(1f).reportHeight { height.text = it }.seamFade(),
                // A summary line carries its own gap, so the two come and go as one.
                verticalArrangement = Arrangement.spacedBy(if (summaryContent != null) SettingsRowLineGap else 0.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = contentColor.takeOrElse { MaterialTheme.colorScheme.onSurface },
                    modifier = Modifier.glideHeight(height, height.title, heightSpec, clip = hadSummary[0] || hadDetail[0], animates),
                )
                if (summaryContent != null) {
                    summaryContent()
                } else {
                    // Summaries wrap in full: no mid-page truncation (docs/design.md), and on a narrow phone
                    // in English two lines cut the Labs descriptions short.
                    SummaryLine(summary, height, height.summary, heightSpec, clip = hadDetail[0], animates)
                    SummaryLine(summaryDetail, height, height.detail, heightSpec, clip = false, animates)
                }
            }
            if (trailing != null) {
                Row(
                    modifier = Modifier.reportHeight { height.trailing = it },
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    content = trailing,
                )
            }
        }
    }
    if (onClick != null) {
        val switchSemantics = if (checked == null) {
            Modifier
        } else {
            Modifier.semantics {
                role = Role.Switch
                toggleableState = ToggleableState(checked)
            }
        }
        Surface(
            modifier = modifier.fillMaxWidth().then(switchSemantics).handPointer(),
            onClick = {
                haptics.performClick()
                onClick()
            },
            shape = LocalSettingsRowShape.current,
            color = Color.Transparent,
        ) { row() }
    } else {
        Box(modifier = modifier.fillMaxWidth()) { row() }
    }
}

/** A line under a row's title; gone (null), it closes showing what it last said. */
@Composable
internal fun SummaryLine(
    text: String?,
    row: SettingsRowHeight,
    line: SettingsRowLine,
    spec: FiniteAnimationSpec<Float>,
    clip: Boolean,
    animates: () -> Boolean,
    color: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
    val unfold = remember { Unfold(shown = text != null) }
    // Plain, not state: only the pass that writes it reads it.
    val last = remember { arrayOf(text) }
    if (text != null) last[0] = text
    unfold.turn(text != null, animates())
    UnfoldEffect(unfold)
    val said = last[0]
    if (said == null || !(unfold.shown || unfold.moving)) {
        line.ahead = 0
        return
    }
    Text(
        text = said,
        style = MaterialTheme.typography.bodyMedium,
        color = color,
        modifier = Modifier
            .unfolding(unfold, clip, line)
            .padding(top = SettingsRowLineGap)
            .glideHeight(row, line, spec, clip, animates),
    )
}

/** Between a row's title and the lines under it. */
private val SettingsRowLineGap = 2.dp

/** Pixel / M3 two-line list row height. */
internal val SettingsRowMinHeight = 72.dp

/** Above and under what a row holds. */
internal val SettingsRowPadding = 14.dp

/** Icon column (40dp) to text, as in Pixel Settings and M3 list tokens. */
internal val SettingsRowIconGap = 12.dp

/** Where a row's text starts: 16dp inset + 40dp icon column + the gap. */
internal val SettingsRowTextInset = 16.dp + 40.dp + SettingsRowIconGap

/**
 * A row that opens in place to reveal its fields. Height grows on the spatial
 * spring, the body fades on the effects spring, and the chevron folds over
 * like a hinge (flattens, then flips — it doesn't spin).
 */
@Composable
internal fun SettingsExpandableItem(
    icon: ImageVector,
    title: String,
    summary: String?,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    iconTone: SettingsTone? = null,
    // False on a feature's own page: always open and no header row — the
    // page's headline already names it (owner 2026-11-09: no repeated title).
    collapsible: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    val open = expanded || !collapsible
    val segment = LocalSettingsRowShape.current
    if (!collapsible) {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .padding(start = 16.dp, top = 18.dp, end = 16.dp, bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            content = content,
        )
        return
    }
    Column(modifier = modifier.fillMaxWidth()) {
        // Open, the header is only the top of the segment: its press ripple
        // keeps the segment's top corners and runs square into the fields.
        CompositionLocalProvider(LocalSettingsRowShape provides if (open) OpenBottomShape(segment) else segment) {
            SettingsItem(
                icon = icon,
                title = title,
                summary = summary,
                iconTone = iconTone,
                onClick = if (collapsible) ({ onExpandedChange(!expanded) }) else null,
                trailing = if (collapsible) {
                    {
                        Icon(
                            painter = rememberExpandSymbolPainter(expanded),
                            contentDescription = stringResource(
                                if (expanded) R.string.settings_cd_collapse else R.string.settings_cd_expand,
                            ),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                } else {
                    null
                },
            )
        }
        AnimatedVisibility(
            visible = open,
            enter = expandVertically(
                animationSpec = YoinMotion.spatialSpring(),
                expandFrom = Alignment.Top,
            ) + YoinMotion.fadeIn(role = YoinMotionRole.Standard),
            exit = shrinkVertically(
                animationSpec = YoinMotion.spatialSpring(),
                shrinkTowards = Alignment.Top,
            ) + YoinMotion.fadeOut(role = YoinMotionRole.Standard),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = SettingsRowTextInset, end = 16.dp, bottom = 18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                content = content,
            )
        }
    }
}

/** Masked input with a show/hide toggle, for passwords, keys and tokens. */
@Composable
internal fun SecretTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    placeholder: String,
    modifier: Modifier = Modifier,
) {
    val haptics = rememberYoinHaptics()
    var visible by remember { mutableStateOf(false) }
    ExpressiveTextField(
        value = value,
        onValueChange = onValueChange,
        label = label,
        placeholder = placeholder,
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        trailingContent = {
            // The trailing slot sits inline with the ~24dp text row, so a
            // plain 44dp minimumTouchTarget would stretch the whole field.
            // Pin the slot to icon size and let the 44dp touch area overflow
            // into the field's padding (requiredSize can break the pinned
            // constraints; hit testing extends past the unclipped parent).
            Box(modifier = Modifier.size(24.dp), contentAlignment = Alignment.Center) {
                IconButton(
                    onClick = {
                        haptics.performTick()
                        visible = !visible
                    },
                    modifier = Modifier.requiredSize(44.dp).handPointer(),
                ) {
                    Icon(
                        imageVector = if (visible) YoinSymbols.VisibilityOff else YoinSymbols.Visibility,
                        contentDescription = stringResource(
                            if (visible) R.string.settings_cd_hide else R.string.settings_cd_show,
                            label,
                        ),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        },
        modifier = modifier,
    )
}

/**
 * [target], but when it changes the corners travel there on the spatial
 * spring (segments whose position changes, a row turning selected). Rounded
 * outlines lerp corner by corner; anything else swaps at the midpoint.
 * [animate] false: they are simply there.
 */
@Composable
internal fun animateShapeAsState(target: Shape, animate: Boolean = true): Shape {
    val shape = remember { MovingShape(target) }
    val spec = YoinMotion.spatialSpring<Float>()
    if (!animate) shape.jumpTo(target)
    LaunchedEffect(target) { shape.moveTo(target, spec) }
    return shape
}

/** One shape for good: the outline reads how far it is as it is drawn, so its corners move without recomposing the row. */
@Stable
private class MovingShape(target: Shape) : Shape {
    private var from by mutableStateOf(target)
    private var to by mutableStateOf(target)
    private val progress = Animatable(1f)

    fun jumpTo(target: Shape) {
        if (target == to) return
        from = target
        to = target
    }

    suspend fun moveTo(target: Shape, spec: FiniteAnimationSpec<Float>) {
        if (target == to) {
            progress.snapTo(1f)
            return
        }
        // Start from wherever the corners are right now.
        from = if (progress.value >= 1f) to else LerpShape(from, to, progress.value)
        to = target
        progress.snapTo(0f)
        progress.animateTo(1f, spec)
    }

    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val value = progress.value
        val shape = if (value >= 1f) to else LerpShape(from, to, value)
        return shape.createOutline(size, layoutDirection, density)
    }
}

private class LerpShape(
    private val start: Shape,
    private val end: Shape,
    private val fraction: Float,
) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val a = start.createOutline(size, layoutDirection, density)
        val b = end.createOutline(size, layoutDirection, density)
        if (a is Outline.Rounded && b is Outline.Rounded) {
            val ra = a.roundRect
            val rb = b.roundRect
            return Outline.Rounded(
                RoundRect(
                    left = rb.left,
                    top = rb.top,
                    right = rb.right,
                    bottom = rb.bottom,
                    topLeftCornerRadius = lerp(ra.topLeftCornerRadius, rb.topLeftCornerRadius, fraction),
                    topRightCornerRadius = lerp(ra.topRightCornerRadius, rb.topRightCornerRadius, fraction),
                    bottomRightCornerRadius = lerp(ra.bottomRightCornerRadius, rb.bottomRightCornerRadius, fraction),
                    bottomLeftCornerRadius = lerp(ra.bottomLeftCornerRadius, rb.bottomLeftCornerRadius, fraction),
                ),
            )
        }
        return if (fraction < 0.5f) a else b
    }
}

/** [inner]'s top corners with the bottom left open: the outline runs past the bottom edge. */
private class OpenBottomShape(private val inner: Shape) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
        inner.createOutline(Size(size.width, size.height * 2f), layoutDirection, density)

    override fun equals(other: Any?): Boolean = other is OpenBottomShape && other.inner == inner

    override fun hashCode(): Int = inner.hashCode()
}

/**
 * The row's segment shape, or — [selected] — the detached all-round shape,
 * travelling between them on the spatial spring. Driven by one fraction, so
 * it keeps up while the segment's own corners are still settling.
 */
@Composable
internal fun animateSelectedRowShape(selected: Boolean): Shape {
    val fraction by animateFloatAsState(
        targetValue = if (selected) 1f else 0f,
        animationSpec = YoinMotion.spatialSpring(),
        label = "rowSelectionShape",
    )
    return selectedRowShape(fraction)
}

/**
 * The row's segment shape [fraction] of the way to the detached all-round
 * shape (0: the row's, 1: selected), for a caller that springs the
 * selection itself.
 */
@Composable
internal fun selectedRowShape(fraction: Float): Shape {
    val rowShape = LocalSettingsRowShape.current
    val selectedShape = LocalSettingsRowSelectedShape.current
    return when (fraction) {
        0f -> rowShape
        1f -> selectedShape
        else -> LerpShape(rowShape, selectedShape, fraction)
    }
}

