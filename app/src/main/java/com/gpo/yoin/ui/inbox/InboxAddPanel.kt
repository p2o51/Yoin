@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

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
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.gpo.yoin.R
import com.gpo.yoin.data.inbox.InboxKind
import com.gpo.yoin.data.inbox.InboxOrigin
import com.gpo.yoin.data.inbox.ShareToInboxState
import com.gpo.yoin.data.inbox.image.InboxPictureCode
import com.gpo.yoin.data.inbox.image.sharedImageOf
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.addpanel.AddAction
import com.gpo.yoin.ui.addpanel.AddField
import com.gpo.yoin.ui.addpanel.AddKey
import com.gpo.yoin.ui.addpanel.AddKeyFace
import com.gpo.yoin.ui.addpanel.AddLayout
import com.gpo.yoin.ui.addpanel.AddPanelFrame
import com.gpo.yoin.ui.addpanel.AddPanelState
import com.gpo.yoin.ui.addpanel.AddPanelSymbols
import com.gpo.yoin.ui.addpanel.AddRow
import com.gpo.yoin.ui.addpanel.AddRows
import com.gpo.yoin.ui.addpanel.AddStage
import com.gpo.yoin.ui.addpanel.SeekingStart
import com.gpo.yoin.ui.addpanel.SplitBar
import com.gpo.yoin.ui.addpanel.StageWords
import com.gpo.yoin.ui.addpanel.addPanelColors
import com.gpo.yoin.ui.addpanel.addRowHeight
import com.gpo.yoin.ui.addpanel.mix
import com.gpo.yoin.ui.addpanel.ramp
import com.gpo.yoin.ui.component.rememberExpressiveBackdropColors
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.tips.demoTarget
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

/** What the panel can ask for: each way in (null: this device or build hasn't got it) and what follows from it. */
@Immutable
internal class InboxAddActions(
    val close: () -> Unit = {},
    val openCamera: (() -> Unit)? = {},
    val pickImages: (() -> Unit)? = {},
    val pickAudio: (() -> Unit)? = {},
    val identify: (micGranted: Boolean) -> Unit = {},
    val onMic: (granted: Boolean, canAskAgain: Boolean) -> Unit = { _, _ -> },
    val pasteText: (text: String?, fromField: Boolean) -> Unit = { _, _ -> },
    val pastePicture: (Uri) -> Unit = {},
    val typing: () -> Unit = {},
    val add: (InboxHitUi) -> Unit = {},
    val backToPick: () -> Unit = {},
    val searchTyped: () -> Unit = {},
    val retryTyped: () -> Unit = {},
    val retryBarcode: () -> Unit = {},
    val onSight: (InboxPictureCode?) -> Unit = {},
    val takeSight: () -> Unit = {},
    val onPhoto: (InboxPhoto) -> Unit = {},
    val onCamera: (InboxCameraAccess) -> Unit = {},
    val retryShot: () -> Unit = {},
    val openShotPage: () -> Unit = {},
    val closeShotPage: () -> Unit = {},
    val saveShot: () -> Unit = {},
    val addRecognized: () -> Unit = {},
    val linkSeen: () -> Unit = {},
    val landed: () -> Unit = {},
    val textList: InboxTextListActions = InboxTextListActions(),
)

@Composable
internal fun rememberInboxAddActions(viewModel: InboxViewModel, sources: InboxAddSources): InboxAddActions {
    val context = LocalContext.current
    return remember(viewModel, sources, context) {
        InboxAddActions(
            close = viewModel::closeSheet,
            openCamera = sources.takePhoto,
            pickImages = sources.pickImages,
            pickAudio = sources.pickAudio,
            identify = viewModel::identify,
            onMic = viewModel::onMicPermission,
            pasteText = viewModel::pasteLink,
            pastePicture = { viewModel.pastePicture(sharedImageOf(context.contentResolver, it)) },
            typing = viewModel::clearPasteProblem,
            add = viewModel::add,
            backToPick = viewModel::backToPick,
            searchTyped = viewModel::searchTyped,
            retryTyped = viewModel::retryTyped,
            retryBarcode = viewModel::retryBarcode,
            onSight = viewModel::onSight,
            takeSight = viewModel::takeSight,
            onPhoto = { viewModel.onPhoto(it.image, it.file, it::discard) },
            onCamera = viewModel::openCamera,
            retryShot = viewModel::retryShot,
            openShotPage = viewModel::openShotPage,
            closeShotPage = viewModel::closeShotPage,
            saveShot = viewModel::saveShot,
            addRecognized = viewModel::addRecognized,
            linkSeen = viewModel::leaveWithLink,
            landed = viewModel::onLandingFlown,
            textList = InboxTextListActions(
                toggle = viewModel::toggleTextSong,
                swap = viewModel::swapTextSong,
                swapAll = viewModel::swapAllTextSongs,
                save = viewModel::saveTextList,
            ),
        )
    }
}

/** Where the panel is for [this]: what its upper part holds. */
private fun InboxSheetState.stage(): AddStage = when (mode) {
    InboxSheetMode.Pick -> AddStage.Menu
    InboxSheetMode.Camera -> AddStage.Camera
    InboxSheetMode.Shot -> if (shot?.page == true) AddStage.Print else AddStage.Shot
    InboxSheetMode.Picture -> if (shot != null) AddStage.Shot else AddStage.Rows
    InboxSheetMode.Barcode -> if (shot != null) AddStage.Shot else AddStage.Rows
    InboxSheetMode.Recognize -> AddStage.Listen
    InboxSheetMode.Link, InboxSheetMode.Text, InboxSheetMode.File -> AddStage.Rows
    InboxSheetMode.TextList -> AddStage.Page
}

/** Everything is on its way in: the panel closes. */
private val InboxSheetState.closing: Boolean get() = !open || leaving || recognize is InboxRecognizeState.Adding

/** A photo rests this long before the panel makes room for what is being looked for on it. */
private const val ShotAloneMs = 560L

/** A pasted link shows what it is for this long before it goes to the wall. */
private const val LinkShownMs = 900L

/**
 * The Inbox's add panel (Inbox v3), grown out of its button: 照片 and 拍照, 音频 and 听歌识曲, and the field for a link or
 * some words. What each comes to shows in the same panel; nothing is added until it is said, and what was added flies to
 * the wall.
 */
@Composable
internal fun InboxAddPanel(
    state: AddPanelState,
    sheet: InboxSheetState,
    actions: InboxAddActions,
    level: Flow<Float?> = flowOf(null),
    landing: InboxLanding? = null,
    landingTarget: InboxLandingTarget? = null,
    finder: InboxFinder = InboxFinder.Camera,
    initialText: String = "",
) {
    // What closes keeps showing what it held (a pasted picture never showed in it).
    val held = remember { mutableStateOf(sheet) }
    if (sheet.open && sheet.shot?.origin != InboxOrigin.Pasted) held.value = sheet
    val s = held.value
    val open = !sheet.closing
    val context = LocalContext.current
    val density = LocalDensity.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val colors = addPanelColors()
    val stage = s.stage()

    // ── 听歌识曲 ──
    val recognize = s.recognize
    val recognizing = s.mode == InboxSheetMode.Recognize
    val visuals = rememberRecognizeVisuals()
    val found = (recognize as? InboxRecognizeState.Found)?.hit ?: (recognize as? InboxRecognizeState.Adding)?.hit
    DriveRecognizeVisuals(visuals, if (recognizing) recognize else InboxRecognizeState.Idle, level, found?.coverUrl, state.reduced)
    FoundHaptic(found = recognize is InboxRecognizeState.Found, visuals = visuals)
    val backdrop = rememberExpressiveBackdropColors(
        model = found?.coverUrl,
        fallbackBaseColor = MaterialTheme.colorScheme.secondaryContainer,
        fallbackAccentColor = MaterialTheme.colorScheme.tertiaryContainer,
        enabled = found != null,
    )
    val tint by animateFloatAsState(
        if (found != null) 1f else 0f,
        if (state.reduced) snap() else YoinMotion.recognitionLevelSpring(TintStiffness),
        label = "listenTint",
    )
    val listen = listenColors(backdrop.baseColor, tint)
    val micGranted = { ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED }
    val activity = LocalActivity.current
    val askForMic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        // After a refusal Android still offers to ask while it would show a rationale; not after "don't ask again".
        val canAskAgain = activity?.let { ActivityCompat.shouldShowRequestPermissionRationale(it, Manifest.permission.RECORD_AUDIO) } ?: true
        actions.onMic(granted, canAskAgain)
    }
    val openSettings = {
        context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
    }
    // Back from the app's settings with what was missing allowed: on without another tap.
    LifecycleResumeEffect(open, recognize, s.mode, s.camera) {
        if (open && recognizing && recognize is InboxRecognizeState.Denied && micGranted()) actions.identify(true)
        val camera = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        val refused = s.camera == InboxCameraAccess.Denied || s.camera == InboxCameraAccess.DeniedForGood
        if (open && s.mode == InboxSheetMode.Camera && refused && camera) actions.onCamera(InboxCameraAccess.Granted)
        onPauseOrDispose {}
    }

    // ── 拍照, 照片 ──
    val view = remember { InboxViewfinderState() }
    LaunchedEffect(s.mode) {
        if (s.mode != InboxSheetMode.Camera) return@LaunchedEffect
        view.sighting = null
        view.held = null
        view.taking = false
    }
    var alone by remember(s.shot?.image) { mutableStateOf(true) }
    LaunchedEffect(s.shot?.image) {
        delay(ShotAloneMs)
        alone = false
    }

    // ── The field ──
    var typed by rememberSaveable { mutableStateOf(initialText) }
    val fieldFocus = remember { FocusRequester() }
    LaunchedEffect(s.pasteField, s.pasteProblem) {
        if (open && s.pasteField && s.mode == InboxSheetMode.Pick) runCatching { fieldFocus.requestFocus() }
    }
    LaunchedEffect(s.shared) {
        val kept = s.shared as? ShareToInboxState.Kept ?: return@LaunchedEffect
        if (kept.resolving) return@LaunchedEffect
        delay(LinkShownMs)
        actions.linkSeen()
    }

    val rows = panelRows(s, actions, alone)
    val rowHeight = addRowHeight()
    val problem = s.pasteProblem?.takeIf { s.mode == InboxSheetMode.Pick }?.let { stringResource(it.words()) }
    var said by remember { mutableStateOf("") }
    if (problem != null) said = problem
    val noteStyle = MaterialTheme.typography.bodyMedium
    val measurer = rememberTextMeasurer()
    val note = if (problem == null) {
        0f
    } else {
        val room = (state.places?.panel?.w ?: 0f) - 48f
        val wide = with(density) { room.coerceAtLeast(1f).dp.roundToPx() }
        remember(problem, noteStyle, wide) { measurer.measure(problem, noteStyle, constraints = Constraints(maxWidth = wide)).size.height } / density.density + 12f
    }
    val keys = buildSet {
        if (actions.openCamera != null) add(AddKey.Camera)
        if (actions.pickImages != null) add(AddKey.Photos)
        if (actions.pickAudio != null) add(AddKey.Audio)
        if (s.canRecognize || recognizing) add(AddKey.Listen)
    }
    val cameraRefused = s.mode == InboxSheetMode.Camera && s.camera != InboxCameraAccess.Granted
    val asks = recognizing && recognize.asksForMicrophone()
    val grown = when (s.mode) {
        InboxSheetMode.Camera -> AddKey.Camera
        InboxSheetMode.Shot -> AddKey.Camera
        InboxSheetMode.Picture, InboxSheetMode.Barcode -> AddKey.Photos.takeIf { s.shot != null }
        InboxSheetMode.Recognize -> AddKey.Listen
        else -> null
    }
    val split = splitFor(s, actions, onMic = { askForMic.launch(Manifest.permission.RECORD_AUDIO) }, openSettings = openSettings)
    // Its two halves stay as they were while the bar draws back together.
    val lastSplit = remember { mutableStateOf(split) }
    if (split != null) lastSplit.value = split

    // ── What flies to the wall ──
    var flight by remember { mutableStateOf<InboxFlight?>(null) }
    var flew by remember { mutableStateOf(false) }
    val leaving = sheet.open && sheet.closing
    val leavingKey = landing?.takeUnless { it.landed }?.hit?.key
    LaunchedEffect(leaving, leavingKey, sheet.open) {
        if (!sheet.open) flew = false
        if (!leaving || flight != null || flew) return@LaunchedEffect
        val next = if (state.reduced) null else startOf(state, sheet, landing, visuals, density.density, rtl)
        if (next != null) {
            state.taken = next.key
            flight = next
            flew = true
        } else if (landing != null && !landing.landed) {
            actions.landed()
        }
    }
    LaunchedEffect(landing?.landed) { if (landing?.landed == true) flight = null }
    LaunchedEffect(sheet.open, landing == null) {
        // It couldn't be kept: nothing will land.
        if (!sheet.open && landing == null && flight != null) {
            delay(FailedMs)
            flight = null
        }
    }
    val leavingNow by rememberUpdatedState(sheet.leaving)
    val taken = state.taken == InboxViewModel.PICTURE_KEY

    AddPanelFrame(
        state = state,
        title = stringResource(R.string.inbox_sheet_title),
        open = open,
        layout = AddLayout(
            stage = stage,
            rows = rows.size * rowHeight,
            note = note,
            keys = keys,
            words = if (asks) 320f * density.fontScale.coerceIn(1f, 1.4f) else 0f,
        ),
        onClose = actions.close,
        faces = faces(actions, onIdentify = { actions.identify(micGranted()) }),
        grown = grown,
        act = s.sight is InboxSight.Found || s.sight is InboxSight.Failed,
        split = split != null,
        hushed = split == null && (stage == AddStage.Listen || stage == AddStage.Page || stage == AddStage.Print || s.mode == InboxSheetMode.Picture),
        shutter = !cameraRefused && (s.mode == InboxSheetMode.Camera || (s.mode == InboxSheetMode.Shot && stage == AddStage.Shot)),
        busy = flight != null,
        ground = if (tint > 0f && recognizing) listenGround(colors, backdrop.baseColor, tint) else null,
        onBack = actions.closeShotPage.takeIf { stage == AddStage.Print },
        onClosed = { if (leavingNow) actions.close() },
        bar = {
            AddField(
                state = state,
                value = typed,
                onValueChange = {
                    typed = it
                    if (s.mode == InboxSheetMode.Text) actions.backToPick() else actions.typing()
                },
                placeholder = stringResource(R.string.inbox_add_text_hint),
                submitIcon = AddPanelSymbols.Up,
                submitLabel = stringResource(R.string.inbox_sheet_add),
                onSubmit = { if (typed.isNotBlank()) actions.pasteText(typed, true) },
                enabled = open && (stage == AddStage.Menu || (stage == AddStage.Rows && s.mode != InboxSheetMode.File)),
                onPaste = {
                    val picture = readClipboardImage(context)
                    if (picture != null) {
                        actions.pastePicture(picture)
                    } else {
                        val text = readClipboardText(context)
                        typed = text.orEmpty()
                        actions.pasteText(text, false)
                    }
                },
                pasteLabel = stringResource(R.string.inbox_add_paste),
                focus = fieldFocus,
                multiline = true,
                modifier = Modifier.demoTarget("inboxPaste"),
                pasteModifier = with(state) { Modifier.flightStart(PasteKey) },
            )
            // Over the field, which takes no touches of its own by then.
            if (s.mode == InboxSheetMode.Camera || s.mode == InboxSheetMode.Shot) {
                InboxShutter(
                    state = state,
                    sight = s.sight,
                    enabled = open && s.mode == InboxSheetMode.Camera && !cameraRefused,
                    onTake = view::take,
                    onAct = actions.takeSight,
                )
            }
            lastSplit.value?.let { SplitBar(state, it.first, it.second, enabled = open && split != null) }
        },
        stage = {
            when (s.mode) {
                InboxSheetMode.Recognize -> InboxListenStage(state, recognize, visuals) { listen }
                InboxSheetMode.Camera, InboxSheetMode.Shot, InboxSheetMode.Picture, InboxSheetMode.Barcode -> if (cameraRefused) {
                    StageWords(
                        text = stringResource(if (s.camera == InboxCameraAccess.Unavailable) R.string.inbox_add_camera_unavailable else R.string.inbox_add_camera_denied),
                        icon = YoinSymbols.Camera,
                        modifier = Modifier.align(Alignment.Center).graphicsLayer { alpha = ramp(.4f, .9f, state.grow[AddKey.Camera.ordinal].value) },
                    )
                } else {
                    InboxPhotoStage(
                        state = state,
                        key = grown ?: AddKey.Camera,
                        view = view,
                        finder = finder,
                        live = s.mode == InboxSheetMode.Camera,
                        shot = s.shot,
                        looking = s.shot != null && (s.mode == InboxSheetMode.Picture || s.shot.looking) && open,
                        away = taken || stage == AddStage.Print || state.shrunk.value > .001f,
                        onSight = actions.onSight,
                        onPhoto = { photo ->
                            if (photo != null) {
                                actions.onPhoto(photo)
                            } else {
                                view.taking = false
                                view.held = null
                            }
                        },
                        onUnavailable = { actions.onCamera(InboxCameraAccess.Unavailable) },
                    )
                }
                else -> Unit
            }
        },
        stageColor = when (s.mode) {
            InboxSheetMode.Recognize -> listen.page
            // Under the photo; seen only as the photo leaves it.
            InboxSheetMode.Shot, InboxSheetMode.Picture, InboxSheetMode.Barcode -> colors.ground
            else -> null
        },
        stageHeight = if (stage == AddStage.Shot || stage == AddStage.Print || (stage == AddStage.Camera && !cameraRefused)) state.tall else null,
        rows = { AddRows(state, rows) },
        note = {
            Box(Modifier.fillMaxSize().padding(horizontal = 16.dp), contentAlignment = Alignment.CenterStart) {
                Text(
                    said,
                    style = noteStyle,
                    color = if (s.pasteProblem == InboxPasteProblem.ClipboardEmpty) colors.onGround else MaterialTheme.colorScheme.error,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
        },
        page = if (s.textList == null) {
            null
        } else {
            { InboxTextListContent(draft = s.textList, actions = actions.textList, modifier = Modifier.fillMaxSize().padding(top = 16.dp, bottom = 16.dp)) }
        },
        behind = {
            InboxCornerMascot(
                listening = open && recognizing && recognize == InboxRecognizeState.Listening,
                matching = open && recognizing && recognize == InboxRecognizeState.Matching,
                visuals = visuals,
                quiet = s.quietHint,
                reduced = state.reduced,
            )
        },
        front = {
            s.shot?.let { shot ->
                InboxShotPage(
                    state = state,
                    shot = shot,
                    leaving = !open,
                    taken = taken,
                    song = { hit -> songRow(hit, actions) },
                    onRetry = actions.retryShot,
                )
            }
            flight?.let { flying ->
                InboxAddFlight(
                    flight = flying,
                    target = { landingTarget?.bounds },
                    lean = { landingTarget?.lean ?: 0f },
                    known = landing != null,
                    gone = !sheet.open && landing == null,
                    onLanded = actions.landed,
                )
            }
        },
    )
}

/** What couldn't be kept is gone by then. */
private const val FailedMs = 240L

/** 粘贴's own place: where a copied picture comes from. */
private const val PasteKey = "paste"

/** The stage's tint follows on a gentle critically damped spring (the cover's colour arrives with the cover). */
private const val TintStiffness = 20f

private class Split(val first: AddAction, val second: AddAction?)

/** The bar in two for [s]: what there is to say about it, and the round key beside that; null while there is nothing. */
@Composable
private fun splitFor(s: InboxSheetState, actions: InboxAddActions, onMic: () -> Unit, openSettings: () -> Unit): Split? {
    val retry = AddAction(YoinSymbols.Refresh, stringResource(R.string.inbox_identify_retry)) { actions.identify(true) }
    val settings = AddAction(YoinSymbols.Settings, stringResource(R.string.inbox_identify_mic_settings), openSettings)
    val save = AddAction(YoinSymbols.Download, stringResource(R.string.inbox_add_save), actions.saveShot)
    return when (s.mode) {
        InboxSheetMode.Shot -> if (s.shot?.page == true) null else Split(save, AddAction(AddPanelSymbols.Next, stringResource(R.string.inbox_add_results), actions.openShotPage))
        InboxSheetMode.Barcode -> when {
            s.shot == null || s.barcode is InboxBarcodeState.Looking -> null
            else -> Split(save, actions.pickImages?.let { AddAction(YoinSymbols.Image, stringResource(R.string.inbox_sheet_pick), it) })
        }
        InboxSheetMode.Camera -> when (s.camera) {
            InboxCameraAccess.Granted -> null
            InboxCameraAccess.Denied -> actions.openCamera?.let { Split(AddAction(YoinSymbols.Camera, stringResource(R.string.inbox_add_camera_allow), it), null) }
            InboxCameraAccess.DeniedForGood -> Split(settings, null)
            InboxCameraAccess.Unavailable ->
                Split(AddAction(YoinSymbols.Refresh, stringResource(R.string.inbox_identify_retry)) { actions.onCamera(InboxCameraAccess.Granted) }, null)
        }
        InboxSheetMode.Recognize -> when (val at = s.recognize) {
            is InboxRecognizeState.Found, is InboxRecognizeState.Adding ->
                Split(AddAction(YoinSymbols.Add, stringResource(R.string.inbox_sheet_add), actions.addRecognized), retry)
            InboxRecognizeState.NoMatch, is InboxRecognizeState.Failed -> Split(retry, null)
            InboxRecognizeState.Rationale -> Split(AddAction(YoinSymbols.Mic, stringResource(R.string.inbox_identify_mic_continue), onMic), null)
            is InboxRecognizeState.Denied ->
                Split(if (at.permanent) settings else AddAction(YoinSymbols.Mic, stringResource(R.string.inbox_identify_mic_allow), onMic), null)
            InboxRecognizeState.Idle, InboxRecognizeState.Listening, InboxRecognizeState.Matching -> null
        }
        else -> null
    }
}

@Composable
private fun songRow(hit: InboxHitUi, actions: InboxAddActions): AddRow.Song = AddRow.Song(
    key = hit.key,
    title = hit.title,
    line = hit.line,
    coverUrl = hit.coverUrl,
    round = hit.kind == InboxKind.Artist,
    added = hit.inInbox,
    addLabel = stringResource(R.string.inbox_sheet_add),
    addedLabel = stringResource(R.string.inbox_sheet_added),
    onAdd = { actions.add(hit) },
)

/** What the panel has found so far, or is looking for: a line each. */
@Composable
private fun panelRows(s: InboxSheetState, actions: InboxAddActions, alone: Boolean): List<AddRow> {
    val offline = stringResource(R.string.inbox_file_offline)
    val again = stringResource(R.string.inbox_identify_retry)
    fun failed(retry: () -> Unit) = AddRow.Words(offline, action = YoinSymbols.Refresh, actionLabel = again, onClick = retry)
    val none = AddRow.Words(stringResource(R.string.inbox_add_text_none))
    return when (s.mode) {
        InboxSheetMode.Shot -> {
            val shot = s.shot ?: return emptyList()
            when {
                shot.failed -> listOf(failed(actions.retryShot))
                shot.looking && shot.hits.isEmpty() && alone -> emptyList()
                else -> shot.hits.map { songRow(it, actions) } + if (shot.looking) listOf(AddRow.Seeking) else emptyList()
            }
        }
        InboxSheetMode.Barcode -> when (val at = s.barcode) {
            InboxBarcodeState.Idle, is InboxBarcodeState.Looking -> listOf(AddRow.Seeking)
            is InboxBarcodeState.Found -> listOf(songRow(at.hit, actions))
            is InboxBarcodeState.None -> listOf(AddRow.Words(stringResource(R.string.inbox_sheet_barcode_none)))
            is InboxBarcodeState.Failed -> listOf(failed(actions.retryBarcode))
        }
        InboxSheetMode.Text -> {
            val search = AddRow.Words(stringResource(R.string.inbox_image_yoin_search), icon = YoinSymbols.Search, onClick = actions.searchTyped)
            when (val at = s.text) {
                InboxTextState.Idle, is InboxTextState.Reading -> listOf(AddRow.Seeking)
                is InboxTextState.Found -> at.hits.map { songRow(it, actions) } + search
                is InboxTextState.None -> listOf(none, search)
                is InboxTextState.Failed -> listOf(failed(actions.retryTyped), search)
            }
        }
        InboxSheetMode.Link -> {
            val kept = s.shared as? ShareToInboxState.Kept
            if (kept == null || kept.resolving) {
                listOf(AddRow.Seeking)
            } else {
                val listed = stringResource(R.string.inbox_sheet_added)
                listOf(
                    AddRow.Song(
                        key = InboxViewModel.KEPT_KEY,
                        title = kept.title?.takeIf(String::isNotBlank) ?: kept.link?.url?.removePrefix("https://") ?: kept.serviceLabel.orEmpty(),
                        line = if (kept.alreadyListed) listed else kept.artist.orEmpty(),
                        coverUrl = kept.artworkUrl,
                        round = kept.kind == InboxKind.Artist,
                        added = true,
                        addLabel = stringResource(R.string.inbox_sheet_add),
                        addedLabel = listed,
                    ),
                )
            }
        }
        InboxSheetMode.File -> listOf(AddRow.Seeking)
        else -> emptyList()
    }
}

@Composable
private fun faces(actions: InboxAddActions, onIdentify: () -> Unit): List<AddKeyFace?> = listOf(
    actions.openCamera?.let { AddKeyFace(YoinSymbols.Camera, stringResource(R.string.inbox_add_take_photo), it) },
    actions.pickImages?.let { AddKeyFace(YoinSymbols.Image, stringResource(R.string.inbox_add_photos), it) },
    AddKeyFace(AddPanelSymbols.Listen, stringResource(R.string.inbox_sheet_identify), onIdentify),
    actions.pickAudio?.let { AddKeyFace(AddPanelSymbols.AudioFile, stringResource(R.string.inbox_add_audio), it) },
)

private fun InboxPasteProblem.words(): Int = when (this) {
    InboxPasteProblem.ClipboardEmpty -> R.string.inbox_add_clipboard_empty
    InboxPasteProblem.NoLink -> R.string.inbox_sheet_paste_no_link
    InboxPasteProblem.OwnServer -> R.string.share_inbox_own_server_body
    InboxPasteProblem.NeedsPublicShare -> R.string.share_inbox_needs_public
    InboxPasteProblem.ShareExpired -> R.string.share_inbox_share_expired
    InboxPasteProblem.File -> R.string.inbox_add_file_failed
}

/** What is leaving the panel, and from where in it; null when nothing can be seen to leave (it is simply there then). */
private fun startOf(
    state: AddPanelState,
    sheet: InboxSheetState,
    landing: InboxLanding?,
    visuals: RecognizeVisuals,
    density: Float,
    rtl: Boolean,
): InboxFlight? {
    (sheet.recognize as? InboxRecognizeState.Adding)?.hit?.let { hit ->
        val art = visuals.artBoundsOnScreen()
        // A song with no cover anywhere has nothing the wall's piece would show.
        if (art == null || hit.coverUrl == null) return null
        val side = art.width * (RecognizeCoverSize / RecognizeArtBox)
        val cover = Rect(Offset(if (rtl) art.left else art.right - side, art.bottom - side), Size(side, side))
        return InboxFlight(hit.key, hit.kind, hit.coverUrl, cover, shape = 1f)
    }
    val hit = landing?.takeUnless { it.landed }?.hit
    val shot = sheet.shot
    if (shot != null && (hit == null || hit.key == InboxViewModel.PICTURE_KEY)) {
        val pasted = shot.origin == InboxOrigin.Pasted
        val from = when {
            pasted -> state.startOf(PasteKey)
            shot.page -> state.startOf(InboxViewModel.PICTURE_KEY)
            else -> state.stageOnScreen(density)
        } ?: return null
        val corner = if (pasted) 24f else if (shot.page) 6f else 32f
        return InboxFlight(InboxViewModel.PICTURE_KEY, InboxKind.Image, shot.model, from, corner = corner)
    }
    if (hit == null) return null
    val tile = shot?.takeIf { it.page }?.let { state.startOf(tileKey(hit.key)) }
    if (tile != null) return InboxFlight(tileKey(hit.key), hit.kind, hit.coverUrl, tile)
    val row = state.startOf(hit.key) ?: state.startOf(SeekingStart) ?: return null
    return InboxFlight(hit.key, hit.kind, hit.coverUrl, row)
}

/**
 * The picture on the clipboard (a copied screenshot), read now (on 粘贴's tap, never ahead of it: Android 13+ shows
 * its "pasted from your clipboard" note); null when it holds none.
 */
internal fun readClipboardImage(context: Context): Uri? {
    val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return null
    return runCatching {
        val clip = clipboard.primaryClip?.takeIf { it.itemCount > 0 } ?: return null
        val description = clip.description
        val uri = clip.getItemAt(0).uri ?: return null
        val type = description.takeIf { it.mimeTypeCount > 0 }?.getMimeType(0) ?: context.contentResolver.getType(uri)
        uri.takeIf { type?.startsWith("image/") == true }
    }.getOrNull()
}

/** The clipboard's text, read now (on 粘贴's tap, never ahead of it); null when it holds none or can't be read. */
internal fun readClipboardText(context: Context): String? {
    val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return null
    return runCatching {
        clipboard.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()
    }.getOrNull()?.takeIf(String::isNotBlank)
}

/** Enter (or the number pad's), without Shift: the field's submit. */
internal fun KeyEvent.isSubmitKey(): Boolean = (key == Key.Enter || key == Key.NumPadEnter) && !isShiftPressed
