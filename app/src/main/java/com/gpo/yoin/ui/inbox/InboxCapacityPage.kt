@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.ui.inbox

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import com.gpo.yoin.ui.component.YoinButton
import com.gpo.yoin.ui.component.YoinButtonDefaults
import com.gpo.yoin.ui.experience.topBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.gpo.yoin.BuildConfig
import com.gpo.yoin.R
import com.gpo.yoin.YoinActivityRoot
import com.gpo.yoin.YoinApplication
import com.gpo.yoin.data.inbox.InboxCapacity
import com.gpo.yoin.data.inbox.InboxRelease
import com.gpo.yoin.data.inbox.InboxKind
import com.gpo.yoin.enableYoinEdgeToEdge
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.ExpressivePageBackground
import com.gpo.yoin.ui.component.SeamTop
import com.gpo.yoin.ui.component.YoinSnackbarHost
import com.gpo.yoin.ui.component.handPointer
import com.gpo.yoin.ui.component.seamDissolve
import com.gpo.yoin.ui.component.seamDissolveViewport
import com.gpo.yoin.ui.component.seamFade
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.home.WidgetBackdropArtwork
import com.gpo.yoin.ui.theme.YoinTheme
import kotlinx.coroutines.launch

/**
 * The Inbox's capacity page (the full mark by the chip and the list's footnote link open it). A plain Activity:
 * native cross-Activity predictive back (Pattern A, like Settings), an explicit back button, no back code here.
 */
class InboxCapacityActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableYoinEdgeToEdge()
        setContent {
            YoinActivityRoot {
                val app = LocalContext.current.applicationContext as YoinApplication
                val viewModel: InboxViewModel = viewModel(factory = InboxViewModel.Factory(app.container))
                val state by viewModel.state.collectAsState()
                val entitlement = app.container.inboxEntitlement
                val debugUnlimited by entitlement.debugUnlimited.collectAsState()
                InboxCapacityPage(
                    oldest = state.rows.lastOrNull(),
                    limit = InboxCapacity.FREE_LIMIT,
                    onBack = ::finish,
                    modifier = Modifier.fillMaxSize(),
                    // Debug builds: try the unlimited Inbox (its 已归档) without billing.
                    debugUnlimited = if (BuildConfig.DEBUG) debugUnlimited else null,
                    onDebugUnlimitedChange = entitlement::setDebugUnlimited,
                )
            }
        }
    }

    companion object {
        fun intent(context: Context): Intent = Intent(context, InboxCapacityActivity::class.java)
    }
}

/**
 * About capacity, not only payment (owner 12-04): the oldest entry's cover dissolving as it does in the list, what
 * the free Inbox holds and that the oldest makes room, and OK back. With [showPurchase] (off until billing is
 * wired, InboxRelease.SHOWS_PURCHASE) also the option: a line that unlimited exists, a price, Unlock.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun InboxCapacityPage(
    oldest: InboxRowUi?,
    limit: Int,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onUnlock: (() -> Unit)? = null,
    debugUnlimited: Boolean? = null,
    onDebugUnlimitedChange: (Boolean) -> Unit = {},
    // The price, the unlock button and the "you could unlock" line; off while there is no purchase (0.6.4).
    showPurchase: Boolean = InboxRelease.SHOWS_PURCHASE,
) {
    val scope = rememberCoroutineScope()
    val haptics = rememberYoinHaptics()
    val snackbar = remember { SnackbarHostState() }
    val unavailable = stringResource(R.string.inbox_full_unavailable)
    val scroll = rememberScrollState()
    ExpressivePageBackground(modifier = modifier) {
        Column(Modifier.fillMaxSize().topBarsPadding().navigationBarsPadding()) {
            Row(Modifier.padding(start = 4.dp, top = 4.dp)) {
                IconButton(
                    onClick = {
                        haptics.performTick()
                        onBack()
                    },
                    modifier = Modifier.handPointer(),
                ) {
                    Icon(
                        YoinSymbols.Back,
                        contentDescription = stringResource(R.string.inbox_full_back),
                        tint = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    // Under the fixed back row, the page's scroll edge, as on Settings (only once it scrolls).
                    .seamDissolveViewport(top = SeamTop.Chrome) { scroll.value.toFloat() }
                    .verticalScroll(scroll)
                    .padding(horizontal = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                val phase = rememberInboxDissolvePhase()
                Box(
                    Modifier
                        .size(148.dp)
                        .seamDissolve()
                        .inboxEdgeDissolve(amount = { InboxPageDissolve }, phase = phase),
                ) {
                    WidgetBackdropArtwork(
                        model = oldest?.coverUrl,
                        kind = (oldest?.kind ?: InboxKind.Song).shapeKind(),
                        contentDescription = oldest?.title.orEmpty(),
                        extractBackdropColors = true,
                        requestSizePx = 512,
                        pressMorph = false,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                Spacer(Modifier.height(28.dp))
                Text(
                    stringResource(R.string.inbox_full_title),
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.seamFade(MaterialTheme.typography.headlineSmall.fontSize),
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    pluralStringResource(R.plurals.inbox_full_body, limit, limit),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.widthIn(max = 420.dp).seamFade(),
                )
                if (showPurchase) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        stringResource(R.string.inbox_full_option),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.widthIn(max = 420.dp).seamFade(),
                    )
                    Spacer(Modifier.height(36.dp))
                    Text(
                        stringResource(R.string.inbox_full_price),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.seamFade(),
                    )
                    Spacer(Modifier.height(12.dp))
                    YoinButton(
                        onClick = {
                            haptics.performConfirm()
                            if (onUnlock != null) {
                                onUnlock()
                            } else {
                                scope.launch {
                                    snackbar.currentSnackbarData?.dismiss()
                                    snackbar.showSnackbar(unavailable)
                                }
                            }
                        },
                        contentPadding = YoinButtonDefaults.ExpressiveContentPadding,
                        modifier = Modifier
                            .widthIn(max = 360.dp)
                            .fillMaxWidth()
                            .heightIn(min = 56.dp)
                            .handPointer()
                            .seamDissolve(),
                    ) {
                        Icon(YoinSymbols.Sparkle, contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.size(8.dp))
                        Text(
                            stringResource(R.string.inbox_full_unlock),
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.seamFade(),
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                } else {
                    Spacer(Modifier.height(36.dp))
                }
                TextButton(
                    onClick = {
                        haptics.performTick()
                        onBack()
                    },
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier
                        .widthIn(max = 360.dp)
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .handPointer()
                        .seamFade(),
                ) {
                    Text(stringResource(R.string.inbox_full_ok), style = MaterialTheme.typography.titleSmall)
                }
                if (debugUnlimited != null) {
                    Spacer(Modifier.height(16.dp))
                    Row(
                        modifier = Modifier.widthIn(max = 360.dp).fillMaxWidth().padding(horizontal = 8.dp).seamFade(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            stringResource(R.string.inbox_debug_unlimited),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        Switch(checked = debugUnlimited, onCheckedChange = onDebugUnlimitedChange)
                    }
                }
                Spacer(Modifier.height(24.dp))
            }
        }
        YoinSnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(16.dp))
    }
}

@Preview
@Composable
private fun InboxCapacityPagePreview() {
    YoinTheme {
        InboxCapacityPage(oldest = null, limit = InboxCapacity.FREE_LIMIT, onBack = {})
    }
}
