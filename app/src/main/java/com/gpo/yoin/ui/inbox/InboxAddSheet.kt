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
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material3.IconButton
import androidx.compose.material3.TextButton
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

/**
 * The Inbox's "+": a bottom sheet with the ways in, in three colours (YOI-146, owner-approved) and files apart —
 * 图像 (拍照 through the camera app, 选图片 through the photo picker; a picture is read for a tide code, then an album
 * barcode, then the song names in it), 听歌识曲 (only where a recognizer is built in and ready,
 * [InboxSheetState.canRecognize]), 链接和文本 (one field to type or paste into: a music link goes in as sharing it does,
 * a song list opens its confirm page, other words the songs they name), and an audio file. Searching is Library's: a
 * result goes in from its menu. The sheet's content changes in place, its height following on the spatial spring;
 * the sheet's own back and drag close it (and stop a listen).
 */
@Composable
internal fun InboxAddSheet(
    state: InboxSheetState,
    onDismiss: () -> Unit,
    onPasteText: (text: String?, fromField: Boolean) -> Unit,
    onAdd: (InboxHitUi) -> Unit,
    onModeChange: (InboxSheetMode) -> Unit,
    // 拍照: the camera app (no permission of Yoin's); null where the device has no camera.
    onTakePhoto: (() -> Unit)? = null,
    // 选音频文件: the system file picker for audio; null offers none.
    onPickAudio: (() -> Unit)? = null,
    onSearchTyped: () -> Unit = {},
    onBackToPick: () -> Unit = {},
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
    // Done in the view model (a picture kept, a file in): the sheet sinks as its own close does.
    LaunchedEffect(state.leaving) { if (state.leaving) hideThenDismiss() }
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
            // The picker and the camera cover the sheet; it stays under them, for a barcode's album to show in.
            onPickImages = onPickImages,
            onTakePhoto = onTakePhoto,
            onPickAudio = onPickAudio,
            onSearchTyped = onSearchTyped,
            onBackToPick = onBackToPick,
            onPasteTyping = onPasteTyping,
            onOpenShared = onOpenShared,
            textListActions = textListActions,
            onDone = hideThenDismiss,
            autoLeave = true,
            onAdd = onAdd,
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
 * The clipboard's text, read now (on 粘贴's tap, never ahead of it); null when it holds none or can't be read.
 */
internal fun readClipboardText(context: Context): String? {
    val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return null
    return runCatching {
        clipboard.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()
    }.getOrNull()?.takeIf(String::isNotBlank)
}

/** The sheet's content, on its own so previews and renders can draw it in place. */
@Composable
internal fun InboxAddSheetContent(
    state: InboxSheetState,
    onPaste: () -> Unit,
    onPasteText: (String) -> Unit,
    onAdd: (InboxHitUi) -> Unit,
    onModeChange: (InboxSheetMode) -> Unit,
    modifier: Modifier = Modifier,
    autoFocus: Boolean = true,
    onPasteTyping: () -> Unit = {},
    onOpenShared: () -> Unit = {},
    textListActions: InboxTextListActions = InboxTextListActions(),
    onPickImages: (() -> Unit)? = null,
    onTakePhoto: (() -> Unit)? = null,
    onPickAudio: (() -> Unit)? = null,
    onSearchTyped: () -> Unit = {},
    onBackToPick: () -> Unit = {},
    // What the field holds to begin with (renders).
    initialText: String = "",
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
    // The field's words, kept while the sheet shows what they came to (back to them with ←).
    var typed by rememberSaveable { mutableStateOf(initialText) }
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
                    text = typed,
                    onTextChange = { typed = it },
                    onPaste = onPaste,
                    onPasteText = onPasteText,
                    onPasteTyping = onPasteTyping,
                    autoFocus = autoFocus,
                    onTakePhoto = onTakePhoto,
                    onIdentify = onIdentify,
                    onPickImages = onPickImages,
                    onPickAudio = onPickAudio,
                )
                InboxSheetMode.Text -> TextContent(state.text, onAdd = onAdd, onSearch = onSearchTyped, onBack = onBackToPick)
                InboxSheetMode.Picture -> PictureContent()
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
                InboxSheetMode.Barcode -> BarcodeContent(state.barcode, onAdd, onTakePhoto)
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
internal fun SheetTitle(text: String, modifier: Modifier = Modifier.padding(horizontal = 24.dp)) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleLarge,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = modifier.padding(top = 4.dp, bottom = 16.dp),
    )
}

@Composable
private fun PickContent(
    state: InboxSheetState,
    text: String,
    onTextChange: (String) -> Unit,
    onPaste: () -> Unit,
    onPasteText: (String) -> Unit,
    onPasteTyping: () -> Unit,
    autoFocus: Boolean,
    onTakePhoto: (() -> Unit)?,
    onIdentify: () -> Unit,
    onPickImages: (() -> Unit)?,
    onPickAudio: (() -> Unit)?,
) {
    val haptics = rememberYoinHaptics()
    val click: (() -> Unit) -> () -> Unit = { action ->
        {
            haptics.performClick()
            action()
        }
    }
    Column(Modifier.padding(horizontal = 16.dp)) {
        SheetTitle(stringResource(R.string.inbox_sheet_title), Modifier.padding(horizontal = 8.dp))
        // 图像: the camera and the photos, one colour.
        if (onTakePhoto != null || onPickImages != null) {
            val image = WayColors.image()
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (onTakePhoto != null) {
                    WayTile(YoinSymbols.Camera, stringResource(R.string.inbox_add_take_photo), image, click(onTakePhoto), Modifier.weight(1f))
                }
                if (onPickImages != null) {
                    WayTile(YoinSymbols.Image, stringResource(R.string.inbox_sheet_pick), image, click(onPickImages), Modifier.weight(1f))
                }
            }
            Spacer(Modifier.height(8.dp))
        }
        // 听歌识曲, its own colour: offered once a recognizer is ready (its developer token fetched), growing in.
        AnimatedVisibility(
            visible = state.canRecognize,
            enter = YoinMotion.expandVertically(role = YoinMotionRole.Expressive) + YoinMotion.fadeIn(role = YoinMotionRole.Standard),
            exit = YoinMotion.shrinkVertically(role = YoinMotionRole.Expressive) + YoinMotion.fadeOut(role = YoinMotionRole.Standard),
        ) {
            WayTile(
                YoinSymbols.Mic,
                stringResource(R.string.inbox_sheet_identify),
                WayColors.recognize(),
                click(onIdentify),
                Modifier.padding(bottom = 8.dp).fillMaxWidth(),
            )
        }
        // 链接和文本: one field, typed or pasted into.
        TextWay(
            text = text,
            onTextChange = {
                onTextChange(it)
                onPasteTyping()
            },
            problem = state.pasteProblem,
            services = state.linkServices,
            onPaste = click(onPaste),
            onSubmit = onPasteText,
            autoFocus = autoFocus && state.pasteField,
        )
        // 文件, apart and quieter.
        if (onPickAudio != null) {
            Spacer(Modifier.height(12.dp))
            FileWay(click(onPickAudio))
        }
        Spacer(Modifier.height(8.dp))
    }
}

/** A colour group of the ways in (YOI-146): the tile, its content, and its shaped badge. */
@androidx.compose.runtime.Immutable
internal class WayColors(val container: Color, val content: Color, val badge: Color, val onBadge: Color) {
    companion object {
        /** 图像 (拍照, 选图片). */
        @Composable
        fun image() = MaterialTheme.colorScheme.let { WayColors(it.primaryContainer, it.onPrimaryContainer, it.primary, it.onPrimary) }

        /** 听歌识曲. */
        @Composable
        fun recognize() = MaterialTheme.colorScheme.let { WayColors(it.tertiaryContainer, it.onTertiaryContainer, it.tertiary, it.onTertiary) }

        /** 链接和文本. */
        @Composable
        fun text() = MaterialTheme.colorScheme.let { WayColors(it.secondaryContainer, it.onSecondaryContainer, it.secondary, it.onSecondary) }
    }
}

/** A way in: its shaped badge and its name, on its group's colour. */
@Composable
private fun WayTile(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    colors: WayColors,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        shape = YoinContainerShapes.Card,
        color = colors.container,
        contentColor = colors.content,
        modifier = modifier.heightIn(min = WayHeight).handPointer(),
    ) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            WayBadge(icon, colors)
            Spacer(Modifier.width(12.dp))
            Text(
                title,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun WayBadge(icon: androidx.compose.ui.graphics.vector.ImageVector, colors: WayColors) {
    Box(
        Modifier.size(BadgeSize).background(colors.badge, MaterialShapes.Cookie4Sided.toShape()),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = colors.onBadge, modifier = Modifier.size(24.dp))
    }
}

/**
 * 链接和文本: a field to type or paste into, on its group's colour. Empty, its end is 粘贴 (the clipboard read on the
 * tap: a link goes straight in, a copied picture as a picture); with words, 加入 (the keyboard's Done too). What was
 * wrong with the last paste under it, then the line of services whose links Yoin reads ([services]).
 */
@Composable
private fun TextWay(
    text: String,
    onTextChange: (String) -> Unit,
    problem: InboxPasteProblem?,
    services: List<YoinMusicLinkService>,
    onPaste: () -> Unit,
    onSubmit: (String) -> Unit,
    autoFocus: Boolean,
) {
    val haptics = rememberYoinHaptics()
    val colors = WayColors.text()
    val focus = remember { FocusRequester() }
    if (autoFocus) LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    val submit = {
        if (text.isNotBlank()) {
            haptics.performConfirm()
            onSubmit(text)
        }
    }
    Column(Modifier.fillMaxWidth()) {
        Surface(
            shape = YoinContainerShapes.Card,
            color = colors.container,
            contentColor = colors.content,
            modifier = Modifier.fillMaxWidth().heightIn(min = WayHeight).demoTarget("inboxPaste"),
        ) {
            Row(Modifier.padding(start = 12.dp, end = 8.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                WayBadge(YoinSymbols.Link, colors)
                Spacer(Modifier.width(12.dp))
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (text.isEmpty()) {
                        Text(
                            stringResource(R.string.inbox_add_text_hint),
                            style = MaterialTheme.typography.bodyLarge,
                            color = colors.content.copy(alpha = 0.7f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    BasicTextField(
                        value = text,
                        onValueChange = onTextChange,
                        maxLines = TEXT_MAX_LINES,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.content),
                        cursorBrush = SolidColor(colors.badge),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text, imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { submit() }),
                        modifier = Modifier.fillMaxWidth().focusRequester(focus),
                    )
                }
                Spacer(Modifier.width(4.dp))
                AnimatedContent(
                    targetState = text.isBlank(),
                    transitionSpec = {
                        YoinMotion.fadeIn(role = YoinMotionRole.Standard)
                            .togetherWith(YoinMotion.fadeOut(role = YoinMotionRole.Standard))
                            .using(SizeTransform(clip = false))
                    },
                    label = "inboxTextEnd",
                ) { empty ->
                    if (empty) {
                        IconButton(onClick = onPaste, modifier = Modifier.handPointer()) {
                            Icon(YoinSymbols.Copy, contentDescription = stringResource(R.string.inbox_add_paste), tint = colors.content)
                        }
                    } else {
                        FilledTonalIconButton(onClick = submit, modifier = Modifier.handPointer()) {
                            Icon(YoinSymbols.Add, contentDescription = stringResource(R.string.inbox_sheet_add))
                        }
                    }
                }
            }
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
                        InboxPasteProblem.ClipboardEmpty -> R.string.inbox_add_clipboard_empty
                        InboxPasteProblem.NoLink -> R.string.inbox_sheet_paste_no_link
                        InboxPasteProblem.OwnServer -> R.string.share_inbox_own_server_body
                        InboxPasteProblem.NeedsPublicShare -> R.string.share_inbox_needs_public
                        InboxPasteProblem.ShareExpired -> R.string.share_inbox_share_expired
                    },
                ),
                style = MaterialTheme.typography.bodySmall,
                color = if (said != InboxPasteProblem.ClipboardEmpty) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .padding(start = 8.dp, end = 8.dp, top = 6.dp)
                    .semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        if (services.isNotEmpty()) {
            Text(
                text = linkSourcesText(services),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 8.dp, end = 8.dp, top = 6.dp),
            )
        }
    }
}

/** 文件: an audio file from the device, a quiet row of its own under the three groups. */
@Composable
private fun FileWay(onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        shape = YoinShapeTokens.Full,
        color = scheme.surfaceContainerHighest,
        contentColor = scheme.onSurface,
        modifier = Modifier.fillMaxWidth().heightIn(min = FileHeight).handPointer(),
    ) {
        Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(YoinSymbols.MusicNote, contentDescription = null, tint = scheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(12.dp))
            Text(stringResource(R.string.inbox_add_pick_audio), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

private val WayHeight = 72.dp
private val BadgeSize = 48.dp
private val FileHeight = 48.dp

/** The field grows to this many lines (a pasted list), then scrolls. */
private const val TEXT_MAX_LINES = 4

/**
 * What words typed into the field came to: the songs they name, each to add (已在收件箱 once in), or none; either
 * way Library's search for the words is there, and ← goes back to them.
 */
@Composable
private fun TextContent(text: InboxTextState, onAdd: (InboxHitUi) -> Unit, onSearch: () -> Unit, onBack: () -> Unit) {
    val words = when (text) {
        is InboxTextState.Reading -> text.text
        is InboxTextState.Found -> text.text
        is InboxTextState.None -> text.text
        InboxTextState.Idle -> ""
    }
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(start = 8.dp, end = 24.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack, modifier = Modifier.handPointer()) {
                Icon(YoinSymbols.Back, contentDescription = stringResource(R.string.inbox_add_back), tint = MaterialTheme.colorScheme.onSurface)
            }
            Text(
                stringResource(R.string.inbox_add_text_quoted, words.trim().replace('\n', ' ')),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        when (text) {
            is InboxTextState.Reading, InboxTextState.Idle -> Box(Modifier.fillMaxWidth().height(96.dp), contentAlignment = Alignment.Center) {
                YoinLoadingIndicator()
            }
            is InboxTextState.Found -> text.hits.forEach { hit -> HitRow(hit, onAdd) }
            is InboxTextState.None -> Text(
                stringResource(R.string.inbox_add_text_none),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp).semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        if (text is InboxTextState.Found || text is InboxTextState.None) {
            TextButton(onClick = onSearch, modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp).handPointer()) {
                Icon(YoinSymbols.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.inbox_image_yoin_search))
            }
        }
    }
}

/** A photo just taken or a picture picked, being read for a code before it is kept. */
@Composable
private fun PictureContent() {
    Column(Modifier.fillMaxWidth()) {
        SheetTitle(stringResource(R.string.inbox_add_reading_picture))
        Box(Modifier.fillMaxWidth().height(96.dp), contentAlignment = Alignment.Center) {
            YoinLoadingIndicator()
        }
    }
}

/** A song or album to add: its cover, name and line, then 加入收件箱 (已在收件箱 once it is). */
@Composable
private fun HitRow(hit: InboxHitUi, onAdd: (InboxHitUi) -> Unit) {
    val haptics = rememberYoinHaptics()
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(60.dp)) {
            WidgetBackdropArtwork(
                model = hit.coverUrl,
                kind = if (hit.kind == com.gpo.yoin.data.inbox.InboxKind.Album) WidgetShapeKind.Album else WidgetShapeKind.Song,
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
            if (hit.line.isNotBlank()) {
                Text(
                    hit.line,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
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

/** What a photographed barcode led to: looking it up, the album it names (to add), or nothing (take another). */
@Composable
private fun BarcodeContent(barcode: InboxBarcodeState, onAdd: (InboxHitUi) -> Unit, onTakePhoto: (() -> Unit)?) {
    val haptics = rememberYoinHaptics()
    Column(Modifier.fillMaxWidth()) {
        SheetTitle(stringResource(R.string.inbox_add_barcode_title))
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
            is InboxBarcodeState.Found -> HitRow(barcode.hit, onAdd)
            is InboxBarcodeState.None -> Column(Modifier.padding(horizontal = 24.dp)) {
                Text(
                    stringResource(R.string.inbox_sheet_barcode_none),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))
            }
        }
        if (barcode !is InboxBarcodeState.Looking && onTakePhoto != null) {
            OutlinedButton(
                onClick = {
                    haptics.performClick()
                    onTakePhoto()
                },
                shapes = ButtonDefaults.shapes(),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp).widthIn(max = 360.dp).fillMaxWidth().handPointer(),
            ) {
                Icon(YoinSymbols.Camera, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.inbox_add_take_again))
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
            onModeChange = {},
            autoFocus = false,
        )
    }
}
