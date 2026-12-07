package com.gpo.yoin.ui.nowplaying

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.gpo.yoin.R
import com.gpo.yoin.ui.component.YoinTabGroup

/** The expanded page's Lyrics | About | Note group (the shared [YoinTabGroup]), or the [pages] given. */
@Composable
internal fun FullscreenTabGroup(
    selected: NowPlayingDetailPage,
    onSelect: (NowPlayingDetailPage) -> Unit,
    modifier: Modifier = Modifier,
    // The two-column player's left page leaves Lyrics out (the lyrics keep the right column).
    pages: List<NowPlayingDetailPage> = Pages,
) {
    val lyrics = stringResource(R.string.np_tab_lyrics)
    val about = stringResource(R.string.np_tab_about)
    val note = stringResource(R.string.np_tab_note)
    YoinTabGroup(
        labels = pages.map { page ->
            when (page) {
                NowPlayingDetailPage.Lyrics -> lyrics
                NowPlayingDetailPage.About -> about
                NowPlayingDetailPage.Note -> note
            }
        },
        selectedIndex = pages.indexOf(selected),
        onSelect = { index -> onSelect(pages[index]) },
        modifier = modifier,
        // The tabs not chosen are neutral (owner 2026-11-26): in dark Expressive schemes primary and
        // primaryContainer are nearly one tone, so a primaryContainer tab read as chosen too.
        container = MaterialTheme.colorScheme.onSurface.copy(alpha = NeutralTabAlpha),
        content = MaterialTheme.colorScheme.onSurface,
    )
}

/** The unchosen tabs' wash of onSurface: neutral, light or dark. */
internal const val NeutralTabAlpha = 0.09f

private val Pages = listOf(NowPlayingDetailPage.Lyrics, NowPlayingDetailPage.About, NowPlayingDetailPage.Note)
