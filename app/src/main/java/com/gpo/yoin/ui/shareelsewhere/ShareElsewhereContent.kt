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

/**
 * The panel (owner 2026-12-02: the app-tiles direction): a short title, the pinned reference (a tap edits the
 * search), then the service chips and cards. [bottomPadding]: the navigation bar, padded inside the scroll.
 */
@Composable
internal fun ShareElsewhereContent(
    state: ShareElsewhereState,
    actions: ShareElsewhereActions,
    modifier: Modifier = Modifier,
    bottomPadding: Dp = 0.dp,
    initiallyEditing: Boolean = false,
) {
    val look = LocalShareLook.current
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
            hero = look != ShareLook.Now,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
        if (look == ShareLook.Now) ShareTilesLayout(state, actions, bottomPadding) else ShareCalmLayout(look, state, actions, bottomPadding)
    }
}
