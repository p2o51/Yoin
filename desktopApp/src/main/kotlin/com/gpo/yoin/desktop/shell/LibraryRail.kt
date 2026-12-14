package com.gpo.yoin.desktop.shell

import com.gpo.yoin.desktop.pages.prefetchOnHover
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gpo.yoin.desktop.app.Route
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.data.ItemKind
import com.gpo.yoin.desktop.data.LibraryItem
import com.gpo.yoin.desktop.ported.component.BackdropArtwork
import com.gpo.yoin.desktop.ported.component.ratingLabel
import com.gpo.yoin.desktop.ported.theme.YoinMotion
import com.gpo.yoin.desktop.ported.theme.YoinShapeTokens
import com.gpo.yoin.desktop.res.Res
import com.gpo.yoin.desktop.res.a11y_playing
import com.gpo.yoin.desktop.res.menu_play
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import com.gpo.yoin.desktop.res.filter_albums
import com.gpo.yoin.desktop.res.filter_all
import com.gpo.yoin.desktop.res.filter_artists
import com.gpo.yoin.desktop.res.filter_playlists
import com.gpo.yoin.desktop.res.kind_artist
import com.gpo.yoin.desktop.res.kind_playlist
import com.gpo.yoin.desktop.res.rail_collapse
import com.gpo.yoin.desktop.res.rail_expand
import com.gpo.yoin.desktop.res.rail_title
import com.gpo.yoin.symbols.YoinSymbols
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import com.gpo.yoin.desktop.app.latencyTarget
import androidx.compose.foundation.LocalIndication

/** The rail's shelf: what was played lately first, then the playlists, then a few artists (loaded in parallel). */
suspend fun loadShelf(app: YoinApp): List<LibraryItem> {
    val lib = app.library.value ?: return emptyList()
    return coroutineScope {
        val recent = async { runCatching { lib.recentlyPlayed(24) }.getOrDefault(emptyList()) }
        val playlists = async { runCatching { lib.playlists() }.getOrDefault(emptyList()) }
        val newest = async { runCatching { lib.recentlyAdded(16) }.getOrDefault(emptyList()) }
        val artists = async { runCatching { lib.artists() }.getOrDefault(emptyList()).take(6) }
        val r = recent.await()
        (r.take(10) + playlists.await().take(8) + newest.await() + r.drop(10) + artists.await()).distinctBy { it.key }
    }
}

/**
 * The left library rail (prototype V1 .rail): collapsed, a column of covers on their Yoin shapes, the open
 * page's and the playing one's marked on the edge; expanded, the shelf with filters and titles. ⌘B toggles it.
 */
@Composable
fun LibraryRail(app: YoinApp, m: ShellLayout.Metrics, modifier: Modifier = Modifier) {
    androidx.compose.runtime.SideEffect { com.gpo.yoin.desktop.app.LatencyProbe.count("rail") }
    val (load, _) = rememberLoad(app.libraryEpoch) { loadShelf(app) }
    val rawItems = (load as? Load.Ready)?.value.orEmpty()
    // A playlist deleted here leaves at once; one renamed shows its new name (Mac 0.8 WP12).
    val hiddenPlaylists = app.hiddenPlaylists.toSet()
    val items = remember(rawItems, hiddenPlaylists, app.playlistsEpoch) {
        rawItems.filterNot { it.kind == ItemKind.PLAYLIST && it.id in hiddenPlaylists }.map(app::shownPlaylist)
    }
    // YOI-61 phase 4: narrow store & playback slices so clicks (libraryOpens), plays and volume drags never recompose the rail.
    val shownAlbumScores by remember(app) { app.store.data.map { it.shownAlbumScores }.distinctUntilChanged() }
        .collectAsState(app.store.data.value.shownAlbumScores)
    val playingAlbum by remember(app) { app.playback.map { it.current?.let { t -> app.itemFor(t).albumId } }.distinctUntilChanged() }
        .collectAsState(app.playback.value.current?.let { app.itemFor(it).albumId })
    var filter by remember { mutableStateOf("all") }
    val shown = remember(items, m.railExpanded, filter) {
        if (!m.railExpanded || filter == "all") items else items.filter {
            when (filter) {
                "albums" -> it.kind == ItemKind.ALBUM
                "playlists" -> it.kind == ItemKind.PLAYLIST
                else -> it.kind == ItemKind.ARTIST
            }
        }
    }
    val labels = menuLabels()
    val scope = rememberCoroutineScope()
    Box(modifier.fillMaxHeight().width(m.railWidth.dp).clip(YoinShapeTokens.ExtraLarge).background(MaterialTheme.colorScheme.surfaceContainerLow)) {
        Column(Modifier.fillMaxSize()) {
            AnimatedVisibility(m.railExpanded, enter = fadeIn(YoinMotion.defaultEffectsSpec()), exit = fadeOut(YoinMotion.fastEffectsSpec())) {
                Column(Modifier.padding(start = 16.dp, end = 8.dp, top = 12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(Res.string.rail_title), color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold), modifier = Modifier.weight(1f))
                        RoundKey(YoinSymbols.ChevronLeft, stringResource(Res.string.rail_collapse), app::toggleRail, keys = "$CMD B", size = 36.dp)
                    }
                    Row(Modifier.padding(top = 8.dp, bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("all" to Res.string.filter_all, "albums" to Res.string.filter_albums, "playlists" to Res.string.filter_playlists, "artists" to Res.string.filter_artists)
                            .forEach { (k, r) -> Chip(stringResource(r), filter == k) { filter = k } }
                    }
                }
            }
            val railList = androidx.compose.foundation.lazy.rememberLazyListState()
            Box(Modifier.weight(1f).fillMaxWidth()) {
            LazyColumn(
                Modifier.fillMaxSize(), state = railList,
                contentPadding = PaddingValues(vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(if (m.railExpanded) 2.dp else 8.dp),
            ) {
                items(shown, key = { it.key }) { item ->
                    // An album's score (yours, else the mean of its rated songs): the collapsed rail's tooltip only — the
                    // rail itself shows no score, collapsed or expanded (YOI-43 round 2: "keep it minimal").
                    val score = shownAlbumScores[item.key]?.takeIf { item.kind == ItemKind.ALBUM }
                    val now = item.kind == ItemKind.ALBUM && item.id == playingAlbum
                    RailItem(
                        app, item, m.railExpanded, now, score,
                        modifier = itemPlacement().latencyTarget("rail:" + item.key).contextMenu({ app.openMenu(it) }) { at -> itemMenu(app, labels, at, item, scope) },
                        onPlay = { scope.launch { app.playItem(item) } },
                    )
                }
            }
            if (m.railExpanded) PageScrollbar(railList)
            }
        }
        // The pull handle on the edge (prototype .rl-h).
        if (!m.railExpanded) {
            Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 8.dp)) {
                RoundKey(YoinSymbols.ChevronRight, stringResource(Res.string.rail_expand), app::toggleRail, keys = "$CMD B", size = 32.dp, iconSize = 18.dp)
            }
        }
    }
}

/**
 * A choice chip, Android's `FilterChip` (Settings' single choices, Library's filters): unselected = no fill, a 1 dp
 * outlineVariant edge and onSurfaceVariant ink; selected = the secondaryContainer fill, no edge, a check leading the
 * label in onSecondaryContainer (Android passes `leadingIcon = Check` when selected). The check slides in on the fast
 * spatial spring and the colours cross on the effects spring, so a choice reads by shape as well as tone in both
 * themes (the dark scheme's secondaryContainer and surfaceContainerHighest are close in tone).
 */
@Composable
fun Chip(label: String, selected: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val bg by animateColorAsState(if (selected) scheme.secondaryContainer else Color.Transparent, YoinMotion.fastEffectsSpec())
    val edge by animateColorAsState(if (selected) Color.Transparent else scheme.outlineVariant, YoinMotion.fastEffectsSpec())
    val ink by animateColorAsState(if (selected) scheme.onSecondaryContainer else scheme.onSurfaceVariant, YoinMotion.fastEffectsSpec())
    Row(
        Modifier.height(32.dp).clip(YoinShapeTokens.Full).background(bg)
            .border(1.dp, edge, YoinShapeTokens.Full)
            // YOI-61: a choice takes effect on the press.
            .desktopClickable(role = androidx.compose.ui.semantics.Role.Tab, focusShape = YoinShapeTokens.Full, onClick = onClick)
            // VoiceOver: a choice among the chips, read as selected or not (filters, appearance, stream quality).
            .semantics { this.selected = selected }
            .padding(start = if (selected) 8.dp else 12.dp, end = 12.dp)
            .animateContentSize(YoinMotion.fastSpatialSpring()),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (selected) {
            androidx.compose.material3.Icon(YoinSymbols.Check, null, Modifier.padding(end = 6.dp).size(18.dp), tint = ink)
        }
        Text(label, style = MaterialTheme.typography.labelLarge, color = ink)
    }
}


/**
 * One rail entry. The open page's entry is marked by the accent bar on the rail's edge only (YOI-43: no
 * tinted box behind it); the playing record, when it isn't the open one, by a short tick in the same place.
 * Each cover sits on its entity's Yoin shape (Home's backdrop), which morphs into the triangle on hover; no score
 * on the rail (the collapsed rail's tooltip carries it).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RailItem(
    app: YoinApp,
    item: LibraryItem,
    expanded: Boolean,
    now: Boolean,
    score: Float?,
    modifier: Modifier,
    onPlay: () -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val open = when (val r = app.nav.current) {
        is Route.Album -> item.kind == ItemKind.ALBUM && r.id == item.id
        is Route.Playlist -> item.kind == ItemKind.PLAYLIST && r.id == item.id
        is Route.Artist -> item.kind == ItemKind.ARTIST && r.id == item.id
        else -> false
    }
    // Expanded rows: the theme's state layer on hover and press (instant). Collapsed: the cover's own hover morph.
    // The edge mark: the open entry's full bar; the playing one's short tick.
    val barHeight by animateFloatAsState(
        when {
            open -> 28f
            now -> 10f
            else -> 0f
        },
        YoinMotion.spatialSpring(),
    )
    val scoreText = score?.let { ratingLabel(it) }
    val playingLabel = stringResource(Res.string.a11y_playing)
    val playLabel = stringResource(Res.string.menu_play)
    val sub = when (item.kind) {
        ItemKind.PLAYLIST -> stringResource(Res.string.kind_playlist)
        ItemKind.ARTIST -> stringResource(Res.string.kind_artist)
        else -> item.subtitle.orEmpty()
    }
    val content = @Composable {
        Row(
            modifier.fillMaxWidth().padding(horizontal = if (expanded) 8.dp else 0.dp)
                .prefetchOnHover(app, item)
                .clip(RoundedCornerShape(12.dp))
                // YOI-61: the press opens; the second click of a double-click (macOS's click count) plays, the page
                // staying put — the first click is never held back to wait for it.
                .desktopClickable(
                    interactionSource = source,
                    indication = if (expanded) LocalIndication.current else null,
                    focusShape = RoundedCornerShape(12.dp),
                    onDoubleClick = onPlay,
                ) { app.open(item) }
                // VoiceOver: the collapsed rail is covers only — name each ("Title, Album / Playlist / Artist"), the open
                // one selected, the playing one said so; double-click's play is an action.
                .semantics(mergeDescendants = true) {
                    contentDescription = listOf(item.title, sub).filter { it.isNotBlank() }.joinToString(", ")
                    if (open) this.selected = true
                    if (now) stateDescription = playingLabel
                    customActions = listOf(androidx.compose.ui.semantics.CustomAccessibilityAction(playLabel) { onPlay(); true })
                }
                .padding(horizontal = if (expanded) 8.dp else 0.dp, vertical = if (expanded) 6.dp else 0.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = if (expanded) Arrangement.Start else Arrangement.Center,
        ) {
            Box {
                // The bar sits 4 dp in from the rail's edge either way: collapsed, the item is centred in the rail.
                val artSize = if (expanded) RAIL_ART_EXPANDED else RAIL_ART_COLLAPSED
                val barX = if (expanded) (-12).dp else -((ShellLayout.RAIL_COLLAPSED.dp - artSize) / 2 - 4.dp)
                Box(
                    Modifier.testTag(RailTags.mark(item.key)).align(Alignment.CenterStart).offset(x = barX)
                        .width(3.dp).height(barHeight.dp).clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = if (open) 1f else 0.7f)),
                )
                // The cover on its entity's Yoin shape, as on Home (Android WidgetBackdropArtwork: album → Bun,
                // playlist → Ghostish, tinted from the cover); hover morphs the shape into the triangle. Artists
                // stay a clean circle (no hover lift on the desktop, YOI-61). No score on the rail (owner, YOI-43 round 2).
                BackdropArtwork(
                    item.coverUrl, item.kind,
                    Modifier.testTag(RailTags.art(item.key)),
                    size = artSize,
                    interactionSource = source,
                )
            }
            if (expanded) {
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text(
                        item.title, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = if (open || now) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
    val tipSub = listOfNotNull(sub.ifBlank { null }, scoreText).joinToString(" · ").ifBlank { null }
    if (expanded) content() else Tip(item.title, tipSub) { content() }
}

/** Test tags for the rail. */
object RailTags {
    fun mark(key: String) = "rail.mark.$key"
    fun art(key: String) = "rail.art.$key"
}

/** The rail's artwork: the Yoin shape with the cover at 72 % in its corner (collapsed ≈ 40 dp cover, expanded ≈ 35). */
val RAIL_ART_COLLAPSED = 56.dp
val RAIL_ART_EXPANDED = 48.dp
