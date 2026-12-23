package com.gpo.yoin.ui.home

import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.ui.component.MarqueeText
import com.gpo.yoin.ui.component.rememberLetterCoverColors
import com.gpo.yoin.ui.component.albumDisplayName
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.heightIn
import android.text.format.DateFormat
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.togetherWith
import com.gpo.yoin.ui.component.AlbumVersionTitle
import com.gpo.yoin.ui.component.CoverBandBadges
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.MotionProfile
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gpo.yoin.R
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.common.asString
import com.gpo.yoin.ui.component.ExpressiveBackdropColors
import com.gpo.yoin.ui.component.ExpressiveMediaArtwork
import com.gpo.yoin.ui.component.rememberHeldMorphShape
import com.gpo.yoin.ui.component.rememberPressMorphShape
import com.gpo.yoin.ui.component.elasticPress
import com.gpo.yoin.ui.component.noRippleClickable
import com.gpo.yoin.ui.component.rememberExpressiveBackdropColors
import com.gpo.yoin.ui.component.seamDissolve
import com.gpo.yoin.ui.component.seamFade
import com.gpo.yoin.ui.experience.LocalYoinWindowInfo
import com.gpo.yoin.shared.home.homeGridColumns
import com.gpo.yoin.shared.home.homeGridCoverDp
import com.gpo.yoin.ui.home.edit.HomeRowsBody
import com.gpo.yoin.ui.home.edit.LocalHomeEditCardScope
import com.gpo.yoin.ui.home.edit.homeEditCard
import com.gpo.yoin.ui.home.edit.homeRowsCard
import com.gpo.yoin.ui.home.edit.homeEditInteractive
import com.gpo.yoin.ui.home.edit.homeEditSectionTitle
import com.gpo.yoin.ui.memories.MemoryEntityType
import com.gpo.yoin.ui.theme.GoogleSansFlex
import com.gpo.yoin.ui.theme.YoinArtworkShapes
import com.gpo.yoin.ui.theme.YoinSerifTitle
import com.gpo.yoin.ui.theme.withTabularFigures
import java.util.Calendar
import kotlin.math.roundToInt
import com.gpo.yoin.ui.component.YoinDropdownMenuItem
import com.gpo.yoin.ui.component.YoinDropdownMenu
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.geometry.Rect
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import com.gpo.yoin.data.model.albumNameWithoutVersion

// The compact "1×1" cover is 100dp wide in the Figma; the backdrop shape fills
// it while the artwork sits at ~73/100 in the bottom-right so the shape peeks
// out around it. The wide "1×2" card reuses that same 100dp cover on the left.
// Panes of 3+ feed units size it off the column instead (HomeWidgetGridAdaptive.kt).
private val WidgetCoverSize = 100.dp
private const val WidgetCommentMaxLines = 3
private const val WidgetArtworkFraction = 0.72f

// Column counts (jbiGridSpec): a phone keeps the Figma 3-column, 12-cell
// grid; panes of 3+ feed units seat a deeper shelf on a seeded template of
// phone-sized columns (HomeJbiTemplate.kt).

/**
 * Which backdrop shape sits behind a cover — the "题材" mapping recovered from
 * the original ExpressiveBackdrop: entity type → Material 3 expressive shape.
 */
internal enum class WidgetShapeKind {
    Album,
    Song,
    Playlist,
    Artist,
}

internal fun MemoryEntityType.toWidgetShapeKind(): WidgetShapeKind = when (this) {
    MemoryEntityType.ALBUM -> WidgetShapeKind.Album
    MemoryEntityType.SONG -> WidgetShapeKind.Song
    MemoryEntityType.PLAYLIST -> WidgetShapeKind.Playlist
}

/**
 * The design-language section heading shared by the home feed sections.
 * Inside a Home edit block it offers TalkBack "Edit Home" outside edit mode;
 * anywhere else it is plain text.
 */
@Composable
internal fun HomeSectionTitle(
    text: String,
    modifier: Modifier = Modifier,
) {
    val title = @Composable { m: Modifier ->
        Text(
            text = text,
            style = MaterialTheme.typography.titleLarge.copy(
                fontWeight = FontWeight.SemiBold,
                fontFamily = GoogleSansFlex,
                fontSize = 18.sp,
            ),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            modifier = m
                .homeEditSectionTitle()
                .seamFade(),
        )
    }
    // Two columns: every title sits on the centre line of the same 40dp row (HomeGridTokens.TitleRow),
    // so the two halves of a row line up.
    if (LocalHomeGridHeight.current != null) {
        Box(
            modifier = modifier.heightIn(min = HomeGridTokens.TitleRow),
            contentAlignment = Alignment.CenterStart,
        ) { title(Modifier) }
    } else {
        title(modifier)
    }
}

/**
 * The home widget grid (Figma node 405:361, "Memories" visual language). On a
 * phone: a masonry over a 3-column grid where a wide "1×2" card spans two
 * columns and shares its row with compact "1×1" covers; unpaired covers fill
 * full rows. On panes of 3+ feed units: a seeded template of phone-sized
 * columns mixing lying signal cards and covers
 * (HomeJbiTemplate.kt). Cards are plain taps — album/playlist push their
 * detail, songs play, memory cards push into the Memories deck. No
 * predictive-back choreography.
 */
@Composable
internal fun HomeWidgetGridSection(
    title: String,
    cards: List<HomeWidgetCard>,
    extractBackdropColors: Boolean,
    onCardClick: (HomeWidgetTarget) -> Unit,
    modifier: Modifier = Modifier,
    // The row preset (D1, HomeRowPresets.kt); L is the composition from before presets.
    rows: HomeRowPreset = HomeRowPreset.Default,
    // Raw album id → the memory mark a plain album cover wears (HomeAlbumMemoryMark.kt).
    memoryMarks: Map<String, HomeAlbumMemoryMark> = emptyMap(),
    // Edit mode's "not now" bubble on a tapped card (HomeJbiHidden.kt); null = no bubble.
    onHideCard: ((HomeWidgetCard, JbiHideSpan) -> Unit)? = null,
) {
    if (cards.isEmpty()) return
    // Two columns (HomeGridUnits.kt): one aligned row of covers a unit, no stagger, the row count from
    // the units alone (never the window's height). The phone keeps its stagger below.
    val grid = LocalHomeGridHeight.current
    if (grid != null) {
        JbiUnitSection(
            title = title,
            cards = cards,
            units = grid.units.coerceIn(HomeSection.JumpBackIn.unitRange),
            extractBackdropColors = extractBackdropColors,
            onCardClick = onCardClick,
            memoryMarks = memoryMarks,
            onHideCard = onHideCard,
            modifier = modifier,
        )
        return
    }
    // Columns and path follow the container (HomeFeedDensity: jbiGridSpec) —
    // not LayoutMode: panes of 3+ feed units get as many phone-sized cover
    // columns as fit. Phones (≤ 2 units) and a landscape handset keep the
    // Row + weights + 100dp path below, byte for byte. Legacy100 is the hint
    // trial's before shot.
    val windowInfo = LocalYoinWindowInfo.current
    val coverFit = LocalHomeHintVariant.current.coverFit
    val gridSpec = when {
        coverFit == JbiCoverFit.Legacy100 ->
            legacyJbiGridSpec(windowInfo.feedUnits, windowInfo.isCompactHeight).copy(followColumn = false)
        else -> jbiGridSpec(windowInfo.feedUnits, windowInfo.feedCoverColumns, windowInfo.isCompactHeight)
    }
    // Panes of 3+ feed units seat the shelf on a seeded template (HomeJbiTemplate.kt):
    // the same cards always land the same way. Null = too few cards for even two
    // rows — the plain column grid below takes them. This is the L template;
    // the other presets grow or trim it (jbiRowLadder).
    val layout = remember(cards, gridSpec) {
        if (gridSpec.templated) {
            jbiLayout(
                cards = cards,
                columns = gridSpec.columns,
                rows = gridSpec.rows,
                seed = jbiLayoutSeed(cards),
            )
        } else {
            null
        }
    }
    // A card taken off the shelf (edit mode's "not now") re-packs it like a template change
    // does — the crossfade below on the effects springs, the height on the spatial one —
    // instead of its neighbours snapping into its place.
    val removals = rememberShelfRemovals(cards)
    // A template or removal change at the same width crossfades into a new composition; a new grid
    // spec (the width moving) re-seats the shelf in the one it has (HomeContentGenerations).
    val generations = remember { HomeContentGenerations<JbiContent>() }
    val packed = JbiContent(gridSpec, cards, layout, rows, removals)
    val generation = generations.of(packed) { old, new -> old.key != new.key && old.spec == new.spec }
    val content = packed.copy(generation = generation)
    val reduced = LocalMotionProfile.current == MotionProfile.AdaptiveReduced
    val heightSpec = YoinMotion.spatialSpring<Float>()
    val cardScope = LocalHomeEditCardScope.current
    val places = remember { JbiCardPlaces() }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        HomeSectionTitle(text = title)
        Box {
            // A template or removal change at the same width re-packs the grid: crossfade
            // it, with the section's height on a spatial spring — never a hard cut.
            // A column-count or path change (the width moving) re-packs it in the one
            // composition, and a row preset updates in place (edit mode's resize
            // interpolates it).
            val swap = remember { HomeInstantSwap() }
            AnimatedContent(
                targetState = content,
                contentKey = { it.generation },
                transitionSpec = {
                    // A new grid SPEC is the width moving (the column or the
                    // Now Playing panel opening or closing, a rotation): the
                    // shelf takes its new layout in place, once — a crossfade
                    // there ghosted the whole page at the tap (2026-11-12).
                    // A template / removal change at the same width still fades.
                    swap.instant = reduced || initialState.spec != targetState.spec
                    if (swap.instant) {
                        ContentTransform(EnterTransition.None, ExitTransition.None, sizeTransform = null)
                    } else {
                        // No SizeTransform: its animated WIDTH lags a container
                        // that is shrinking under a column spring, and the parent
                        // centres the overflow. springHeight eases the height.
                        YoinMotion.fadeIn(role = YoinMotionRole.Standard) togetherWith
                            YoinMotion.fadeOut(role = YoinMotionRole.Standard) using null
                    }
                },
                label = "jbiGrid",
                modifier = Modifier.springHeight(spec = heightSpec, key = content.key, enabled = !reduced),
            ) { state ->
                val columns = state.spec.columns
                val followColumn = state.spec.followColumn
                // The packed paths keep the phone's 3 × 4 shelf at L (rows × columns at
                // the other presets); the VM supplies a deeper list for the templates.
                val ladder = remember(state.spec, state.cards, state.layout) {
                    jbiRowLadder(state.spec, state.cards, state.layout)
                }
                Box(
                    Modifier
                        .heightOfIncomingOnly { transition.targetState == EnterExitState.PostExit }
                        .drawIncomingOnly(swap) { transition.targetState == EnterExitState.PostExit },
                ) {
                    HomeRowsBody(
                        track = cardScope?.rows,
                        engine = cardScope?.rowsEngine,
                        ladder = ladder,
                        preset = state.rows,
                        reduced = reduced,
                        owner = transition.targetState != EnterExitState.PostExit,
                    ) { stop ->
                        when (val composition = stop.payload) {
                            is JbiPresetLayout.Template -> JbiTemplateGrid(
                                seated = composition.layout,
                                coverFit = coverFit,
                                memoryMarks = memoryMarks,
                                extractBackdropColors = extractBackdropColors,
                                onCardClick = onCardClick,
                                places = places,
                            )
                            is JbiPresetLayout.Packed -> JbiPackedGrid(
                                rows = composition.rows,
                                columns = columns,
                                followColumn = followColumn,
                                coverFit = coverFit,
                                memoryMarks = memoryMarks,
                                extractBackdropColors = extractBackdropColors,
                                onCardClick = onCardClick,
                                places = places,
                            )
                        }
                    }
                }
            }
            if (onHideCard != null) {
                JbiHideBubble(
                    cards = cards,
                    places = places,
                    onHide = onHideCard,
                    modifier = Modifier.matchParentSize(),
                )
            }
        }
    }
}

/**
 * Jump Back In on the grid: the title row, then [units] rows of covers
 * (U − 44 square, two caption lines under), as many columns as fit
 * ([homeGridColumns]), and the few signal cards two columns wide that the
 * shelf's budget allows ([homeGridJbiSeat]: one at most in a half). Cards
 * past the last row wait for a larger count.
 */
@Composable
private fun JbiUnitSection(
    title: String,
    cards: List<HomeWidgetCard>,
    units: Int,
    extractBackdropColors: Boolean,
    onCardClick: (HomeWidgetTarget) -> Unit,
    memoryMarks: Map<String, HomeAlbumMemoryMark>,
    onHideCard: ((HomeWidgetCard, JbiHideSpan) -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val places = remember { JbiCardPlaces() }
    Column(modifier = modifier) {
        HomeSectionTitle(text = title)
        Box {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val cover = homeGridCoverDp().dp
                val columns = homeGridColumns(maxWidth.value)
                val half = LocalHomeColumn.current.half
                // The shelf's own signal budget, one 1×2 at most in a half, covers around it (HomeGridJbi.kt).
                val cells = remember(cards, columns, units, half) {
                    homeGridJbiSeat(cards, columns, units, half)
                }
                val coverRequestPx = with(LocalDensity.current) { cover.roundToPx() }
                HomeGridCells(cells = cells, columns = columns, gap = HomeGridTokens.ColumnGap) { cell ->
                    val card = cards[cell.index]
                    val cardModifier = Modifier
                        .homeEditCard(cell.index, card.cardMenu())
                        .jbiCardPlace(places, cell.index, card.stableId)
                    if (card.expanded) {
                        WidgetCard12(
                            card = card,
                            extractBackdropColors = extractBackdropColors,
                            onClick = { onCardClick(card.target) },
                            modifier = cardModifier,
                            coverRequestPx = coverRequestPx,
                        )
                    } else {
                        WidgetCoverBlock(
                            card = card,
                            extractBackdropColors = extractBackdropColors,
                            onClick = { onCardClick(card.target) },
                            modifier = cardModifier,
                            artworkModifier = Modifier.size(cover),
                            artworkRequestSizePx = coverRequestPx,
                            memoryMark = card.albumMemoryMark(memoryMarks),
                        )
                    }
                }
            }
            if (onHideCard != null) {
                JbiHideBubble(
                    cards = cards,
                    places = places,
                    onHide = onHideCard,
                    modifier = Modifier.matchParentSize(),
                )
            }
        }
    }
}

/**
 * Where each Jump Back In card is — its edit-mode index, its card and its
 * coordinates — for the "not now" bubble to stand on. Written as cards are
 * placed, read when a tap comes in; not state.
 */
internal class JbiCardPlaces {
    private val byIndex = HashMap<Int, Pair<String, LayoutCoordinates>>()

    fun place(index: Int, stableId: String, coordinates: LayoutCoordinates) {
        byIndex[index] = stableId to coordinates
    }

    fun at(index: Int): Pair<String, LayoutCoordinates>? = byIndex[index]?.takeIf { it.second.isAttached }
}

private fun Modifier.jbiCardPlace(places: JbiCardPlaces, index: Int, stableId: String): Modifier =
    onPlaced { places.place(index, stableId, it) }

/**
 * Edit mode's "not now" bubble (owner 2026-10-13): a tap on a card while
 * editing opens a menu over it — hide it for three days, or a week. Closes
 * on a pick, a tap elsewhere, or edit mode ending; it keeps standing on the
 * card it opened for while it folds away.
 */
@Composable
private fun JbiHideBubble(
    cards: List<HomeWidgetCard>,
    places: JbiCardPlaces,
    onHide: (HomeWidgetCard, JbiHideSpan) -> Unit,
    modifier: Modifier = Modifier,
) {
    val cardScope = LocalHomeEditCardScope.current ?: return
    val motion = cardScope.motion
    val editing = !cardScope.interactive()
    val tap = motion.cardTap?.takeIf { it.section == HomeSection.JumpBackIn && editing }
    val overlay = remember { arrayOfNulls<LayoutCoordinates>(1) }
    // The card the bubble stands on, and its bounds in this overlay — the
    // last ones kept while it folds away.
    var shown by remember { mutableStateOf<Pair<HomeWidgetCard, Rect>?>(null) }
    val open = tap != null && shown != null
    LaunchedEffect(tap, cards) {
        if (tap == null) return@LaunchedEffect
        val (id, coordinates) = places.at(tap.index) ?: return@LaunchedEffect motion.clearCardTap()
        val card = cards.firstOrNull { it.stableId == id } ?: return@LaunchedEffect motion.clearCardTap()
        val from = overlay[0]?.takeIf { it.isAttached } ?: return@LaunchedEffect motion.clearCardTap()
        shown = card to from.localBoundingBoxOf(coordinates, clipBounds = false)
    }
    LaunchedEffect(editing) {
        if (!editing) motion.clearCardTap()
    }
    val density = LocalDensity.current
    Box(modifier = modifier.onPlaced { overlay[0] = it }) {
        val (card, rect) = shown ?: return@Box
        Box(
            modifier = Modifier
                .offset { IntOffset(rect.left.roundToInt(), rect.top.roundToInt()) }
                .size(with(density) { rect.width.toDp() }, with(density) { rect.height.toDp() }),
        ) {
            YoinDropdownMenu(expanded = open, onDismissRequest = motion::clearCardTap) {
                JbiHideSpan.entries.forEach { span ->
                    YoinDropdownMenuItem(
                        text = stringResource(span.labelRes),
                        onClick = {
                            motion.clearCardTap()
                            onHide(card, span)
                        },
                    )
                }
            }
        }
    }
}

internal val JbiHideSpan.labelRes: Int
    get() = when (this) {
        JbiHideSpan.ThreeDays -> R.string.home_jbi_hide_three_days
        JbiHideSpan.OneWeek -> R.string.home_jbi_hide_week
    }

/** What a Jump Back In card renders as, for the row resize's matching (a cover, or a lying signal card). */
private enum class JbiCardLook { Cover, Wide }

/** A seeded template of phone-sized columns (HomeJbiTemplate.kt). */
@Composable
private fun JbiTemplateGrid(
    seated: JbiLayout,
    coverFit: JbiCoverFit,
    memoryMarks: Map<String, HomeAlbumMemoryMark>,
    extractBackdropColors: Boolean,
    onCardClick: (HomeWidgetTarget) -> Unit,
    places: JbiCardPlaces,
) {
    // Phone-sized columns, phone-sized covers: the column's
    // rhythm, but never past 128dp (a very wide window gets more
    // room per column once the 10 columns run out).
    val templateFit = if (coverFit == JbiCoverFit.PhoneRhythm) JbiCoverFit.Capped128 else coverFit
    val coverRequestPx = with(LocalDensity.current) { JbiCoverMax.roundToPx() }
    // Edit-mode card order = the template's reading order.
    val editIndex = remember(seated) { seated.cells.editCardIndex { it.card } }
    JbiSpanGrid(layout = seated, fit = templateFit, modifier = Modifier.fillMaxWidth()) { cell ->
        val card = cell.card
        val look = when (cell.piece.kind) {
            JbiPieceKind.WideSignal -> JbiCardLook.Wide
            JbiPieceKind.Cover -> JbiCardLook.Cover
        }
        val index = editIndex[card.stableId] ?: 0
        val editCard = Modifier
            .homeRowsCard(card.stableId, look)
            .homeEditCard(index, card.cardMenu())
            .jbiCardPlace(places, index, card.stableId)
        when (cell.piece.kind) {
            JbiPieceKind.WideSignal -> WidgetCard12(
                card = card,
                extractBackdropColors = extractBackdropColors,
                onClick = { onCardClick(card.target) },
                modifier = editCard,
                followColumn = true,
                coverFit = templateFit,
                coverRequestPx = coverRequestPx,
            )
            JbiPieceKind.Cover -> WidgetCoverBlock(
                card = card,
                extractBackdropColors = extractBackdropColors,
                onClick = { onCardClick(card.target) },
                modifier = editCard,
                artworkModifier = Modifier.jbiCoverSquare(templateFit),
                artworkRequestSizePx = coverRequestPx,
                memoryMark = card.albumMemoryMark(memoryMarks),
            )
        }
    }
}

/**
 * The packed shelf ([packWidgetRows]): the phone's Row + weights + 100dp
 * path, or (a pane too short on cards for its template, the pre-template
 * trial) the true-column grid with covers following the column.
 */
@Composable
private fun JbiPackedGrid(
    rows: List<List<HomeWidgetCard>>,
    columns: Int,
    followColumn: Boolean,
    coverFit: JbiCoverFit,
    memoryMarks: Map<String, HomeAlbumMemoryMark>,
    extractBackdropColors: Boolean,
    onCardClick: (HomeWidgetTarget) -> Unit,
    places: JbiCardPlaces,
) {
    // Edit-mode card order on the packed paths: row-major.
    val rowEditIndex = remember(rows) { rows.flatten().editCardIndex { it } }
    fun Modifier.card(card: HomeWidgetCard): Modifier {
        val index = rowEditIndex[card.stableId] ?: 0
        return this
            .homeRowsCard(card.stableId, if (card.expanded) JbiCardLook.Wide else JbiCardLook.Cover)
            .homeEditCard(index, card.cardMenu())
            .jbiCardPlace(places, index, card.stableId)
    }
    if (followColumn) {
        // Decode at the largest cover the column can grow to.
        val coverRequestPx = with(LocalDensity.current) { JbiCoverMax.roundToPx() }
        JbiColumnGrid(
            rows = rows,
            columns = columns,
            modifier = Modifier.fillMaxWidth(),
        ) { card ->
            if (card.expanded) {
                WidgetCard12(
                    card = card,
                    extractBackdropColors = extractBackdropColors,
                    onClick = { onCardClick(card.target) },
                    modifier = Modifier.card(card),
                    followColumn = true,
                    coverRequestPx = coverRequestPx,
                )
            } else {
                WidgetCoverBlock(
                    card = card,
                    extractBackdropColors = extractBackdropColors,
                    onClick = { onCardClick(card.target) },
                    modifier = Modifier.card(card),
                    artworkModifier = Modifier.jbiCoverSquare(coverFit),
                    artworkRequestSizePx = coverRequestPx,
                    memoryMark = card.albumMemoryMark(memoryMarks),
                )
            }
        }
    } else {
        // The phone path, as before (its rows in their own 16dp stack).
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            rows.forEach { row ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    // A 1×2 is taller than the 1×1 beside it; top-align so the cover
                    // block hangs from the same line and the review copy runs below.
                    verticalAlignment = Alignment.Top,
                ) {
                    var units = 0
                    row.forEach { card ->
                        // Keyed so a preset's re-pack carries each card's state along.
                        key(card.stableId) {
                            if (card.expanded) {
                                units += 2
                                WidgetCard12(
                                    card = card,
                                    extractBackdropColors = extractBackdropColors,
                                    onClick = { onCardClick(card.target) },
                                    modifier = Modifier.card(card).weight(2f),
                                )
                            } else {
                                units += 1
                                WidgetCoverBlock(
                                    card = card,
                                    extractBackdropColors = extractBackdropColors,
                                    onClick = { onCardClick(card.target) },
                                    modifier = Modifier.card(card).weight(1f),
                                    memoryMark = card.albumMemoryMark(memoryMarks),
                                )
                            }
                        }
                    }
                    // Pad short rows so cards keep their column width instead of
                    // stretching across the leftover space.
                    repeat(columns - units) {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

/**
 * One grid composition with the cards it seats — the outgoing layer keeps its
 * own while it fades. [key] is what a crossfade answers to: the L template
 * when there is one (a re-seat on the same template updates in place), else
 * the packed path's spec, and each card taken off the shelf — never the row
 * preset, which updates in place.
 */
private data class JbiContent(
    val spec: JbiGridSpec,
    val cards: List<HomeWidgetCard>,
    val layout: JbiLayout?,
    val rows: HomeRowPreset,
    // How many times cards have been taken off the shelf ([ShelfRemovals]).
    val removals: Int = 0,
    // The composition it shows in (HomeContentGenerations): the crossfade's key.
    val generation: Int = 0,
) {
    /** What re-packs the grid: its template (or spec) and removals. */
    val key: Any get() = (layout?.template ?: spec) to removals
}

/**
 * Counts the shelf's removals: a new card list that is the last one minus some
 * cards (a card hidden for a while). Any other change — a rotation of the
 * pools, a signal card arriving — leaves the count, so it updates in place as
 * before. Fed each new list once, in order.
 */
internal class ShelfRemovals {
    private var ids: Set<String>? = null
    private var count = 0

    fun next(cards: List<HomeWidgetCard>): Int {
        val now = cards.mapTo(HashSet()) { it.stableId }
        val before = ids
        if (before != null && now.size < before.size && before.containsAll(now)) count++
        ids = now
        return count
    }
}

@Composable
private fun rememberShelfRemovals(cards: List<HomeWidgetCard>): Int {
    val removals = remember { ShelfRemovals() }
    return remember(cards) { removals.next(cards) }
}

/** Each card's edit-mode index (wiggle parity, tap target) by stable id, in this list's order. */
private inline fun <T> List<T>.editCardIndex(card: (T) -> HomeWidgetCard): Map<String, Int> =
    withIndex().associate { (index, item) -> card(item).stableId to index }

/**
 * Pack the grid into rows of [columns] units — a 1×2 is two units, a 1×1 is
 * one. Each 1×2 shares its row with the next `columns - 2` 1×1 covers taken in
 * list order (alternating which side the wide card hugs so it doesn't always
 * cling to the same edge, mirroring the Figma masonry); the other rows are
 * full rows of 1×1 covers. Order otherwise follows the incoming ranking, so the
 * strongest cards still lead.
 *
 * The 1×2 rows are spread over the shelf ([jbiSpreadRows]) rather than
 * stacked at its top (owner 2026-11-14: a phone shelf pulled to six rows had
 * every memory in its first three, 「我希望它们出现得更均匀一些」): the first
 * on the first row, the next ones about rows ÷ cards apart.
 */
internal fun packWidgetRows(
    cards: List<HomeWidgetCard>,
    columns: Int,
): List<List<HomeWidgetCard>> {
    val wide = cards.filter { it.expanded }
    val compact = cards.filterNot { it.expanded }
    val fillPerWide = (columns - 2).coerceAtLeast(0)
    // The shelf's row count, as if every 1×2 row came first.
    var left = compact.size
    wide.forEach { _ -> left -= minOf(fillPerWide, left) }
    val rowCount = wide.size + (left + columns - 1) / columns
    val wideRows = jbiSpreadRows(wide.size, rowCount)
    val rows = mutableListOf<List<HomeWidgetCard>>()
    var w = 0
    var c = 0
    while (w < wide.size || c < compact.size) {
        // A wide row when its turn has come, or when a full row of covers now
        // would leave the wide rows still to come short of covers (a short
        // shelf packs as before: only its last row is partial).
        val coversAfterFullRow = compact.size - c - columns
        if (w < wide.size &&
            (rows.size >= wideRows[w] || coversAfterFullRow < fillPerWide * (wide.size - w))
        ) {
            val big = wide[w]
            val fill = compact.subList(c, minOf(c + fillPerWide, compact.size))
            c += fill.size
            rows += when {
                fill.isEmpty() -> listOf(big)
                w % 2 == 0 -> listOf(big) + fill
                else -> fill + big
            }
            w++
        } else {
            val end = minOf(c + columns, compact.size)
            rows += compact.subList(c, end).toList()
            c = end
        }
    }
    return rows
}

/**
 * The rows [count] cards take on a shelf of [rows] rows, spread evenly: card
 * `i` on row ⌈i × rows ÷ count⌉ — the first on the top row, the rest about
 * rows ÷ count apart, never two on one row. More cards than rows: one per
 * row from the top.
 */
internal fun jbiSpreadRows(count: Int, rows: Int): List<Int> =
    if (count > rows) {
        List(count) { it }
    } else {
        List(count) { i -> (i * rows + count - 1) / count }
    }

/**
 * The wide "1×2" card: the cover artwork on the left, a column on its right
 * with the rating (tinted to the cover), what it's based on, and — when
 * present — the review/note copy; the cover's title and subtitle run under
 * both, across the whole card ([JbiWideCardLayout]). [followColumn] (Medium+
 * panes) sizes the cover off the column instead of the fixed 100dp.
 */
@Composable
private fun WidgetCard12(
    card: HomeWidgetCard,
    extractBackdropColors: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    followColumn: Boolean = false,
    coverFit: JbiCoverFit = LocalHomeHintVariant.current.coverFit,
    coverRequestPx: Int? = null,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val backdropColors = rememberExpressiveBackdropColors(
        model = card.coverArtUrl,
        fallbackBaseColor = MaterialTheme.colorScheme.secondary,
        fallbackAccentColor = MaterialTheme.colorScheme.tertiary,
        enabled = extractBackdropColors,
    )
    // No tap haptic: browsing taps stay silent (haptic-feedback.md §D); the
    // press and the page it opens are the answer.
    JbiWideCardLayout(
        fit = coverFit,
        fixedCover = if (followColumn) null else WidgetCoverSize,
        modifier = modifier.noRippleClickable(
            interactionSource = interactionSource,
            enabled = homeEditInteractive(),
            onClick = onClick,
        ),
    ) {
        WidgetBackdropArtwork(
            model = card.coverArtUrl,
            kind = card.entityType.toWidgetShapeKind(),
            songId = (card.target as? HomeWidgetTarget.PlaySong)?.song?.id?.toString(),
            contentDescription = card.title,
            extractBackdropColors = extractBackdropColors,
            interactionSource = interactionSource,
            requestSizePx = coverRequestPx,
            version = card.version,
            explicit = card.explicit,
        )
        WidgetRatingColumn(card = card, backdropColors = backdropColors)
        WidgetCoverCaption(card = card)
    }
}

/** The right half of a [WidgetCard12]: the tinted rating, its basis, and the copy. */
@Composable
private fun WidgetRatingColumn(
    card: HomeWidgetCard,
    backdropColors: ExpressiveBackdropColors,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.seamFade(),
        // The rating's own line box already carries generous leading —
        // 3dp keeps the comment visually attached to its score.
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        card.shownRating()?.let { rating ->
            // The palette's base tone (L* capped at 0.62) reads fine on a
            // light surface but sinks into a dark one — use the brighter
            // accent tone there, same hue family. The score is set in the
            // regular weight; no score (N/A) is in the secondary text colour
            // instead of the tint (YOI-101).
            val ratingColor = when {
                card.ratingUnavailable -> MaterialTheme.colorScheme.onSurfaceVariant
                isSystemInDarkTheme() -> backdropColors.accentColor
                else -> backdropColors.baseColor
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                Text(
                    text = rating,
                    style = MaterialTheme.typography.headlineSmall.copy(
                        fontWeight = FontWeight.Normal,
                    ).withTabularFigures(),
                    color = ratingColor,
                )
                card.shownBasis()?.let { basis ->
                    Text(
                        text = basis,
                        style = MaterialTheme.typography.labelSmall.withTabularFigures(),
                        color = ratingColor.copy(alpha = 0.85f),
                        modifier = Modifier.padding(bottom = 3.dp),
                    )
                }
            }
        }
        card.comment?.let { comment ->
            // AI 拟题保留宋体；首页笔记正文继承主题的 Google Sans Flex。
            Text(
                text = comment,
                style = if (card.commentIsHeadline) {
                    MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = if (card.commentSerif) YoinSerifTitle else null,
                        fontSize = 17.sp,
                        lineHeight = 24.sp,
                    )
                } else {
                    MaterialTheme.typography.bodyMedium
                },
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = WidgetCommentMaxLines,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * The 1×1 cover: an entity-type backdrop shape with the artwork nested inside
 * it, then the title and subtitle. Used standalone in the grid and as the left
 * half of a [WidgetCard12]. [artworkModifier] sizes the backdrop: the fixed
 * 100dp cover, or a column-following square on Medium+ panes.
 */
@Composable
internal fun WidgetCoverBlock(
    card: HomeWidgetCard,
    extractBackdropColors: Boolean,
    modifier: Modifier = Modifier,
    interactionSource: MutableInteractionSource? = null,
    onClick: (() -> Unit)? = null,
    // At most 100dp, and square in a narrower cell (a short, narrow window).
    artworkModifier: Modifier = Modifier.widthIn(max = WidgetCoverSize).fillMaxWidth().aspectRatio(1f),
    artworkRequestSizePx: Int? = null,
    // A plain album cover's memory mark (HomeAlbumMemoryMark.kt); null = bare.
    memoryMark: HomeAlbumMemoryMark? = null,
) {
    val ownInteractionSource = interactionSource ?: remember { MutableInteractionSource() }
    // Only a standalone block takes its own tap (no haptic, as WidgetCard12);
    // nested in a 1×2 the card's own clickable answers.
    val clickModifier = if (onClick != null) {
        Modifier.noRippleClickable(
            interactionSource = ownInteractionSource,
            enabled = homeEditInteractive(),
            onClick = onClick,
        )
    } else {
        Modifier
    }
    // Spacing rhythm: the title + subtitle sit flush (their line-height
    // leading alone separates them) so they read as ONE text cluster, with a
    // single deliberate gap between that cluster and the artwork. A uniform
    // spacedBy here made every gap equal and the whole card read as loose,
    // unrelated lines.
    Column(
        modifier = modifier.then(clickModifier),
    ) {
        WidgetBackdropArtwork(
            model = card.coverArtUrl,
            kind = card.entityType.toWidgetShapeKind(),
            songId = (card.target as? HomeWidgetTarget.PlaySong)?.song?.id?.toString(),
            contentDescription = card.title,
            extractBackdropColors = extractBackdropColors,
            interactionSource = ownInteractionSource,
            modifier = artworkModifier,
            requestSizePx = artworkRequestSizePx,
            memoryMark = memoryMark,
            version = card.version,
            explicit = card.explicit,
        )
        Spacer(modifier = Modifier.height(5.dp))
        WidgetCoverCaption(card = card)
    }
}

@Composable
private fun HomeWidgetCard.shownSubtitle(): String = subtitleText?.asString() ?: subtitle

@Composable
private fun HomeWidgetCard.shownRating(): String? {
    val text = ratingText ?: return null
    return if (ratingUnavailable) stringResource(R.string.home_widget_rating_na) else text
}

@Composable
private fun HomeWidgetCard.shownBasis(): String? {
    val date = ratingBasisDateMillis
    if (date != null) return formatHomeMemoryDate(date)
    val text = ratingBasisText
    if (text != null) return text.asString()
    return ratingBasis
}

@Composable
@ReadOnlyComposable
private fun formatHomeMemoryDate(epochMillis: Long): String {
    val locale = LocalContext.current.resources.configuration.locales[0]
    val pattern = DateFormat.getBestDateTimePattern(locale, "MMMd")
    val calendar = Calendar.getInstance().apply { timeInMillis = epochMillis }
    return DateFormat.format(pattern, calendar).toString()
}

/**
 * The card's title, an album's without Apple Music's " - Single" / " - EP": cards are built that way, and a
 * Home snapshot written before they were still holds the service's name.
 */
private val HomeWidgetCard.shownTitle: String
    get() {
        if (entityType != MemoryEntityType.ALBUM) return title
        val provider = when (val t = target) {
            is HomeWidgetTarget.AlbumDetail -> MediaId.parseOrNull(t.albumId)?.provider
            is HomeWidgetTarget.MemoryFocus -> t.albumId?.provider
            else -> null
        }
        return albumDisplayName(title, provider)
    }

/** A cover's title + subtitle, flush — one text cluster (see [WidgetCoverBlock]). */
@Composable
private fun WidgetCoverCaption(card: HomeWidgetCard) {
    Column {
        // 歌曲/专辑名加大一档（用户裁决）；字体维持 GSF —— 宋体只属于 AI 拟题。
        val titleStyle = MaterialTheme.typography.titleMedium.copy(
            fontWeight = FontWeight.SemiBold,
            fontSize = 16.sp,
            lineHeight = 22.sp,
        )
        // The version tag and the "E" sit on the cover's backdrop band (CoverBandBadges); the title is clean.
        // The title scrolls rather than ending in "…" (YOI-71), as Home's shelf cards; still in Home edit.
        AlbumVersionTitle(
            name = albumNameWithoutVersion(card.shownTitle, card.version),
            version = null,
            titleStyle = titleStyle,
            modifier = Modifier.seamFade(),
            nameEllipsizes = false,
        ) { text, titleModifier ->
            MarqueeText(
                text = text,
                style = titleStyle,
                color = MaterialTheme.colorScheme.onSurface,
                running = homeEditInteractive() && LocalMotionProfile.current != MotionProfile.AdaptiveReduced,
                modifier = titleModifier,
            )
        }
        val subtitle = card.shownSubtitle()
        if (subtitle.isNotBlank()) {
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.seamFade(),
            )
        }
    }
}

/**
 * Static entity-type backdrop, the lightweight revival of the old
 * `ExpressiveBackdrop`: a filled [MaterialShapes] blob tinted to the cover's
 * palette, with the artwork nested at [WidgetArtworkFraction] in the
 * bottom-right so the shape peeks out around it. No morph / scale / FFT pulse —
 * those were the parts that cost frames and got cut; only the shape stays.
 * Shared by the widget grid and the Activities bento.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun WidgetBackdropArtwork(
    model: String?,
    kind: WidgetShapeKind,
    contentDescription: String,
    extractBackdropColors: Boolean,
    modifier: Modifier = Modifier,
    interactionSource: MutableInteractionSource? = null,
    // Fixed decode size for a cover whose size moves with its column, so it
    // never stays at the (smaller) size it first laid out at.
    requestSizePx: Int? = null,
    // An album cover's memory mark (HomeAlbumMemoryMark.kt): a sticker on the
    // cover's top-end corner. Null = a bare cover.
    memoryMark: HomeAlbumMemoryMark? = null,
    // The release's version tag ("全景声", "Deluxe") and its Explicit mark, set on the backdrop shape's
    // free band above the cover (CoverBandBadges) instead of after the title, which stays clean.
    version: String? = null,
    explicit: Boolean = false,
    // The release's kind ("EP", "Single"; coverKindTag), first on the same band.
    kindTag: String? = null,
    // False: the backdrop keeps its shape while pressed (Library's grid: one static clip per cover,
    // no per-frame morph).
    pressMorph: Boolean = true,
    // The band's badges' opacity, read at draw time: Library's grid ↔ list morph fades them out as the
    // cover shrinks to a list thumbnail (too small for them; the row's end carries them instead).
    bandAlpha: (() -> Float)? = null,
    // The song playing now (YOI-72): its backdrop holds the rounded Triangle
    // the press morphs to, so the playing cell stands out at a glance.
    current: Boolean = false,
    // The song this cover is (MediaId.toString()): it is [current] too while it's [LocalActiveSongId] (Home's
    // song covers, YOI-78). Null for albums, playlists and artists.
    songId: String? = null,
    // A playlist's name (its [contentDescription] everywhere): with no artwork the cover is its letter cover, and
    // the Ghostish behind it takes that cover's backdrop (LetterCover.kt). Null: the kind's icon.
    letterName: String? = contentDescription.takeIf { kind == WidgetShapeKind.Playlist },
    // Drawn in the cover's place, on its footprint (a Blend's collage); [model] still gives the backdrop its colours.
    cover: (@Composable (Modifier) -> Unit)? = null,
) {
    val activeSongId = LocalActiveSongId.current
    val playing = current || (songId != null && songId == activeSongId)
    // Artists render as a clean full circle — the app-wide portrait convention
    // (Library grid/list, Artist detail) — NOT the album/song/playlist
    // shape-peek. A rounded-rect artwork over a SoftBoom blob read as "square"
    // in the Activities bento; the card's own tinted container already carries
    // the palette wash, so the bare circle is enough (no backdrop tint needed).
    if (kind == WidgetShapeKind.Artist) {
        ExpressiveMediaArtwork(
            model = model,
            contentDescription = contentDescription,
            modifier = modifier.seamDissolve(),
            shape = CircleShape,
            fallbackIcon = widgetFallbackIcon(kind),
            interactionSource = interactionSource,
            tonalElevation = 1.dp,
            shadowElevation = 0.dp,
            requestSizePx = requestSizePx,
        )
        return
    }
    val backdropColors = rememberExpressiveBackdropColors(
        model = model,
        fallbackBaseColor = MaterialTheme.colorScheme.secondaryContainer,
        fallbackAccentColor = MaterialTheme.colorScheme.tertiaryContainer,
        enabled = extractBackdropColors,
    )
    // No artwork at all: the backdrop is the letter cover's own, not the palette fallback.
    val letterBackdrop = if (letterName != null && model.isNullOrBlank()) rememberLetterCoverColors(letterName).backdrop else null
    val backdropBase = letterBackdrop ?: backdropColors.baseColor
    val backdropPolygon = when (kind) {
        WidgetShapeKind.Album -> MaterialShapes.Bun
        WidgetShapeKind.Song -> MaterialShapes.Circle
        WidgetShapeKind.Playlist -> MaterialShapes.Ghostish
        // Unreached — the artist branch returns above; kept for exhaustiveness.
        WidgetShapeKind.Artist -> MaterialShapes.Circle
    }
    // Pressable content tweens its backdrop to the M3 Triangle token while
    // held (seamless RoundedPolygon morph), springing back on release.
    val backdropShape: Shape = if (interactionSource != null && pressMorph) {
        rememberPressMorphShape(backdropPolygon, interactionSource, held = playing)
    } else {
        rememberHeldMorphShape(backdropPolygon, held = playing)
    }
    // Backdrop shape and cover break up as one print (a card around it, if
    // any, takes over as the print).
    Box(modifier = modifier.seamDissolve()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .align(Alignment.TopStart)
                .clip(backdropShape)
                .background(backdropBase),
        )
        val coverModifier = Modifier
            .fillMaxSize(WidgetArtworkFraction)
            .align(Alignment.BottomEnd)
            .then(if (interactionSource != null) Modifier.elasticPress(interactionSource) else Modifier)
        if (cover != null) {
            cover(coverModifier)
        } else {
            ExpressiveMediaArtwork(
                model = model,
                contentDescription = contentDescription,
                modifier = coverModifier,
                // Covers stay square-ish rounded rects like the Figma; only the
                // backdrop shape behind them varies by entity type.
                shape = YoinArtworkShapes.Thumb,
                fallbackIcon = widgetFallbackIcon(kind),
                tonalElevation = 1.dp,
                shadowElevation = 0.dp,
                requestSizePx = requestSizePx,
                fallbackName = letterName,
            )
        }
        CoverBandBadges(
            version = version,
            explicit = explicit,
            coverFraction = WidgetArtworkFraction,
            bandColor = backdropBase,
            stickerRoom = kind == WidgetShapeKind.Album && memoryMark != null,
            kind = kindTag,
            modifier = Modifier
                .matchParentSize()
                .then(if (bandAlpha != null) Modifier.graphicsLayer { alpha = bandAlpha() } else Modifier),
        )
        if (kind == WidgetShapeKind.Album) {
            // On the cover's own footprint (pressed with it), its disc half
            // over the top edge at the end corner: inside the backdrop, so a
            // seam's dissolve layer never cuts it. Ink = the JBI score rule
            // once the palette is read (albumMemoryMarkInk).
            AlbumMemoryMarkSticker(
                mark = memoryMark,
                backdrop = backdropColors,
                modifier = Modifier
                    .fillMaxSize(WidgetArtworkFraction)
                    .align(Alignment.BottomEnd)
                    .then(if (interactionSource != null) Modifier.elasticPress(interactionSource) else Modifier)
                    .wrapContentSize(Alignment.TopEnd, unbounded = true)
                    .offset(y = -AlbumMemoryMarkLift)
            )
        }
    }
}

private fun widgetFallbackIcon(kind: WidgetShapeKind): ImageVector = when (kind) {
    WidgetShapeKind.Playlist -> YoinSymbols.Playlist
    WidgetShapeKind.Song -> YoinSymbols.MusicNote
    WidgetShapeKind.Album -> YoinSymbols.Album
    WidgetShapeKind.Artist -> YoinSymbols.Artist
}

/** The song playing now (its MediaId.toString()), for Home's song covers (YOI-78); null = none / not Home. */
internal val LocalActiveSongId = compositionLocalOf<String?> { null }
