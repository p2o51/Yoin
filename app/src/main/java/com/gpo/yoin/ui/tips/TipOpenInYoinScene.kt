package com.gpo.yoin.ui.tips

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.data.inbox.InboxKind
import com.gpo.yoin.data.inbox.ShareToInboxState
import com.gpo.yoin.shared.openin.YoinMusicLinkParser
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.handPointer
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.MotionProfile
import com.gpo.yoin.ui.experience.topBarsPadding
import com.gpo.yoin.ui.inbox.share.ShareToInboxSheetContent
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Open in Yoin: a music link shared from another app. Its share button brings the system's share sheet up, Yoin in
 * it under its share label (Save to Inbox); Yoin's own sheet rises over the app, reads the link, and Open in Yoin
 * on it brings the album's page in. The other app is blank shapes and a share icon, and the system's sheet names
 * Yoin alone: neither is a picture of a real one. Nothing is kept or opened for real.
 */
@Composable
internal fun OpenInYoinDemo(playing: Boolean) {
    val covers = demoCoverUrls()
    val album = DemoAlbums[0]
    var systemSheet by remember { mutableStateOf(false) }
    var yoinSheet by remember { mutableStateOf(false) }
    var kept by remember { mutableStateOf<ShareToInboxState>(ShareToInboxState.Saving) }
    var opened by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var reading by remember { mutableStateOf<Job?>(null) }
    val reduced = LocalMotionProfile.current == MotionProfile.AdaptiveReduced
    fun shareToYoin() {
        systemSheet = false
        yoinSheet = true
        kept = ShareToInboxState.Saving
        reading?.cancel()
        // As ShareToInbox goes: kept at once, then its title and cover read.
        reading = scope.launch {
            val link = YoinMusicLinkParser.parse(DemoOpenInLink)
            delay(KeepMs)
            val entry = ShareToInboxState.Kept(entryId = "tip-inbox", link = link, kind = InboxKind.Album)
            kept = entry
            delay(ReadMs)
            kept = entry.copy(title = album.name, artist = album.artist, artworkUrl = covers[0], resolving = false)
        }
    }
    fun openInYoin() {
        opened = true
        yoinSheet = false
    }
    DemoPhone(playing = playing, script = {
        systemSheet = false
        yoinSheet = false
        opened = false
        delay(200)
        moveTo("otherAppShare")
        delay(200)
        tap { systemSheet = true }
        delay(500)
        moveTo("shareToYoin", fy = 0.35f)
        delay(250)
        tap { shareToYoin() }
        lift()
        delay(1_200)
        moveTo("shareInboxOpen")
        delay(300)
        tap { openInYoin() }
        lift()
        delay(800)
    }) {
        DemoOtherApp(onShare = { systemSheet = true })
        DemoSheet(open = systemSheet, onDismiss = { systemSheet = false }) {
            DemoSystemShareRow(onYoin = ::shareToYoin)
        }
        DemoSheet(open = yoinSheet, onDismiss = { yoinSheet = false }) {
            Box {
                ShareToInboxSheetContent(
                    state = kept,
                    onOpen = ::openInYoin,
                    onDone = { yoinSheet = false },
                    reducedMotion = reduced,
                )
                // Where the sheet's Open in Yoin stands: the first of two even buttons at its foot.
                Row(
                    modifier = Modifier.align(Alignment.BottomCenter).padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(modifier = Modifier.weight(1f).height(48.dp).demoTarget("shareInboxOpen"))
                    Box(modifier = Modifier.weight(1f))
                }
            }
        }
        DemoOpenedAlbum(opened = opened, onBack = { opened = false })
    }
}

/** Any other app: a picture and two lines as blank shapes, and a share icon. */
@Composable
private fun DemoOtherApp(onShare: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val blank = scheme.surfaceContainerHighest
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(scheme.surface)
            .topBarsPadding()
            .padding(start = 32.dp, top = 56.dp, end = 32.dp),
    ) {
        Box(modifier = Modifier.fillMaxWidth().aspectRatio(1f).background(blank, RoundedCornerShape(16.dp)))
        Row(modifier = Modifier.padding(top = 24.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(modifier = Modifier.size(width = 168.dp, height = 16.dp).background(blank, CircleShape))
                Box(modifier = Modifier.size(width = 104.dp, height = 12.dp).background(blank, CircleShape))
            }
            IconButton(onClick = onShare, modifier = Modifier.demoTarget("otherAppShare").handPointer()) {
                Icon(imageVector = YoinSymbols.Share, contentDescription = null, tint = scheme.onSurfaceVariant)
            }
        }
    }
}

/**
 * The system's share sheet down to what matters: Yoin under its label there ([onYoin]; null leaves it out), other
 * targets as blank circles, a tap on one calling [onOther] where there is one.
 */
@Composable
internal fun DemoSystemShareRow(onYoin: (() -> Unit)?, onOther: (() -> Unit)? = null) {
    val blank = MaterialTheme.colorScheme.surfaceContainerHighest
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 12.dp, top = 8.dp, end = 12.dp, bottom = 32.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        if (onYoin != null) {
            Column(
                modifier = Modifier
                    .width(ShareTargetWidth)
                    .clip(RoundedCornerShape(16.dp))
                    .handPointer()
                    .clickable(onClick = onYoin)
                    .demoTarget("shareToYoin")
                    .padding(vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                DemoAppIcon(size = ShareTargetIcon)
                Text(
                    text = stringResource(R.string.share_inbox_label),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                )
            }
        }
        repeat(if (onYoin != null) 3 else 4) { i ->
            Column(
                modifier = Modifier
                    .width(ShareTargetWidth)
                    .clip(RoundedCornerShape(16.dp))
                    .then(if (onOther != null) Modifier.handPointer().clickable(onClick = onOther) else Modifier)
                    .demoTarget("shareToOther$i")
                    .padding(vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(modifier = Modifier.size(ShareTargetIcon).background(blank, CircleShape))
                Box(modifier = Modifier.size(width = 40.dp, height = 8.dp).background(blank, CircleShape))
            }
        }
    }
}

/** A modal sheet on the phone, as M3 draws it: the scrim, the rise, the handle. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BoxScope.DemoSheet(open: Boolean, onDismiss: () -> Unit, content: @Composable () -> Unit) {
    AnimatedVisibility(
        visible = open,
        enter = YoinMotion.fadeIn(YoinMotionRole.Standard),
        exit = YoinMotion.fadeOut(YoinMotionRole.Standard),
        modifier = Modifier.matchParentSize(),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(BottomSheetDefaults.ScrimColor)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDismiss),
        )
    }
    AnimatedVisibility(
        visible = open,
        enter = YoinMotion.slideInVertically(YoinMotionRole.Expressive) { it },
        exit = YoinMotion.slideOutVertically(YoinMotionRole.Standard) { it },
        modifier = Modifier.align(Alignment.BottomCenter),
    ) {
        Surface(
            shape = BottomSheetDefaults.ExpandedShape,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth().demoSheetFoot(MaterialTheme.colorScheme.surfaceContainerLow),
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                BottomSheetDefaults.DragHandle()
                content()
                Box(modifier = Modifier.height(WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()))
            }
        }
    }
}

private val ShareTargetWidth = 80.dp
private val ShareTargetIcon = 56.dp

/** The link kept (one write), then its title and cover read. */
private const val KeepMs = 150L
private const val ReadMs = 750L
