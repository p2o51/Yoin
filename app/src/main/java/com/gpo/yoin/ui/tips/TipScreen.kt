package com.gpo.yoin.ui.tips

import com.gpo.yoin.ui.component.YoinButton
import com.gpo.yoin.ui.component.YoinButtonDefaults
import com.gpo.yoin.ui.component.growsWithRoom
import com.gpo.yoin.ui.component.handPointer
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.snap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.RoundedPolygon
import com.gpo.yoin.R
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.FloatingActionsBox
import com.gpo.yoin.ui.component.FloatingBarItemGap
import com.gpo.yoin.ui.component.MorphProgressShape
import com.gpo.yoin.ui.component.YoinPageWidths
import com.gpo.yoin.ui.component.floatingActionsField
import com.gpo.yoin.ui.component.measuresRoom
import com.gpo.yoin.ui.component.rememberOpeningRoom
import com.gpo.yoin.ui.component.seamDissolve
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.MotionProfile
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.home.HomeBubbleTip
import com.gpo.yoin.ui.home.shownText
import com.gpo.yoin.ui.settings.SettingsBackButton
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import com.gpo.yoin.ui.theme.YoinTheme
import kotlinx.coroutines.launch
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlin.math.absoluteValue
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState

/**
 * The tips, one per page, starting at [startTip]. Swiping looks around;
 * "Read" marks (or unmarks) the one on screen; "Next" marks it read and moves
 * to the next unread one — "Done" when it is the last, which closes the page.
 * The bubble on Home only brings up unread tips ([TipReadStore]).
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun TipScreen(
    startTip: HomeBubbleTip,
    onBackClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val store = LocalTipReadStore.current ?: remember(context) { SharedPrefsTipReadStore.get(context) }
    val read by store.read.collectAsState()
    val tips = remember { HomeBubbleTip.available() }
    val pager = rememberPagerState(initialPage = tips.indexOf(startTip).coerceAtLeast(0)) { tips.size }
    val scope = rememberCoroutineScope()
    val haptics = rememberYoinHaptics()
    val current = tips[pager.currentPage]
    val nextUnread = nextUnreadTip(current, read, tips)
    val pageSpring = YoinMotion.defaultSpatialSpec<Float>(role = YoinMotionRole.Standard)
    val page = MaterialTheme.colorScheme.surface

    Column(
        modifier = modifier
            .background(page)
            // The bottom is the floating pill's: it clears the navigation bar itself, and the
            // tips scroll on under it.
            .windowInsetsPadding(WindowInsets.systemBars.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(64.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SettingsBackButton(onClick = onBackClick)
            Spacer(modifier = Modifier.weight(1f))
            Text(
                text = stringResource(R.string.tip_position, pager.currentPage + 1, tips.size),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(end = 24.dp),
            )
        }
        // Read and Next float in the bar's pill (YOI-54: no fixed bottom bar); a tip scrolls on
        // under it, its picture breaking into the pill's halftone field as Home's feed does.
        FloatingActionsBox(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            actions = { buttonHeight ->
                // Its own button for each tip: turning to one already read is no change of state.
                key(current) {
                    val isRead = current in read
                    // Tick, width and colours are one move between the two states, and Next gives way with it.
                    val reduced = LocalMotionProfile.current == MotionProfile.AdaptiveReduced
                    val rest = ToggleButtonDefaults.colors()
                    val fade = if (reduced) snap() else YoinMotion.defaultEffectsSpec<Color>(role = YoinMotionRole.Standard)
                    val container by animateColorAsState(
                        if (isRead) rest.checkedContainerColor else rest.containerColor, fade, label = "readContainer",
                    )
                    val ink by animateColorAsState(
                        if (isRead) rest.checkedContentColor else rest.contentColor, fade, label = "readContent",
                    )
                    ToggleButton(
                        checked = isRead,
                        onCheckedChange = { checked ->
                            haptics.performClick()
                            store.setRead(current, checked)
                        },
                        shapes = ToggleButtonDefaults.shapesFor(buttonHeight),
                        colors = ToggleButtonDefaults.colors(
                            containerColor = container,
                            contentColor = ink,
                            checkedContainerColor = container,
                            checkedContentColor = ink,
                        ),
                        modifier = Modifier.height(buttonHeight).handPointer(),
                        elevation = null,
                    ) {
                        val room = rememberOpeningRoom()
                        AnimatedVisibility(
                            visible = isRead,
                            modifier = Modifier.measuresRoom(room),
                            enter = if (reduced) {
                                EnterTransition.None
                            } else {
                                YoinMotion.expandHorizontally(YoinMotionRole.Standard, expandFrom = Alignment.Start) +
                                    YoinMotion.fadeIn(YoinMotionRole.Standard)
                            },
                            exit = if (reduced) {
                                ExitTransition.None
                            } else {
                                YoinMotion.shrinkHorizontally(YoinMotionRole.Standard, shrinkTowards = Alignment.Start) +
                                    YoinMotion.fadeOut(YoinMotionRole.Standard)
                            },
                        ) {
                            Icon(
                                imageVector = YoinSymbols.Check,
                                contentDescription = null,
                                modifier = Modifier
                                    .growsWithRoom(room)
                                    .padding(end = ButtonDefaults.IconSpacing)
                                    .size(ButtonDefaults.IconSize),
                            )
                        }
                        Text(stringResource(R.string.tip_read), maxLines = 1)
                    }
                }
                Spacer(modifier = Modifier.width(FloatingBarItemGap))
                YoinButton(
                    onClick = {
                        haptics.performConfirm()
                        store.setRead(current, true)
                        val target = nextUnread
                        if (target == null) {
                            onBackClick()
                        } else {
                            scope.launch {
                                pager.animateScrollToPage(tips.indexOf(target), animationSpec = pageSpring)
                            }
                        }
                    },
                    contentPadding = YoinButtonDefaults.ExpressiveContentPadding,
                    modifier = Modifier
                        .weight(1f)
                        .height(buttonHeight)
                        .handPointer(),
                ) {
                    Text(
                        stringResource(if (nextUnread == null) R.string.tip_done else R.string.tip_next),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (nextUnread != null) {
                        Spacer(modifier = Modifier.width(ButtonDefaults.IconSpacing))
                        Icon(
                            imageVector = YoinSymbols.ChevronRight,
                            contentDescription = null,
                            modifier = Modifier.size(ButtonDefaults.IconSize),
                        )
                    }
                }
            },
        ) { bottomPadding ->
            HorizontalPager(
                state = pager,
                modifier = Modifier.fillMaxSize(),
                beyondViewportPageCount = 1,
            ) { index ->
                TipPage(
                    tip = tips[index],
                    page = index,
                    pager = pager,
                    background = page,
                    bottomPadding = bottomPadding,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }
}

/** One tip: how it is done (drawn), its symbol on an Expressive shape beside the title, then the text. */
@Composable
private fun TipPage(
    tip: HomeBubbleTip,
    page: Int,
    pager: PagerState,
    background: Color,
    bottomPadding: Dp,
    modifier: Modifier = Modifier,
) {
    val scroll = rememberScrollState()
    Box(
        // A long tip scrolls under the tide line below the back button's row, as any page under fixed
        // chrome, and on under the floating pill at the bottom.
        modifier = modifier
            .floatingActionsField(scroll, background)
            .verticalScroll(scroll),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = YoinPageWidths.Prose)
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .padding(top = 24.dp, bottom = bottomPadding),
        ) {
            // The picture is the page's graphic: under the pill it breaks into the halftone.
            TipIllustration(tip = tip, playing = pager.settledPage == page, modifier = Modifier.seamDissolve())
            Spacer(modifier = Modifier.height(28.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                TipTile(tip = tip, page = page, pager = pager)
                Spacer(modifier = Modifier.width(16.dp))
                Text(
                    text = stringResource(tip.title),
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier
                        .weight(1f)
                        .semantics { heading() },
                )
            }
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = stringResource(tip.shownText()),
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Normal),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = stringResource(R.string.tip_updated, rememberTipDay(tip)),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.outline,
            )
        }
    }
}

/** [HomeBubbleTip.updated] as the locale writes a date ("2026年11月4日", "Nov 4, 2026"). */
@Composable
internal fun rememberTipDay(tip: HomeBubbleTip): String {
    val locale = LocalConfiguration.current.locales[0]
    return remember(tip, locale) {
        tip.updated.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale))
    }
}

/**
 * The tip's symbol on its shape. Swiping drives it straight from the pager
 * (draw phase only): it turns and shrinks a little as its page slides away;
 * arriving, the shape grows in from the previous tip's on the spatial spring.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun TipTile(tip: HomeBubbleTip, page: Int, pager: PagerState) {
    val colors = MaterialTheme.colorScheme
    val own = tipPolygon(page)
    val morph = remember(page) { Morph(tipPolygon(page - 1), own) }
    val grown = remember(page) { Animatable(if (pager.currentPage == page) 1f else 0f) }
    val spring = YoinMotion.spatialSpring<Float>()
    LaunchedEffect(pager, page) {
        snapshotFlow { pager.settledPage == page }.collect { settled ->
            if (settled) grown.animateTo(1f, spring) else grown.snapTo(0f)
        }
    }
    val restShape = own.toShape()
    // Only the grown / growing switch recomposes; the growth itself is read
    // when the outline resolves.
    val settled by remember(grown) { derivedStateOf { grown.value >= 1f } }
    val growingShape = remember(morph, grown) { MorphProgressShape(morph) { grown.value } }
    val shape = if (settled) restShape else growingShape
    Box(
        modifier = Modifier
            .size(TipTileSize)
            .graphicsLayer {
                val offset = (pager.currentPage - page + pager.currentPageOffsetFraction).coerceIn(-1f, 1f)
                rotationZ = offset * TipTileTurnDegrees
                val shrink = 1f - offset.absoluteValue * TipTileShrink
                scaleX = shrink
                scaleY = shrink
            }
            .background(colors.primaryContainer, shape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = tip.icon,
            contentDescription = null,
            tint = colors.onPrimaryContainer,
            modifier = Modifier.size(TipSymbolSize),
        )
    }
}

/** A different silhouette per tip, so paging reads as moving on. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
private fun tipPolygon(index: Int): RoundedPolygon = when (Math.floorMod(index, 6)) {
    0 -> MaterialShapes.Cookie9Sided
    1 -> MaterialShapes.Clover4Leaf
    2 -> MaterialShapes.Sunny
    3 -> MaterialShapes.Cookie6Sided
    4 -> MaterialShapes.Gem
    else -> MaterialShapes.Pentagon
}

private val TipTileSize = 64.dp
private val TipSymbolSize = 30.dp
private const val TipTileTurnDegrees = 40f
private const val TipTileShrink = 0.2f

@Preview(showBackground = true)
@Composable
private fun TipScreenPreview() {
    YoinTheme {
        CompositionLocalProvider(LocalTipReadStore provides InMemoryTipReadStore()) {
            TipScreen(startTip = HomeBubbleTip.PlayModes, onBackClick = {}, modifier = Modifier.fillMaxSize())
        }
    }
}
