package com.gpo.yoin.ui.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.ui.component.doodle.EmptyDoodle
import com.gpo.yoin.ui.component.doodle.EmptyDoodleColumn
import com.gpo.yoin.ui.detail.DetailBackButton
import com.gpo.yoin.ui.experience.topBarsPadding
import com.gpo.yoin.ui.theme.YoinTheme

/**
 * Shared error surface for detail pages (album / artist / playlist): a
 * centered message with a Retry action under the cut-cable doodle ([EmptyDoodle.Offline]), plus the standard [DetailBackButton]
 * when [onBack] is provided so a failed load never strands the user. With
 * [diagnostics] ([diagnosticReport]) it also offers to copy them.
 *
 * [backPadding] must mirror the page's Content-state back-button slot so an
 * Error → Content transition after Retry doesn't make the button jump. The
 * default matches the album header (see `AlbumTopHeader`); pages whose nav
 * slot sits elsewhere (the artist top bar) pass their own offsets. Only the
 * button takes the status-bar inset, so hosts already inside a Scaffold's
 * content padding don't get it twice.
 */
@Composable
fun DetailErrorState(
    message: String,
    // Null: trying again can't help (the page's subject is gone).
    onRetry: (() -> Unit)?,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    backPadding: PaddingValues = PaddingValues(start = 8.dp, top = 4.dp),
    diagnostics: String? = null,
) {
    Box(modifier = modifier.fillMaxSize()) {
        // The cut cable over the message, where the page has room for it.
        EmptyDoodleColumn(
            doodle = EmptyDoodle.Offline,
            reserve = 120.dp,
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyLarge,
                    // Not alarm red under the doodle (owner 2026-12-02); the actions stay as they are.
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    onRetry?.let { retry ->
                        TextButton(onClick = retry, modifier = Modifier.handPointer()) { Text(stringResource(R.string.cmp_detail_retry)) }
                    }
                    diagnostics?.let { CopyDiagnosticsButton(report = it) }
                }
            }
        }
        if (onBack != null) {
            DetailBackButton(
                onClick = onBack,
                modifier = Modifier
                    .topBarsPadding()
                    .padding(backPadding),
            )
        }
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF1C1B1F)
@Composable
private fun DetailErrorStatePreview() {
    YoinTheme {
        DetailErrorState(
            message = "Can't reach the server. Check your connection.",
            onRetry = {},
            onBack = {},
            diagnostics = "Yoin 0.5.0 (8)",
        )
    }
}
