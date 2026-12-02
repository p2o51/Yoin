package com.gpo.yoin.ui.shareelsewhere

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.data.shareelsewhere.ShareElsewhereState
import com.gpo.yoin.shared.openin.YoinMusicLinkService

/**
 * The three visual directions under review (owner 2026-12-02, "多做几个原型"): one interaction spec, one data
 * layer, three layouts. [List] is what ships until the owner picks; debug builds switch with
 * `adb shell setprop debug.yoin.share_variant list|carousel|tiles`.
 */
enum class ShareElsewhereVariant {
    /** A: a section per service, its best match a hero row with the one Share disc. */
    List,

    /** B: one big card per service in a swipeable row, song.link first; other versions under the row. */
    Carousel,

    /** C: a grid of service tiles; tap a tile to share its best match, hold it for the other versions. */
    Tiles,
    ;

    companion object {
        val Default = List

        fun parse(value: String?): ShareElsewhereVariant? = entries.firstOrNull { it.name.equals(value?.trim(), ignoreCase = true) }
    }
}

/**
 * The panel: a short title, the pinned reference, then [variant]'s layout. [bottomPadding]: the navigation bar,
 * padded inside the scroll. The `initially…` parameters open a state directly (previews and review renders).
 */
@Composable
internal fun ShareElsewhereContent(
    state: ShareElsewhereState,
    actions: ShareElsewhereActions,
    variant: ShareElsewhereVariant,
    modifier: Modifier = Modifier,
    bottomPadding: Dp = 0.dp,
    initiallyExpanded: Set<YoinMusicLinkService> = emptySet(),
    initiallyOpenService: YoinMusicLinkService? = null,
    initiallyEditing: Boolean = false,
) {
    Column(modifier.fillMaxWidth()) {
        Text(
            text = stringResource(R.string.share_elsewhere_title),
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier
                .padding(start = 24.dp, end = 24.dp, top = 0.dp, bottom = 8.dp)
                .semantics { heading() },
        )
        SourceReference(
            subject = state.subject,
            query = state.query,
            onSearch = actions.onSearch,
            initiallyEditing = initiallyEditing,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
        when (variant) {
            ShareElsewhereVariant.List -> ShareListLayout(state, actions, bottomPadding, initiallyExpanded = initiallyExpanded)
            ShareElsewhereVariant.Carousel -> ShareCarouselLayout(state, actions, bottomPadding)
            ShareElsewhereVariant.Tiles -> ShareTilesLayout(state, actions, bottomPadding, initiallyOpen = initiallyOpenService)
        }
    }
}
