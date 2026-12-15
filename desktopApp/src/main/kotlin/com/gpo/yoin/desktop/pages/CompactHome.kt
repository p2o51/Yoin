package com.gpo.yoin.desktop.pages

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gpo.yoin.desktop.app.Route
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.data.Activity
import com.gpo.yoin.desktop.data.HomeFeed
import com.gpo.yoin.desktop.data.HomeLayouts
import com.gpo.yoin.desktop.data.ItemKind
import com.gpo.yoin.desktop.data.LibraryItem
import com.gpo.yoin.desktop.ported.component.BackdropArtwork
import com.gpo.yoin.desktop.ported.theme.googleSansFlexRounded
import com.gpo.yoin.desktop.res.Res
import com.gpo.yoin.desktop.res.home_activities
import com.gpo.yoin.desktop.res.home_expand
import com.gpo.yoin.desktop.res.home_jump_back_in
import com.gpo.yoin.desktop.res.home_recently_played
import com.gpo.yoin.desktop.res.kind_artist
import com.gpo.yoin.desktop.res.kind_playlist
import com.gpo.yoin.desktop.res.nav_home
import com.gpo.yoin.desktop.res.welcome_body
import com.gpo.yoin.desktop.res.welcome_sign_in
import com.gpo.yoin.desktop.shell.CMD
import com.gpo.yoin.desktop.shell.ClickFire
import com.gpo.yoin.desktop.shell.Load
import com.gpo.yoin.desktop.shell.PageScrollbar
import com.gpo.yoin.desktop.shell.RoundKey
import com.gpo.yoin.desktop.shell.greeting
import com.gpo.yoin.shared.home.HomeSection
import com.gpo.yoin.symbols.YoinSymbols
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import org.jetbrains.compose.resources.stringResource

/** Test tags of compact Home. */
object CompactHomeTags {
    const val ROOT = "compactHome"
    const val EXPAND = "compactHome.expand"
    fun section(s: HomeSection) = "compactHome.section.${s.name}"
    fun item(key: String) = "compactHome.item.$key"
}

/** The sections compact Home draws, in the account's Home order (Edit Home's switches hold here too). */
val COMPACT_HOME_SECTIONS = setOf(HomeSection.Activities, HomeSection.JumpBackIn, HomeSection.RecentlyPlayed)

private data class CompactHomeKey(
    val activeAccountId: String?,
    val accountLabel: String?,
    val plays: List<com.gpo.yoin.desktop.data.PlayRecord>,
    val albumScores: Map<String, Float>,
    val albumNotes: Map<String, List<com.gpo.yoin.desktop.data.Note>>,
    val homeLayouts: Map<String, com.gpo.yoin.desktop.data.HomeLayoutRecord>,
)

private fun com.gpo.yoin.desktop.data.StoreData.compactHomeKey() =
    CompactHomeKey(activeAccountId, activeAccount?.label, plays, shownAlbumScores, albumNotes, homeLayouts)

/**
 * Compact Home (YOI-93): Home in the small room beside the expanded Library, [width] dp wide (280–320). The greeting and
 * the account, then — in the account's Home order — Jump Back In as small covers (two rows of three), Activities as
 * rows, Recently Played as a shelf of small covers. Every cover and row opens its page in the large room (the Library
 * steps back to its rail), right-click has the item's menu, hover shows the play key. Echoes, Recently Added, Your
 * Playlists and the Memories deck need Home's width: they wait for Home large ("Expand Home", ⌘1).
 */
@Composable
fun CompactHome(app: YoinApp, width: Float) {
    val lib by app.library.collectAsState()
    val key by remember(app) { app.store.data.map { it.compactHomeKey() }.distinctUntilChanged() }
        .collectAsState(app.store.data.value.compactHomeKey())
    val home = if (lib != null) rememberHomeData(app).first else null
    val d = (home as? Load.Ready)?.value
    val activities = remember(key.plays, d) {
        val l = lib
        if (d == null || l == null) emptyList() else HomeFeed.activities(key.plays, d.recent, d.playlists, { l.coverUrl(it) })
    }
    val jbi = remember(d, key.albumScores, key.albumNotes) {
        if (d == null) emptyList() else HomeFeed.jumpBackIn(d.frequent, d.recent, key.albumScores, key.albumNotes, max = 6).map { it.item }
    }
    val recentlyPlayed = remember(d, activities) { if (d == null) emptyList() else HomeFeed.recentlyPlayed(d.recent, activities).take(12) }
    val order = remember(key.homeLayouts, key.activeAccountId) {
        HomeLayouts.of(app.store.data.value, key.activeAccountId).enabledSections.filter { it in COMPACT_HOME_SECTIONS }
    }
    val shown = order.filter {
        when (it) {
            HomeSection.Activities -> activities.isNotEmpty()
            HomeSection.JumpBackIn -> jbi.isNotEmpty()
            else -> recentlyPlayed.isNotEmpty()
        }
    }
    val inner = width - 2 * PAD
    val list = rememberLazyListState()
    Box(Modifier.fillMaxSize().testTag(CompactHomeTags.ROOT)) {
        LazyColumn(
            Modifier.fillMaxSize(), state = list,
            contentPadding = PaddingValues(start = PAD.dp, end = PAD.dp, top = 14.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(22.dp),
        ) {
            item(key = "head") { Head(app, key.accountLabel) }
            if (lib == null) {
                item(key = "welcome") { Welcome(app) }
            }
            shown.forEach { s ->
                item(key = s.name) {
                    Column(Modifier.testTag(CompactHomeTags.section(s))) {
                        Text(
                            stringResource(
                                when (s) {
                                    HomeSection.Activities -> Res.string.home_activities
                                    HomeSection.JumpBackIn -> Res.string.home_jump_back_in
                                    else -> Res.string.home_recently_played
                                },
                            ),
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold, fontSize = 15.sp),
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(bottom = 10.dp),
                        )
                        when (s) {
                            HomeSection.Activities -> Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                activities.take(6).forEach { ActivityRow(app, it) }
                            }
                            HomeSection.JumpBackIn -> CoverGrid(app, jbi, inner)
                            else -> Shelf(app, recentlyPlayed, size = 64.dp)
                        }
                    }
                }
            }
        }
        PageScrollbar(list)
    }
}

private const val PAD = 16f

/** The greeting and the account, and the key that gives Home the large room again. */
@Composable
private fun Head(app: YoinApp, account: String?) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(Res.string.nav_home), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            Text(
                greeting(), maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.headlineSmall.copy(fontFamily = googleSansFlexRounded(), fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
            )
            account?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
        RoundKey(
            YoinSymbols.OpenInFull, stringResource(Res.string.home_expand), app::showHome,
            modifier = Modifier.testTag(CompactHomeTags.EXPAND), keys = "$CMD 1", size = 36.dp, iconSize = 18.dp, fire = ClickFire.Press,
        )
    }
}

@Composable
private fun Welcome(app: YoinApp) {
    Column {
        Text(stringResource(Res.string.welcome_body), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        TextButton(onClick = { app.nav.go(Route.SignIn) }, modifier = Modifier.padding(top = 4.dp)) { Text(stringResource(Res.string.welcome_sign_in)) }
    }
}

/** Small covers, three to a row (Jump Back In's Yoin shapes, the cover's play key on hover). */
@Composable
private fun CoverGrid(app: YoinApp, items: List<LibraryItem>, inner: Float) {
    val gap = 10f
    val cell = (inner - 2 * gap) / 3
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        items.chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(gap.dp)) {
                row.forEach { a ->
                    val hover = remember { MutableInteractionSource() }
                    Column(Modifier.width(cell.dp).testTag(CompactHomeTags.item(a.key)).itemGestures(app, a, hover)) {
                        CoverWithPlay(app, a, hover, keySize = 28.dp) { BackdropArtwork(a.coverUrl, a.kind, size = cell.dp) }
                        Text(
                            a.title, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp),
                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold), color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(a.subtitle.orEmpty(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

/** An Activities row: the cover on its shape, the title, then who (or what kind) and when. */
@Composable
private fun ActivityRow(app: YoinApp, a: Activity) {
    val it = a.item
    val hover = remember { MutableInteractionSource() }
    val who = when (it.kind) {
        ItemKind.PLAYLIST -> stringResource(Res.string.kind_playlist)
        ItemKind.ARTIST -> stringResource(Res.string.kind_artist)
        else -> it.subtitle
    }
    val line = listOfNotNull(who?.takeIf(String::isNotBlank), timeAgo(a.atMs, app.clock())).joinToString(" · ")
    Row(
        Modifier.fillMaxWidth().height(56.dp).testTag(CompactHomeTags.item(it.key)).clip(RoundedCornerShape(12.dp))
            .itemGestures(app, it, hover).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CoverWithPlay(app, it, hover, keySize = 24.dp) { BackdropArtwork(it.coverUrl, it.kind, size = 44.dp) }
        Column(Modifier.weight(1f).padding(start = 10.dp)) {
            Text(
                it.title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold), color = MaterialTheme.colorScheme.onSurface,
            )
            if (line.isNotEmpty()) Text(line, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
