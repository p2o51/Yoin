@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.ui.inbox

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.MarqueeText
import com.gpo.yoin.ui.component.YoinFilledTonalButton
import com.gpo.yoin.ui.component.handPointer
import com.gpo.yoin.ui.continueon.continueOnCardScheme
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.MotionProfile
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.theme.YoinShapeTokens
import com.gpo.yoin.ui.theme.YoinTheme

/**
 * The Open in Yoin card's second action (Option A): a tonal pill with explicit "加入收件箱 / Add to Inbox"
 * label beside the Split Button, matching its 40dp height. Tapping it swaps the card for [InboxAddedCard].
 */
@Composable
internal fun InboxCardAction(onClick: () -> Unit) {
    val haptics = rememberYoinHaptics()
    YoinFilledTonalButton(
        onClick = {
            haptics.performConfirm()
            onClick()
        },
        colors = ButtonDefaults.filledTonalButtonColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
        modifier = Modifier.height(40.dp).handPointer(),
    ) {
        Icon(YoinSymbols.WatchLater, contentDescription = null, modifier = Modifier.size(17.dp))
        Spacer(Modifier.width(6.dp))
        Text(
            text = stringResource(R.string.inbox_card_add),
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Clip,
        )
    }
}

/** The added card's round check, for tests. */
internal const val InboxAddedCheckTag = "inboxAddedCheck"

/** What the card turns into once added: kept, what, and an Undo (no count: owner 12-04). Same surface, same place. */
@Composable
internal fun InboxAddedCard(title: String, artist: String, onUndo: () -> Unit, modifier: Modifier = Modifier) {
    val haptics = rememberYoinHaptics()
    val page = MaterialTheme.colorScheme
    val scheme = remember(page) { continueOnCardScheme(page) }
    MaterialTheme(colorScheme = scheme, typography = MaterialTheme.typography, shapes = MaterialTheme.shapes) {
        Surface(
            modifier = modifier.semantics { liveRegion = LiveRegionMode.Polite },
            shape = YoinShapeTokens.ExtraLarge,
            color = scheme.surface,
            contentColor = scheme.onSurface,
        ) {
            Row(
                // The Undo button's touch target makes the row 48dp: the 40dp check has 16dp above and below, so 16 before it.
                modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.testTag(InboxAddedCheckTag).size(40.dp).background(scheme.primary, YoinShapeTokens.Full),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(YoinSymbols.Check, contentDescription = null, tint = scheme.onPrimary, modifier = Modifier.size(22.dp))
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.inbox_card_added), style = MaterialTheme.typography.titleSmall)
                    // What was added scrolls rather than ending in "…" (YOI-71).
                    MarqueeText(
                        text = listOf(title, artist).filter(String::isNotBlank).joinToString(" · "),
                        style = MaterialTheme.typography.bodyMedium,
                        color = scheme.onSurfaceVariant,
                        running = LocalMotionProfile.current != MotionProfile.AdaptiveReduced,
                    )
                }
                TextButton(
                    onClick = {
                        haptics.performClick()
                        onUndo()
                    },
                    modifier = Modifier.handPointer(),
                ) {
                    Text(stringResource(R.string.inbox_card_undo), color = scheme.primary)
                }
            }
        }
    }
}

@Preview
@Composable
private fun InboxAddedCardPreview() {
    YoinTheme {
        InboxAddedCard(title = "Ajala", artist = "Ezra Collective", onUndo = {})
    }
}
