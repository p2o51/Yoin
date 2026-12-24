package com.gpo.yoin.ui.component

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.ui.settings.monogramOf
import com.gpo.yoin.ui.theme.GoogleSansFlex
import com.gpo.yoin.ui.theme.YoinContainerShapes
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinShapeTokens

/**
 * Pages that share a window with another column (the Wide shell's detail
 * column) draw the window's ONE neutral page wash — no cover accent, no
 * playing wobble — and so does the gutter between the columns. The wash is a
 * vertical gradient, so equal parameters meet edge to edge without a seam:
 * the columns read as one surface, with only the drag handle between them.
 */
internal val LocalSharedPageBackground = staticCompositionLocalOf { false }

@Composable
internal fun ExpressivePageBackground(
    accentColor: androidx.compose.ui.graphics.Color? = null,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val shared = LocalSharedPageBackground.current
    @Suppress("NAME_SHADOWING")
    val accentColor = accentColor.takeUnless { shared }
    val scheme = MaterialTheme.colorScheme
    // Animated because the upstream 380ms palette tween can't cover the
    // null→non-null accent gate (DetailPageColors): at the instant the palette
    // resolves the target steps, and this wash absorbs the residual snap.
    //
    // Still while music plays (gradient lab, owner 2026-11-03): the old
    // 75 s playing drift moved under one 8-bit level per step, so nobody saw
    // it, but it redrew the page twice a second and kept the shell collecting
    // the playback signal. Page backgrounds now only answer what the user does.
    val topColor by animateColorAsState(
        targetValue = accentColor?.let { accent ->
            lerp(scheme.surfaceContainer, accent, 0.18f)
        } ?: scheme.surfaceContainer,
        animationSpec = YoinMotion.effectsSpring(),
        label = "pageBackgroundTop",
    )
    val midColor = scheme.background

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        topColor,
                        midColor,
                        scheme.surfaceContainerLow,
                    ),
                ),
            ),
        content = content,
    )
}

/**
 * The page colours [ExpressivePageBackground] runs through (top → bottom),
 * for the seams' bottom field to ease its dots toward. The accent wash and
 * the playing wobble only tint the top stop, far from the bar.
 */
@Composable
internal fun expressivePageSeamBackground(): SeamBackground {
    val scheme = MaterialTheme.colorScheme
    return remember(scheme.surfaceContainer, scheme.background, scheme.surfaceContainerLow) {
        SeamBackground(neutralPageWashColors(scheme))
    }
}

/**
 * The neutral page wash's stops (top → bottom): what [ExpressivePageBackground]
 * draws with no cover accent and no playing wobble.
 */
internal fun neutralPageWashColors(scheme: ColorScheme): List<Color> =
    listOf(scheme.surfaceContainer, scheme.background, scheme.surfaceContainerLow)

/**
 * The neutral page wash as a brush, for a surface that shows BETWEEN pages —
 * the shell behind the Now Playing panel's rounded corners. A flat
 * `background` there read as a black notch against the gradient pages beside it.
 */
@Composable
internal fun rememberNeutralPageWash(): Brush {
    val scheme = MaterialTheme.colorScheme
    return remember(scheme.surfaceContainer, scheme.background, scheme.surfaceContainerLow) {
        Brush.verticalGradient(neutralPageWashColors(scheme))
    }
}

@Composable
internal fun ExpressiveSectionPanel(
    modifier: Modifier = Modifier,
    shape: Shape = YoinContainerShapes.Panel,
    containerColor: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.surfaceContainerLow,
    tonalElevation: Dp = 1.dp,
    shadowElevation: Dp = 0.dp,
    border: BorderStroke? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier = modifier,
        shape = shape,
        color = containerColor,
        tonalElevation = tonalElevation,
        shadowElevation = shadowElevation,
        border = border,
    ) {
        Column(content = content)
    }
}

/** The type icon (or letter cover) [ExpressiveMediaArtwork] shows with no artwork, or under a failed one. */
internal const val ARTWORK_FALLBACK_TAG = "artworkFallback"

/** What an [ExpressiveMediaArtwork] last showed: the icon for no url ([hadNoModel]), or a url's artwork. */
private class ArtworkModelHistory(var hadNoModel: Boolean)

@Composable
internal fun ExpressiveMediaArtwork(
    model: String?,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    shape: Shape = YoinShapeTokens.Large,
    fallbackIcon: ImageVector,
    interactionSource: MutableInteractionSource? = null,
    contentScale: ContentScale = ContentScale.Crop,
    tonalElevation: Dp = 2.dp,
    shadowElevation: Dp = 0.dp,
    // No default hairline: cover art everywhere (home grid, cards, docks, NP)
    // reads cleaner naked — the user explicitly banned cover outlines.
    border: BorderStroke? = null,
    filterQuality: FilterQuality = FilterQuality.Low,
    // When set, the bitmap resolves at this fixed square size instead of the
    // live layout size — required when the artwork's size is being animated.
    requestSizePx: Int? = null,
    reveal: ArtworkReveal = ArtworkReveal.Crossfade,
    revealDirection: Int = 1,
    // A playlist's (or Blend's) name: with no artwork, or under a failed one, its letter cover (LetterCover.kt)
    // stands in for [fallbackIcon], which is then drawn only for a name with no letter. Null: the icon alone.
    fallbackName: String? = null,
    // True once a cover stands here, false when one failed to load: for what is laid over the artwork.
    onArtworkShown: ((Boolean) -> Unit)? = null,
    // One cover giving way to another crossfades even when the new one is in memory ([ArtworkSwap]).
    fadeCached: Boolean = false,
) {
    val artworkModifier = if (interactionSource != null) {
        modifier.elasticPress(interactionSource)
    } else {
        modifier
    }

    // A blank url is no artwork, like null — not a request that can only fail.
    val artworkModel = model?.takeIf { it.isNotBlank() }
    // Whether the icon stood in for a missing url as of the last composition.
    val modelHistory = remember { ArtworkModelHistory(hadNoModel = artworkModel == null) }
    // A failed load must render the same icon-in-box as a null url — an
    // `error =` painter of the launcher mark reads as fake artwork. A failed
    // artwork retries when the network comes back, when the app returns to
    // the foreground, and on a backoff for transient errors (ArtworkRetry.kt);
    // the icon stays under the retries until a recovered cover has revealed
    // over it. Artwork that has not failed never waits on the retry signal.
    // A url that arrives after the icon was shown (a cover resolved late:
    // Home's snapshot paints before the account's source can resolve its
    // covers) reveals over the icon the same way, instead of cutting from it.
    var retry by remember(artworkModel) {
        mutableStateOf(
            ArtworkRetryState(
                requestSignal = ArtworkRetrySignal.generation.value,
                fallbackUnder = artworkModel != null && modelHistory.hadNoModel
            )
        )
    }
    SideEffect { modelHistory.hadNoModel = artworkModel == null }

    Surface(
        modifier = artworkModifier,
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        tonalElevation = tonalElevation,
        shadowElevation = shadowElevation,
        border = border,
    ) {
        if (LocalInspectionMode.current && (artworkModel != null || fallbackName == null)) {
            Image(
                painter = painterResource(id = R.drawable.ic_yoin_launcher_foreground),
                contentDescription = contentDescription,
                contentScale = contentScale,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            if ((artworkModel == null || retry.fallbackUnder) && fallbackName != null) {
                val colors = rememberLetterCoverColors(fallbackName)
                LetterCoverFace(
                    letter = remember(fallbackName) { monogramOf(fallbackName) },
                    face = colors.face,
                    ink = colors.ink,
                    glyph = fallbackIcon,
                    modifier = Modifier.fillMaxSize().testTag(ARTWORK_FALLBACK_TAG),
                )
            } else if (artworkModel == null || retry.fallbackUnder) {
                Box(
                    modifier = Modifier.fillMaxSize().testTag(ARTWORK_FALLBACK_TAG),
                    contentAlignment = Alignment.Center,
                ) {
                    androidx.compose.material3.Icon(
                        imageVector = fallbackIcon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(24.dp),
                    )
                }
            }
            if (artworkModel != null && retry.requesting) {
                ArtworkSwap(
                    model = artworkModel,
                    contentDescription = contentDescription,
                    contentScale = contentScale,
                    filterQuality = filterQuality,
                    requestSizePx = requestSizePx,
                    reveal = reveal,
                    direction = revealDirection,
                    onError = { error ->
                        onArtworkShown?.invoke(false)
                        retry = retry.failed(error)
                    },
                    revealFirstLoad = retry.fallbackUnder,
                    onRevealed = {
                        onArtworkShown?.invoke(true)
                        if (retry.fallbackUnder) retry = retry.revealed()
                    },
                    fadeCached = fadeCached,
                )
            } else if (artworkModel != null) {
                // Bytes that made no image are already gone from the disk cache:
                // the app's loader drops them as the load fails (ImageDiskCacheInterceptor).
                val failed = retry
                LaunchedEffect(failed) {
                    retry = awaitArtworkRetry(failed, ArtworkRetrySignal.generation)
                }
            }
        }
    }
}

@Composable
internal fun ExpressiveTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    placeholder: String,
    modifier: Modifier = Modifier,
    leadingContent: (@Composable () -> Unit)? = null,
    trailingContent: (@Composable () -> Unit)? = null,
    visualTransformation: VisualTransformation = VisualTransformation.None,
) {
    val fieldInteractionSource = remember { MutableInteractionSource() }
    val isFocused by fieldInteractionSource.collectIsFocusedAsState()
    val borderColor by animateColorAsState(
        targetValue = if (isFocused) {
            MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
        } else {
            MaterialTheme.colorScheme.outline.copy(alpha = 0.1f)
        },
        animationSpec = YoinMotion.effectsSpring(),
        label = "expressiveFieldBorder",
    )
    val labelColor by animateColorAsState(
        targetValue = if (isFocused) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.76f)
        },
        animationSpec = YoinMotion.effectsSpring(),
        label = "expressiveFieldLabel",
    )

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // Under a page's top bar the field breaks up like a card, and its label and text fade (YOI-91).
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = labelColor,
            modifier = Modifier.seamFade(),
        )
        Surface(
            modifier = Modifier.fillMaxWidth().seamDissolve(),
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
            border = BorderStroke(1.dp, borderColor),
        ) {
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp)
                    .seamFade(),
                singleLine = true,
                interactionSource = fieldInteractionSource,
                textStyle = MaterialTheme.typography.bodyLarge.copy(
                    color = MaterialTheme.colorScheme.onSurface,
                    fontFamily = GoogleSansFlex,
                ),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                visualTransformation = visualTransformation,
                decorationBox = { innerTextField ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        if (leadingContent != null) {
                            Box(
                                modifier = Modifier.size(18.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                leadingContent()
                            }
                        }
                        Box(
                            modifier = Modifier.weight(1f),
                            contentAlignment = Alignment.CenterStart,
                        ) {
                            if (value.isBlank()) {
                                Text(
                                    text = placeholder,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            innerTextField()
                        }
                        if (trailingContent != null) {
                            trailingContent()
                        }
                    }
                },
            )
        }
    }
}

@Composable
internal fun <T> ExpressiveSegmentedTabs(
    items: List<T>,
    selectedItem: T,
    label: (T) -> String,
    onSelectedChange: (T) -> Unit,
    modifier: Modifier = Modifier,
    // Padding INSIDE the scrolling viewport, so chips scroll under the row's
    // edges (soft scroll-aware fade) instead of being chopped at them.
    contentPadding: PaddingValues = PaddingValues(0.dp),
) {
    ExpressiveSegmentRow(modifier = modifier.selectableGroup(), contentPadding = contentPadding) {
        items.forEach { item ->
            ExpressiveSegmentChip(
                label = label(item),
                selected = item == selectedItem,
                onClick = { onSelectedChange(item) }
            )
        }
    }
}

/**
 * The scrolling row [ExpressiveSegmentedTabs] lays its chips in, for rows that
 * hold more than one group of [ExpressiveSegmentChip]s (search: scope, a
 * divider, then the result types). [contentPadding] sits inside the scrolling
 * viewport, so chips scroll under the row's edges, behind the scroll-aware
 * fade, instead of being chopped at them.
 */
@Composable
internal fun ExpressiveSegmentRow(
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    scrollState: ScrollState = rememberScrollState(),
    content: @Composable RowScope.() -> Unit
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalEdgeFadeOnScroll(scrollState)
            .horizontalScroll(scrollState)
            .padding(contentPadding),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        content = content
    )
}

/**
 * One single-choice segment chip. It reads as a selected or unselected tab to
 * accessibility services; wrap a group of them in a `selectableGroup()`.
 */
@Composable
internal fun ExpressiveSegmentChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    trailingIcon: ImageVector? = null,
    // Before the label (the @ picker's account chips: the account's avatar).
    leading: (@Composable () -> Unit)? = null,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val containerColor by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.secondaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh
        },
        animationSpec = YoinMotion.effectsSpring(),
        label = "segmentContainer",
    )
    val contentColor by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.onSecondaryContainer
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
        animationSpec = YoinMotion.effectsSpring(),
        label = "segmentContent",
    )
    FilledTonalButton(
        onClick = onClick,
        // Outermost, so it overrides the button's own Button role.
        modifier = modifier
            .semantics {
                role = Role.Tab
                this.selected = selected
            }
            .heightIn(min = 44.dp)
            .elasticPress(interactionSource)
            .handPointer(),
        interactionSource = interactionSource,
        shape = RoundedCornerShape(18.dp),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(
            horizontal = 16.dp,
            vertical = 10.dp,
        ),
        colors = androidx.compose.material3.ButtonDefaults.filledTonalButtonColors(
            containerColor = containerColor,
            contentColor = contentColor,
        ),
        elevation = null,
    ) {
        if (leading != null) {
            leading()
            Spacer(Modifier.width(8.dp))
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (trailingIcon != null) {
            Spacer(Modifier.width(6.dp))
            Icon(trailingIcon, contentDescription = null, modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
internal fun ExpressiveMetaPill(
    text: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = YoinShapeTokens.Full,
        color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.9f),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
        )
    }
}
