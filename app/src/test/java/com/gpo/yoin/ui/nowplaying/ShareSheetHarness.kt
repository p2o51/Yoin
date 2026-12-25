package com.gpo.yoin.ui.nowplaying

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.unit.dp
import com.gpo.yoin.shared.share.YoinShareCards
import com.gpo.yoin.ui.theme.YoinTheme

/** The song share sheet's body with its picks as plain state, on the sheet's colour (no window of its own). */
internal class ShareSheetHarness(
    tab: ShareTab = ShareTab.Note,
    layout: ShareLayout = ShareLayout.NoteBig,
    private val content: ShareContent = PreviewShareContent,
) {
    var tab by mutableStateOf(tab)
    var layout by mutableStateOf(layout)
    var format by mutableStateOf(LyricsShareFormat.Card)
    var tone by mutableStateOf<ShareTone?>(null)
    var status by mutableStateOf(SaveStatus.Idle)
    val layers = mutableMapOf<Pair<ShareLayout, LyricsShareFormat>, GraphicsLayer>()
    val picked = mutableListOf<ShareLayout>()

    /** The last small layout in [tab]'s row. */
    fun lastThumb(tab: ShareTab): ShareLayout = content.layoutsFor(tab).last()

    @Composable
    fun Content() {
        YoinTheme {
            Box(
                Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainer).padding(top = 22.dp),
                contentAlignment = Alignment.TopCenter,
            ) {
                ShareSheetBody(
                    content = content,
                    tabs = content.tabs,
                    tab = tab,
                    layout = layout,
                    format = format,
                    tone = YoinShareCards.resolveTone(tab, tone),
                    layers = layers,
                    wide = false,
                    windowHeight = 915.dp,
                    navBottom = 0.dp,
                    title = "",
                    canSave = true,
                    saveStatus = status,
                    sharing = false,
                    onTab = {},
                    onLayout = { picked += it },
                    onFormat = {},
                    onTone = {},
                    onSave = {},
                    onShare = {},
                )
            }
        }
    }
}
