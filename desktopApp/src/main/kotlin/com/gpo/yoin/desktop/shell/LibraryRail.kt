package com.gpo.yoin.desktop.shell

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.unit.sp
import com.gpo.yoin.desktop.app.Route
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.data.ItemKind
import com.gpo.yoin.desktop.data.LibraryItem
import com.gpo.yoin.desktop.image.CoverImage
import com.gpo.yoin.desktop.ported.component.ratingLabel
import com.gpo.yoin.desktop.ported.theme.YoinArtworkShapes
import com.gpo.yoin.desktop.ported.theme.YoinMotion
import com.gpo.yoin.desktop.ported.theme.YoinShapeTokens
import com.gpo.yoin.desktop.ported.theme.withTabularFigures
import com.gpo.yoin.desktop.res.Res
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
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

/** The rail's shelf: what was played lately first, then the playlists, then a few artists. */
suspend fun loadShelf(app: YoinApp): List<LibraryItem> {
    val lib = app.library.value ?: return emptyList()
    val recent = runCatching { lib.recentlyPlayed(24) }.getOrDefault(emptyList())
    val playlists = runCatching { lib.playlists() }.getOrDefault(emptyList())
    val newest = runCatching { lib.recentlyAdded(16) }.getOrDefault(emptyList())
    val artists = runCatching { lib.artists() }.getOrDefault(emptyList()).take(6)
    return (recent.take(10) + playlists.take(8) + newest + recent.drop(10) + artists).distinctBy { it.key }
}

/**
 * The left library rail (prototype V1 .rail): collapsed, a column of covers with their memory marks and
 * the playing one marked; expanded, the shelf with filters, titles and scores. ⌘B toggles it.
 */
@Composable
fun LibraryRail(app: YoinApp, m: ShellLayout.Metrics, modifier: Modifier = Modifier) {
    val (load, _) = rememberLoad(app.libraryEpoch) { loadShelf(app) }
    val items = (load as? Load.Ready)?.value.orEmpty()
    val store by app.store.data.collectAsState()
    val playing by app.playback.collectAsState()
    val playingAlbum = playing.current?.let { app.itemFor(it).albumId }
    var filter by remember { mutableStateOf("all") }
    val shown = if (!m.railExpanded || filter == "all") items else items.filter {
        when (filter) {
            "albums" -> it.kind == ItemKind.ALBUM
            "playlists" -> it.kind == ItemKind.PLAYLIST
            else -> it.kind == ItemKind.ARTIST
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
            LazyColumn(
                Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(if (m.railExpanded) 2.dp else 8.dp),
            ) {
                items(shown, key = { it.key }) { item ->
                    // An album's score (the mean of its rated songs) — only once it has one: an unrated album
                    // wears nothing (YOI-43: the dashed "no score yet" disc on every cover read as noise).
                    val score = store.albumScores[item.key]?.takeIf { item.kind == ItemKind.ALBUM }
                    val now = item.kind == ItemKind.ALBUM && item.id == playingAlbum
                    RailItem(
                        app, item, m.railExpanded, now, score,
                        modifier = Modifier.animateItem().contextMenu({ app.menu = it }) { at -> itemMenu(app, labels, at, item, scope) },
                        onPlay = { scope.launch { app.playItem(item) } },
                    )
                }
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

@Composable
fun Chip(label: String, selected: Boolean, onClick: () -> Unit) {
    val bg by animateColorAsState(
        if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHighest,
        YoinMotion.fastEffectsSpec(),
    )
    Box(
        Modifier.clip(YoinShapeTokens.Full).background(bg).pointerHoverIcon(PointerIcon.Hand)
            .combinedClickableCompat(onClick).padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            color = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
private fun Modifier.combinedClickableCompat(onClick: () -> Unit) = combinedClickable(onClick = onClick)

/**
 * One rail entry. The open page's entry is marked by the accent bar on the rail's edge only (YOI-43: no
 * tinted box behind it); the playing record, when it isn't the open one, by a short tick in the same place.
 * Collapsed, hover lifts the cover a little (no box either); an album with a score shows it in a small chip.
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
    val hovered by source.collectIsHoveredAsState()
    val open = when (val r = app.nav.current) {
        is Route.Album -> item.kind == ItemKind.ALBUM && r.id == item.id
        is Route.Playlist -> item.kind == ItemKind.PLAYLIST && r.id == item.id
        is Route.Artist -> item.kind == ItemKind.ARTIST && r.id == item.id
        else -> false
    }
    val bg by animateColorAsState(
        if (expanded && hovered) MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f) else Color.Transparent,
        YoinMotion.fastEffectsSpec(),
    )
    val lift by animateFloatAsState(if (!expanded && hovered) 1.06f else 1f, YoinMotion.fastSpatialSpring())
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
    val sub = when (item.kind) {
        ItemKind.PLAYLIST -> stringResource(Res.string.kind_playlist)
        ItemKind.ARTIST -> stringResource(Res.string.kind_artist)
        else -> item.subtitle.orEmpty()
    }
    val content = @Composable {
        Row(
            modifier.fillMaxWidth().padding(horizontal = if (expanded) 8.dp else 0.dp)
                .clip(RoundedCornerShape(12.dp)).background(bg)
                .hoverable(source).pointerHoverIcon(PointerIcon.Hand)
                .combinedClickable(source, null, onDoubleClick = onPlay) { app.open(item) }
                .padding(horizontal = if (expanded) 8.dp else 0.dp, vertical = if (expanded) 6.dp else 0.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = if (expanded) Arrangement.Start else Arrangement.Center,
        ) {
            Box {
                Box(
                    Modifier.testTag(RailTags.mark(item.key)).align(Alignment.CenterStart).offset(x = if (expanded) (-12).dp else (-10).dp)
                        .width(3.dp).height(barHeight.dp).clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = if (open) 1f else 0.7f)),
                )
                CoverImage(
                    item.coverUrl, Modifier.size(48.dp).graphicsLayer { scaleX = lift; scaleY = lift },
                    if (item.kind == ItemKind.ARTIST) CircleShape else YoinArtworkShapes.Thumb,
                    requestSize = 96.dp,
                    fallbackIcon = when (item.kind) {
                        ItemKind.ARTIST -> YoinSymbols.Artist
                        ItemKind.PLAYLIST -> YoinSymbols.Playlist
                        else -> YoinSymbols.Album
                    },
                )
                if (scoreText != null && !expanded) {
                    Text(
                        scoreText,
                        style = MaterialTheme.typography.labelSmall.withTabularFigures().copy(fontWeight = FontWeight.SemiBold, fontSize = 10.sp, lineHeight = 12.sp),
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.align(Alignment.BottomEnd).offset(4.dp, 4.dp)
                            .clip(RoundedCornerShape(6.dp)).background(MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.92f))
                            .padding(horizontal = 4.dp, vertical = 1.dp),
                    )
                }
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
                if (scoreText != null) {
                    Text(scoreText, style = MaterialTheme.typography.labelLarge.withTabularFigures(), color = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(4.dp))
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
}
