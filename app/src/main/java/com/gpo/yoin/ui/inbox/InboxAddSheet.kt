@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase
@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3Api::class)

package com.gpo.yoin.ui.inbox

import android.Manifest
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import com.gpo.yoin.ui.component.YoinButton
import com.gpo.yoin.ui.component.YoinButtonDefaults
import com.gpo.yoin.ui.component.YoinModalBottomSheet
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.dismiss
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.Color
import com.gpo.yoin.ui.component.rememberExpressiveBackdropColors
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.MotionProfile
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import com.gpo.yoin.R
import com.gpo.yoin.data.inbox.ShareToInboxState
import com.gpo.yoin.shared.openin.YoinMusicLinkService
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.YoinLoadingIndicator
import com.gpo.yoin.ui.component.handPointer
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.home.WidgetBackdropArtwork
import com.gpo.yoin.ui.home.WidgetShapeKind
import com.gpo.yoin.ui.inbox.share.LeaveWhenIdle
import com.gpo.yoin.ui.inbox.share.ShareToInboxSheetContent
import com.gpo.yoin.ui.openin.serviceNameRes
import com.gpo.yoin.ui.theme.YoinContainerShapes
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import com.gpo.yoin.ui.theme.YoinShapeTokens
import com.gpo.yoin.ui.theme.YoinTheme
import com.gpo.yoin.ui.tips.demoTarget
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning

/**
 * The Inbox's "+": a bottom sheet with the ways in (YOI-63) — paste a link (the clipboard read on the tap, a field
 * when it holds none: for when a music app's share sheet didn't offer Yoin; the link goes in as sharing it does),
 * identify a song playing nearby (听歌识曲: only where a recognizer is built in and ready,
 * [InboxSheetState.canRecognize]) or scan an album's barcode (Google's code scanner, then MusicBrainz for the
 * release). Searching is Library's: a result goes in from its menu. The sheet's content changes in place, its
 * height following on the spatial spring; the sheet's own back and drag close it (and stop a listen).
 */
@Composable
internal fun InboxAddSheet(
    state: InboxSheetState,
    onDismiss: () -> Unit,
    onPasteText: (text: String?, fromField: Boolean) -> Unit,
    onAdd: (InboxHitUi) -> Unit,
    onBarcode: (String) -> Unit,
    onModeChange: (InboxSheetMode) -> Unit,
    onIdentify: (micGranted: Boolean) -> Unit = {},
    onMicPermission: (granted: Boolean, canAskAgain: Boolean) -> Unit = { _, _ -> },
    onCancelRecognition: () -> Unit = {},
    recognizeLevel: Flow<Float?> = flowOf(null),
    onAddRecognized: () -> Unit = {},
    landingTarget: InboxLandingTarget? = null,
    onLandingFlown: () -> Unit = {},
    onPasteTyping: () -> Unit = {},
    onOpenShared: () -> Unit = {},
    textListActions: InboxTextListActions = InboxTextListActions(),
    // 选图片 (YOI-146: the drop area's ways in moved here with the "+"): the photo picker; null offers none.
    onPickImages: (() -> Unit)? = null,
    // A picture on the clipboard when 粘贴链接 is tapped goes in as one (the sheet then leaves); null reads text only.
    onPastePicture: ((android.net.Uri) -> Unit)? = null,
) {
    val context = LocalContext.current
    val reduced = LocalMotionProfile.current == MotionProfile.AdaptiveReduced
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val recognize = state.recognize
    val recognizing = state.mode == InboxSheetMode.Recognize
    val visuals = rememberRecognizeVisuals()
    val foundHit = (recognize as? InboxRecognizeState.Found)?.hit ?: (recognize as? InboxRecognizeState.Adding)?.hit
    DriveRecognizeVisuals(visuals, if (recognizing) recognize else InboxRecognizeState.Idle, recognizeLevel, foundHit?.coverUrl, reduced)
    FoundHaptic(found = recognize is InboxRecognizeState.Found, visuals = visuals)
    // The found cover's colour: the same backdrop colour its row's Circle will wear.
    val backdrop = rememberExpressiveBackdropColors(
        model = foundHit?.coverUrl,
        fallbackBaseColor = MaterialTheme.colorScheme.secondaryContainer,
        fallbackAccentColor = MaterialTheme.colorScheme.tertiaryContainer,
        enabled = foundHit != null,
    )
    val tintSpec = YoinMotion.recognitionLevelSpring(TintStiffness)
    val listenTint by animateFloatAsState(
        if (recognizing && recognize.showsField()) 1f else 0f,
        if (reduced) snap() else tintSpec,
        label = "recognizeTint",
    )
    val coverTint by animateFloatAsState(if (foundHit != null) 1f else 0f, if (reduced) snap() else tintSpec, label = "recognizeCoverTint")
    val base = MaterialTheme.colorScheme.surfaceContainerLow
    val sheetColor = recognizeSheetColor(base, listenTint, backdrop.baseColor, coverTint)
    val colors = recognizeColors(sheetColor, backdrop.baseColor, coverTint)
    // 加入收件箱: the sheet sinks (it stays composed, hidden, until the song has landed) while the song flies.
    val adding = recognize as? InboxRecognizeState.Adding
    var flightStart by remember { mutableStateOf<Rect?>(null) }
    LaunchedEffect(adding != null) {
        if (adding == null) {
            flightStart = null
            return@LaunchedEffect
        }
        flightStart = visuals.artBoundsOnScreen()
        // No flight under reduced motion, or for a song with no cover (its fallback isn't the row's artwork).
        if (reduced || flightStart == null || adding.hit.coverUrl == null) {
            sheetState.hide()
            onLandingFlown()
        } else {
            sheetState.hide()
        }
    }
    val activity = LocalActivity.current
    val micGranted = { ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED }
    val micRequest = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        // After a refusal Android still offers to ask while it would show a rationale; not after "don't ask again".
        val canAskAgain = activity?.let { ActivityCompat.shouldShowRequestPermissionRationale(it, Manifest.permission.RECORD_AUDIO) } ?: true
        onMicPermission(granted, canAskAgain)
    }
    // Back from the app's settings with the microphone allowed: listen without another tap.
    LifecycleResumeEffect(state.recognize) {
        if (state.recognize is InboxRecognizeState.Denied && micGranted()) onIdentify(true)
        onPauseOrDispose {}
    }
    val scope = rememberCoroutineScope()
    val hideThenDismiss: () -> Unit = {
        scope.launch { sheetState.hide() }.invokeOnCompletion { if (!sheetState.isVisible) onDismiss() }
    }
    YoinModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = sheetColor,
        // The sheet runs edge to edge (under the navigation bar too) and the content keeps clear of the bars
        // itself, inside the recognition's field, so the field covers the whole sheet (YOI-65).
        contentWindowInsets = { WindowInsets(0) },
        // The handle is drawn by the content, over the field (the sheet's own slot sits outside it).
        dragHandle = null,
    ) {
        InboxAddSheetContent(
            state = state,
            onPaste = {
                val picture = onPastePicture?.let { readClipboardImage(context) }
                if (picture != null) {
                    onPastePicture(picture)
                    hideThenDismiss()
                } else {
                    onPasteText(readClipboardText(context), false)
                }
            },
            onPasteText = { onPasteText(it, true) },
            // The picker covers the sheet; the sheet goes as it opens, the pictures landing in the list.
            onPickImages = onPickImages?.let { pick ->
                {
                    pick()
                    hideThenDismiss()
                }
            },
            onPasteTyping = onPasteTyping,
            onOpenShared = onOpenShared,
            textListActions = textListActions,
            onDone = hideThenDismiss,
            autoLeave = true,
            onAdd = onAdd,
            onScan = { launchInboxBarcodeScan(context, onBarcode) },
            onModeChange = onModeChange,
            onIdentify = { onIdentify(micGranted()) },
            onAllowMic = { micRequest.launch(Manifest.permission.RECORD_AUDIO) },
            onOpenAppSettings = {
                context.startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)),
                )
            },
            onCancelRecognition = onCancelRecognition,
            onAddRecognized = onAddRecognized,
            visuals = visuals,
            colors = { colors },
            contentModifier = Modifier
                .windowInsetsPadding(BottomSheetDefaults.modalWindowInsets.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                .navigationBarsPadding()
                .imePadding(),
            dragHandle = {
                val dismissLabel = stringResource(R.string.inbox_cd_close_sheet)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics(mergeDescendants = true) {
                            dismiss(dismissLabel) {
                                hideThenDismiss()
                                true
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    BottomSheetDefaults.DragHandle()
                }
            },
        )
        val start = flightStart
        if (adding != null && start != null && !reduced) {
            RecognizeFlight(
                coverUrl = adding.hit.coverUrl,
                title = adding.hit.title,
                kind = adding.hit.kind,
                start = start,
                target = { landingTarget?.bounds },
                onLanded = onLandingFlown,
            )
        }
    }
}

/** The sheet wears the recognition's tint (and its field) in these. */
private fun InboxRecognizeState.showsField(): Boolean = this is InboxRecognizeState.Listening ||
    this is InboxRecognizeState.Matching || this is InboxRecognizeState.Found || this is InboxRecognizeState.Adding ||
    this is InboxRecognizeState.NoMatch || this is InboxRecognizeState.Failed

/** The sheet's tint follows on a gentle critically damped spring (the cover's colour arrives with the cover). */
private const val TintStiffness = 20f

/**
 * The picture on the clipboard (a copied screenshot), read now (on 粘贴's tap, never ahead of it: Android 13+ shows
 * its "pasted from your clipboard" note); null when it holds none.
 */
internal fun readClipboardImage(context: Context): android.net.Uri? {
    val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return null
    return runCatching {
        val clip = clipboard.primaryClip?.takeIf { it.itemCount > 0 } ?: return null
        val description = clip.description
        val uri = clip.getItemAt(0).uri ?: return null
        val type = description.takeIf { it.mimeTypeCount > 0 }?.getMimeType(0) ?: context.contentResolver.getType(uri)
        uri.takeIf { type?.startsWith("image/") == true }
    }.getOrNull()
}

/**
 * The clipboard's text, read now (on 粘贴链接's tap, never ahead of it); null when it holds none or can't be read.
 */
internal fun readClipboardText(context: Context): String? {
    val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return null
    return runCatching {
        clipboard.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()
    }.getOrNull()?.takeIf(String::isNotBlank)
}

/** Google's code scanner for an album's EAN / UPC; [onCode] gets what it read (nothing when cancelled). */
internal fun launchInboxBarcodeScan(context: Context, onCode: (String) -> Unit) {
    val options = GmsBarcodeScannerOptions.Builder()
        .setBarcodeFormats(Barcode.FORMAT_EAN_13, Barcode.FORMAT_EAN_8, Barcode.FORMAT_UPC_A, Barcode.FORMAT_UPC_E)
        .build()
    GmsBarcodeScanning.getClient(context, options)
        .startScan()
        .addOnSuccessListener { barcode -> barcode.rawValue?.takeIf(String::isNotBlank)?.let(onCode) }
}

/** The sheet's content, on its own so previews and renders can draw it in place. */
@Composable
internal fun InboxAddSheetContent(
    state: InboxSheetState,
    onPaste: () -> Unit,
    onPasteText: (String) -> Unit,
    onAdd: (InboxHitUi) -> Unit,
    onScan: () -> Unit,
    onModeChange: (InboxSheetMode) -> Unit,
    modifier: Modifier = Modifier,
    autoFocus: Boolean = true,
    onPasteTyping: () -> Unit = {},
    onOpenShared: () -> Unit = {},
    textListActions: InboxTextListActions = InboxTextListActions(),
    onPickImages: (() -> Unit)? = null,
    onDone: () -> Unit = {},
    // The receipt leaves on its own once settled (off in renders and previews, which hold a still frame).
    autoLeave: Boolean = false,
    onIdentify: () -> Unit = {},
    onAllowMic: () -> Unit = {},
    onOpenAppSettings: () -> Unit = {},
    onCancelRecognition: () -> Unit = {},
    onAddRecognized: () -> Unit = {},
    visuals: RecognizeVisuals? = null,
    colors: () -> RecognizeColors = { RecognizeColors(Color.Transparent, Color.Transparent, Color.Transparent, Color.Transparent, Color.Transparent, Color.Transparent) },
    // Inside the field: the bars' insets (the field itself runs under them, edge to edge).
    contentModifier: Modifier = Modifier,
    // The sheet's handle, drawn here so the field runs behind it too; null where the frame draws its own.
    dragHandle: (@Composable () -> Unit)? = null,
) {
    // While recognizing, the whole sheet is the field (its dots, and the found cover's cells flying in).
    val field = if (visuals != null && state.mode == InboxSheetMode.Recognize) Modifier.recognizeField(visuals, colors) else Modifier
    Column(modifier.then(field).then(contentModifier).fillMaxWidth().padding(bottom = 16.dp)) {
        dragHandle?.invoke()
        AnimatedContent(
            targetState = state.mode,
            transitionSpec = {
                (
                    YoinMotion.fadeIn(role = YoinMotionRole.Standard) +
                        YoinMotion.scaleIn(role = YoinMotionRole.Expressive, initialScale = 0.96f)
                    )
                    .togetherWith(YoinMotion.fadeOut(role = YoinMotionRole.Standard))
                    .using(
                        SizeTransform(clip = false) { _, _ ->
                            YoinMotion.defaultSpatialSpec(role = YoinMotionRole.Expressive, expressiveScheme = MotionScheme.expressive())
                        },
                    )
            },
            label = "inboxSheet",
        ) { mode ->
            when (mode) {
                InboxSheetMode.Pick -> PickContent(
                    state = state,
                    onPaste = onPaste,
                    onPasteText = onPasteText,
                    onPasteTyping = onPasteTyping,
                    autoFocus = autoFocus,
                    onScan = onScan,
                    onIdentify = onIdentify,
                    onPickImages = onPickImages,
                )
                // The pasted link, kept: the share sheet's receipt, as sharing the link in shows it, and it leaves as
                // that one does ([LeaveWhenIdle]: 2.5 s settled and untouched), the new row then in view.
                InboxSheetMode.Link -> {
                    val shared = state.shared ?: ShareToInboxState.Saving
                    var touches by remember { mutableIntStateOf(0) }
                    if (autoLeave) LeaveWhenIdle(shown = shared, touches = touches, leave = onDone)
                    ShareToInboxSheetContent(
                        state = shared,
                        onOpen = onOpenShared,
                        onDone = onDone,
                        reducedMotion = LocalMotionProfile.current == MotionProfile.AdaptiveReduced,
                        inInbox = true,
                        modifier = Modifier
                            .padding(top = 8.dp)
                            .pointerInput(Unit) {
                                awaitPointerEventScope {
                                    while (true) {
                                        awaitPointerEvent(PointerEventPass.Initial)
                                        touches++
                                    }
                                }
                            },
                    )
                }
                InboxSheetMode.TextList -> state.textList?.let { draft ->
                    InboxTextListContent(draft = draft, actions = textListActions, modifier = Modifier.padding(top = 8.dp))
                }
                InboxSheetMode.Barcode -> BarcodeContent(state.barcode, onAdd, onScan)
                InboxSheetMode.Recognize -> InboxRecognizeContent(
                    state = state.recognize,
                    visuals = visuals ?: rememberRecognizeVisuals(),
                    colors = colors,
                    quietHint = state.quietHint,
                    onIdentify = onIdentify,
                    onAllowMic = onAllowMic,
                    onOpenAppSettings = onOpenAppSettings,
                    onCancel = onCancelRecognition,
                    onAddToInbox = onAddRecognized,
                )
            }
        }
    }
}

@Composable
internal fun SheetTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleLarge,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 4.dp, bottom = 16.dp),
    )
}

@Composable
private fun PickContent(
    state: InboxSheetState,
    onPaste: () -> Unit,
    onPasteText: (String) -> Unit,
    onPasteTyping: () -> Unit,
    autoFocus: Boolean,
    onScan: () -> Unit,
    onIdentify: () -> Unit,
    onPickImages: (() -> Unit)?,
) {
    val haptics = rememberYoinHaptics()
    Column {
        SheetTitle(stringResource(R.string.inbox_sheet_title))
        PasteLink(
            field = state.pasteField,
            problem = state.pasteProblem,
            services = state.linkServices,
            onPaste = {
                haptics.performClick()
                onPaste()
            },
            onPasteText = onPasteText,
            onTyping = onPasteTyping,
            autoFocus = autoFocus,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
        Spacer(Modifier.height(16.dp))
        if (onPickImages != null) {
            WayTile(
                icon = YoinSymbols.Image,
                title = stringResource(R.string.inbox_sheet_pick),
                hint = stringResource(R.string.inbox_sheet_pick_hint),
                onClick = {
                    haptics.performClick()
                    onPickImages()
                },
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp).fillMaxWidth(),
            )
        }
        // Offered once a recognizer is ready (its developer token fetched): grows in, the sheet following.
        AnimatedVisibility(
            visible = state.canRecognize,
            enter = YoinMotion.expandVertically(role = YoinMotionRole.Expressive) + YoinMotion.fadeIn(role = YoinMotionRole.Standard),
            exit = YoinMotion.shrinkVertically(role = YoinMotionRole.Expressive) + YoinMotion.fadeOut(role = YoinMotionRole.Standard),
        ) {
            WayTile(
                icon = YoinSymbols.Mic,
                title = stringResource(R.string.inbox_sheet_identify),
                hint = stringResource(R.string.inbox_sheet_identify_hint),
                onClick = {
                    haptics.performClick()
                    onIdentify()
                },
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp).fillMaxWidth(),
            )
        }
        WayTile(
            icon = YoinSymbols.Qr,
            title = stringResource(R.string.inbox_sheet_scan),
            hint = stringResource(R.string.inbox_sheet_scan_hint),
            onClick = {
                haptics.performClick()
                onScan()
            },
            modifier = Modifier.padding(horizontal = 16.dp).fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
    }
}

/**
 * 粘贴链接 (YOI-63), the small way in: a pill that reads the clipboard when tapped; when that held no music link
 * ([field]) it is a field to paste one into instead, saying why ([problem]). Under it, one line of the services
 * whose links Yoin reads ([services]: the link parser's, less those turned off in Magic links).
 */
@Composable
private fun PasteLink(
    field: Boolean,
    problem: InboxPasteProblem?,
    services: List<YoinMusicLinkService>,
    onPaste: () -> Unit,
    onPasteText: (String) -> Unit,
    onTyping: () -> Unit,
    autoFocus: Boolean,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxWidth()) {
        AnimatedContent(
            targetState = field,
            transitionSpec = {
                YoinMotion.fadeIn(role = YoinMotionRole.Standard)
                    .togetherWith(YoinMotion.fadeOut(role = YoinMotionRole.Standard))
                    .using(SizeTransform(clip = false))
            },
            label = "inboxPaste",
        ) { open ->
            if (open) PasteField(onPasteText, onTyping, autoFocus) else PastePill(onPaste)
        }
        AnimatedVisibility(
            visible = problem != null,
            enter = YoinMotion.expandVertically(role = YoinMotionRole.Expressive) + YoinMotion.fadeIn(role = YoinMotionRole.Standard),
            exit = YoinMotion.shrinkVertically(role = YoinMotionRole.Expressive) + YoinMotion.fadeOut(role = YoinMotionRole.Standard),
        ) {
            val said = problem ?: InboxPasteProblem.NoLink
            Text(
                text = stringResource(
                    when (said) {
                        InboxPasteProblem.ClipboardHasNoLink -> R.string.inbox_sheet_paste_clipboard_empty
                        InboxPasteProblem.NoLink -> R.string.inbox_sheet_paste_no_link
                        InboxPasteProblem.OwnServer -> R.string.share_inbox_own_server_body
                        InboxPasteProblem.NeedsPublicShare -> R.string.share_inbox_needs_public
                        InboxPasteProblem.ShareExpired -> R.string.share_inbox_share_expired
                    },
                ),
                style = MaterialTheme.typography.bodySmall,
                color = if (said != InboxPasteProblem.ClipboardHasNoLink) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .padding(start = 16.dp, end = 16.dp, top = 6.dp)
                    .semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        if (services.isNotEmpty()) {
            Text(
                text = linkSourcesText(services),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 6.dp),
            )
        }
    }
}

/**
 * The sources line (owner's call, YOI-63): the first [LINK_SOURCES_NAMED] services Yoin reads now, the big four
 * first ([LeadingLinkServices]), then the rest as a count — "… NetEase Cloud Music and 5 more" (the rest) /
 * 「…网易云音乐等 9 个平台的链接」 (all of them). Two lines at most on a phone.
 */
@Composable
internal fun linkSourcesText(services: List<YoinMusicLinkService>): String {
    val line = linkSourcesLine(services)
    val separator = stringResource(R.string.inbox_sheet_paste_sources_separator)
    val names = line.named.map { stringResource(serviceNameRes(it)) }.joinToString(separator)
    return if (line.more == 0) {
        stringResource(R.string.inbox_sheet_paste_sources, names)
    } else {
        pluralStringResource(R.plurals.inbox_sheet_paste_sources_more, line.more, names, line.more, line.total)
    }
}

/** The services the line names, how many more it counts, and how many there are in all. */
internal data class LinkSourcesLine(val named: List<YoinMusicLinkService>, val more: Int, val total: Int)

/** Named first when they are on, in this order; the rest follow in the parser's order. */
internal val LeadingLinkServices = listOf(
    YoinMusicLinkService.Spotify,
    YoinMusicLinkService.AppleMusic,
    YoinMusicLinkService.QQMusic,
    YoinMusicLinkService.NetEaseMusic,
)

internal const val LINK_SOURCES_NAMED = 4

internal fun linkSourcesLine(enabled: List<YoinMusicLinkService>): LinkSourcesLine {
    val ordered = (LeadingLinkServices + YoinMusicLinkService.entries).distinct().filter { it in enabled }
    val named = ordered.take(LINK_SOURCES_NAMED)
    return LinkSourcesLine(named, more = ordered.size - named.size, total = ordered.size)
}

/** The pill: 粘贴链接, read from the clipboard on the tap. */
@Composable
private fun PastePill(onPaste: () -> Unit) {
    Surface(
        onClick = onPaste,
        shape = YoinShapeTokens.Full,
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        contentColor = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.fillMaxWidth().heightIn(min = PasteHeight).handPointer().demoTarget("inboxPaste"),
    ) {
        Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(YoinSymbols.Link, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(12.dp))
            Text(
                stringResource(R.string.inbox_sheet_paste),
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** The field the pill becomes when the clipboard had no link: paste one, then add it (the keyboard's Done too). */
@Composable
private fun PasteField(onPasteText: (String) -> Unit, onTyping: () -> Unit, autoFocus: Boolean) {
    val haptics = rememberYoinHaptics()
    val focus = remember { FocusRequester() }
    if (autoFocus) LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    var text by rememberSaveable { mutableStateOf("") }
    val submit = {
        if (text.isNotBlank()) {
            haptics.performConfirm()
            onPasteText(text)
        }
    }
    Surface(
        shape = YoinShapeTokens.Full,
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        modifier = Modifier.fillMaxWidth().heightIn(min = PasteHeight),
    ) {
        Row(Modifier.padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(YoinSymbols.Link, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(12.dp))
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (text.isEmpty()) {
                    Text(
                        stringResource(R.string.inbox_sheet_paste_hint),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                BasicTextField(
                    value = text,
                    onValueChange = {
                        text = it
                        onTyping()
                    },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { submit() }),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus),
                )
            }
            FilledTonalIconButton(
                onClick = submit,
                enabled = text.isNotBlank(),
                modifier = Modifier.handPointer(),
            ) {
                Icon(YoinSymbols.Add, contentDescription = stringResource(R.string.inbox_sheet_add))
            }
        }
    }
}

/** The paste pill's height: smaller than the ways in below it. */
private val PasteHeight = 48.dp

/** A way in: a shaped badge, its name and a hint, on the secondary container. */
@Composable
private fun WayTile(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    hint: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val content = MaterialTheme.colorScheme.onSecondaryContainer
    Surface(
        onClick = onClick,
        shape = YoinContainerShapes.Card,
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = content,
        modifier = modifier.heightIn(min = 96.dp).handPointer(),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(56.dp).background(MaterialTheme.colorScheme.secondary, MaterialShapes.Cookie4Sided.toShape()),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSecondary, modifier = Modifier.size(28.dp))
            }
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold))
                Text(hint, style = MaterialTheme.typography.bodySmall, color = content.copy(alpha = 0.78f))
            }
        }
    }
}

/** What a scanned barcode led to: looking it up, the album it names (to add), or nothing (scan again). */
@Composable
private fun BarcodeContent(barcode: InboxBarcodeState, onAdd: (InboxHitUi) -> Unit, onScan: () -> Unit) {
    val haptics = rememberYoinHaptics()
    Column(Modifier.fillMaxWidth()) {
        SheetTitle(stringResource(R.string.inbox_sheet_scan))
        val code = when (barcode) {
            is InboxBarcodeState.Looking -> barcode.code
            is InboxBarcodeState.Found -> barcode.code
            is InboxBarcodeState.None -> barcode.code
            InboxBarcodeState.Idle -> null
        }
        if (code != null) {
            Surface(
                shape = YoinShapeTokens.Full,
                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                modifier = Modifier.padding(horizontal = 24.dp),
            ) {
                Row(Modifier.padding(horizontal = 14.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(YoinSymbols.Qr, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.width(8.dp))
                    Text(code, style = MaterialTheme.typography.labelLarge.copy(fontFamily = FontFamily.Monospace))
                }
            }
            Spacer(Modifier.height(12.dp))
        }
        when (barcode) {
            InboxBarcodeState.Idle, is InboxBarcodeState.Looking -> Box(
                Modifier.fillMaxWidth().height(96.dp),
                contentAlignment = Alignment.Center,
            ) {
                YoinLoadingIndicator()
            }
            is InboxBarcodeState.Found -> {
                Text(
                    stringResource(R.string.inbox_sheet_barcode_found),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 24.dp),
                )
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val hit = barcode.hit
                    Box(Modifier.size(60.dp)) {
                        WidgetBackdropArtwork(
                            model = hit.coverUrl,
                            kind = WidgetShapeKind.Album,
                            contentDescription = hit.title,
                            extractBackdropColors = true,
                            pressMorph = false,
                            requestSizePx = 200,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(hit.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(
                            hit.line,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    if (hit.inInbox) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(YoinSymbols.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(
                                stringResource(R.string.inbox_sheet_added),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    } else {
                        YoinButton(
                            onClick = {
                                haptics.performConfirm()
                                onAdd(hit)
                            },
                            contentPadding = YoinButtonDefaults.ExpressiveContentPadding,
                            modifier = Modifier.handPointer(),
                        ) {
                            Text(stringResource(R.string.inbox_sheet_add))
                        }
                    }
                }
            }
            is InboxBarcodeState.None -> Column(Modifier.padding(horizontal = 24.dp)) {
                Text(
                    stringResource(R.string.inbox_sheet_barcode_none),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))
            }
        }
        if (barcode !is InboxBarcodeState.Looking) {
            OutlinedButton(
                onClick = {
                    haptics.performClick()
                    onScan()
                },
                shapes = ButtonDefaults.shapes(),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp).widthIn(max = 360.dp).fillMaxWidth().handPointer(),
            ) {
                Icon(YoinSymbols.Qr, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.inbox_sheet_scan_again))
            }
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun InboxAddSheetPreview() {
    YoinTheme {
        InboxAddSheetContent(
            state = InboxSheetState(open = true),
            onPaste = {},
            onPasteText = {},
            onAdd = {},
            onScan = {},
            onModeChange = {},
            autoFocus = false,
        )
    }
}
