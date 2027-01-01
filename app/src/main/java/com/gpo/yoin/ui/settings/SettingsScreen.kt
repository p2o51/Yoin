package com.gpo.yoin.ui.settings

import com.gpo.yoin.data.remote.ai.AiProvider
import com.gpo.yoin.ui.component.YoinButton
import com.gpo.yoin.ui.component.handPointer
import com.gpo.yoin.ui.component.toUserMessageText
import android.content.ClipData
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import com.gpo.yoin.ui.component.YoinModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableFloatState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.gpo.yoin.BuildConfig
import com.gpo.yoin.MainActivity
import com.gpo.yoin.R
import com.gpo.yoin.YoinApplication
import com.gpo.yoin.data.integration.neodb.NeoDBOAuthContract
import com.gpo.yoin.data.local.GeminiConfig
import com.gpo.yoin.data.profile.ProfileManager
import com.gpo.yoin.data.profile.ProviderKind
import com.gpo.yoin.data.remote.ai.AiProviderPrefs
import com.gpo.yoin.data.remote.ai.AiSettings
import com.gpo.yoin.data.source.Capability
import com.gpo.yoin.data.source.ServiceFeatureCatalog
import com.gpo.yoin.player.PlayTrace
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.common.asString
import com.gpo.yoin.ui.component.ExpressiveTextField
import com.gpo.yoin.ui.component.MetaGroup
import com.gpo.yoin.ui.component.MetaLine
import com.gpo.yoin.ui.component.SeamTop
import com.gpo.yoin.ui.component.YoinDropdownMenu
import com.gpo.yoin.ui.component.YoinDropdownMenuItem
import com.gpo.yoin.ui.component.YoinLoadingIndicator
import com.gpo.yoin.ui.component.YoinSnackbarHost
import com.gpo.yoin.ui.component.aiString
import com.gpo.yoin.ui.component.currentSeamTopStyle
import com.gpo.yoin.ui.component.ignoreParentHorizontalPadding
import com.gpo.yoin.ui.component.leaving
import com.gpo.yoin.ui.component.minimumTouchTarget
import com.gpo.yoin.ui.component.nameRes
import com.gpo.yoin.ui.component.seamDissolve
import com.gpo.yoin.ui.component.seamDissolveViewport
import com.gpo.yoin.ui.component.seamFade
import com.gpo.yoin.ui.detail.DetailBackButton
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.MotionProfile
import com.gpo.yoin.ui.experience.rememberIsActivityEmbedded
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.settings.ai.AiServicePageContent
import com.gpo.yoin.ui.settings.ai.AiServicesPageContent
import com.gpo.yoin.ui.settings.ai.AiSettingsPageContent
import com.gpo.yoin.ui.settings.ai.AiTiersPageContent
import com.gpo.yoin.ui.settings.ai.AiTryPageContent
import com.gpo.yoin.ui.settings.ai.providerName
import com.gpo.yoin.ui.settings.backup.PlaylistBackupsPageContent
import com.gpo.yoin.ui.settings.service.ServiceSetupContract
import com.gpo.yoin.ui.settings.service.ServiceSetupRequest
import com.gpo.yoin.ui.settings.service.SetupService
import com.gpo.yoin.ui.settings.sync.CloudSyncActivity
import com.gpo.yoin.ui.settings.sync.CloudSyncSettingsRow
import com.gpo.yoin.ui.settings.sync.cloudSyncEntrySummary
import com.gpo.yoin.ui.settings.sync.rememberTickingNow
import com.gpo.yoin.ui.theme.ProvideYoinMotionRole
import com.gpo.yoin.ui.theme.ScreenCorners
import com.gpo.yoin.ui.theme.YoinContainerShapes
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import com.gpo.yoin.ui.theme.YoinShapeTokens
import com.gpo.yoin.ui.theme.YoinTheme
import com.gpo.yoin.ui.theme.animateFloatAsPacedState
import com.gpo.yoin.ui.theme.currentScreenCornerRadius
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Deep-link targets for [SettingsActivity]'s `focusSection` extra. */
object SettingsFocus {
    /** Opens the Spotify setup page with its Client ID field focused. */
    const val SPOTIFY = "spotify"

    /** Opens the NeoDB page, Settings underneath. */
    const val NEODB = "neodb"
}

@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    onBackClick: () -> Unit,
    focusSection: String? = null,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsState()
    val switchingState by viewModel.switchingState.collectAsState()
    val providerPicker by viewModel.providerPickerState.collectAsState()
    val deleteConfirm by viewModel.deleteConfirmState.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    val neoDbOAuthLauncher = rememberLauncherForActivityResult(NeoDBOAuthContract()) { result ->
        viewModel.commitNeoDbOAuth(result)
    }
    // List-detail (SettingsTablet, 断点交接 §7): in an Activity Embedding split
    // the account pages open in the right pane; the list marks the open one.
    val listDetail = rememberIsActivityEmbedded()
    // A page that replaces the one in the pane answers for that one after its
    // own launch: each launcher's mark waits for its last page (OpenPageMark).
    val accountMark = rememberSaveable(saver = OpenPageMark.saver<String>()) { OpenPageMark() }
    val featureMark = rememberSaveable(saver = OpenPageMark.saver<SettingsFeature>()) { OpenPageMark() }
    val cloudSyncMark = rememberSaveable(saver = OpenPageMark.saver<Boolean>()) { OpenPageMark() }
    // The setup page hands back the id of a newly added account; the switch
    // runs here so it survives that page finishing.
    val serviceSetupLauncher = rememberLauncherForActivityResult(ServiceSetupContract()) { activateId ->
        accountMark.answered()
        activateId?.let(viewModel::switchToProfile)
    }
    val openService: (ServiceSetupRequest) -> Unit = { request ->
        featureMark.clear()
        cloudSyncMark.clear()
        accountMark.opened(request.profileId)
        serviceSetupLauncher.launch(request)
    }
    val featureLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        featureMark.answered()
        // The page has its own ViewModel; a NeoDB sign-in there shows on the row now.
        viewModel.refreshNeoDbToken()
    }
    val context = LocalContext.current
    val openFeaturePage: (SettingsFeature) -> Unit = { feature ->
        accountMark.clear()
        cloudSyncMark.clear()
        featureMark.opened(feature)
        featureLauncher.launch(SettingsFeatureActivity.intent(context, feature))
    }
    val cloudSyncLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        cloudSyncMark.answered()
    }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is SettingsOneShotEvent.LaunchNeoDbOAuth -> neoDbOAuthLauncher.launch(event.instance)
                is SettingsOneShotEvent.ShowError ->
                    scope.launch { snackbarHostState.showSnackbar(event.message.asString(context)) }
            }
        }
    }

    // NeoDB sign-in links (album pages) land on the NeoDB page; Settings stays underneath.
    var neoDbDeepLinkHandled by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(focusSection) {
        if (focusSection != SettingsFocus.NEODB || neoDbDeepLinkHandled) return@LaunchedEffect
        neoDbDeepLinkHandled = true
        openFeaturePage(SettingsFeature.NeoDb)
    }

    // "No Client ID" deep link lands on the Spotify page itself; Settings
    // stays underneath so back reads Spotify → Settings → origin.
    var spotifyDeepLinkHandled by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(focusSection, uiState) {
        val content = uiState as? SettingsUiState.Content ?: return@LaunchedEffect
        if (focusSection != SettingsFocus.SPOTIFY || spotifyDeepLinkHandled) return@LaunchedEffect
        spotifyDeepLinkHandled = true
        val spotifyProfile = content.profileCards
            .filter { it.provider == ProviderKind.SPOTIFY }
            .let { cards -> cards.firstOrNull { it.isActive } ?: cards.firstOrNull() }
        openService(
            ServiceSetupRequest(
                service = SetupService.Spotify,
                profileId = spotifyProfile?.id,
                focusClientId = true,
                face = spotifyProfile?.face,
            ),
        )
    }

    SettingsContent(
        uiState = uiState,
        switchingState = switchingState,
        providerPickerVisible = providerPicker.visible,
        deleteConfirmState = deleteConfirm,
        snackbarHostState = snackbarHostState,
        onBackClick = onBackClick,
        onSwitchToProfile = viewModel::switchToProfile,
        onOpenService = openService,
        onRequestDeleteProfile = viewModel::requestDeleteProfile,
        onShowProviderPicker = viewModel::showProviderPicker,
        onHideProviderPicker = viewModel::hideProviderPicker,
        onDismissSwitchError = viewModel::dismissSwitchError,
        onDismissDeleteConfirm = viewModel::dismissDeleteConfirm,
        onConfirmDeleteProfile = viewModel::confirmDeleteProfile,
        onOpenNeoDbSignIn = viewModel::openNeoDbSignIn,
        onSaveNeoDbConfig = viewModel::saveNeoDbConfig,
        onClearNeoDbToken = viewModel::clearNeoDbToken,
        onClearCache = viewModel::clearCache,
        listDetail = listDetail,
        openAccountId = accountMark.open,
        openFeature = featureMark.open,
        onOpenFeature = openFeaturePage,
        cloudSyncRow = {
            CloudSyncSettingsRow(
                showChevron = listDetail,
                onClick = {
                    accountMark.clear()
                    featureMark.clear()
                    cloudSyncMark.opened(true)
                    cloudSyncLauncher.launch(CloudSyncActivity.intent(context))
                },
            )
        },
        cloudSyncSelected = cloudSyncMark.open == true,
        modifier = modifier,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsContent(
    uiState: SettingsUiState,
    switchingState: ProfileManager.SwitchState,
    providerPickerVisible: Boolean,
    deleteConfirmState: DeleteConfirmState,
    onBackClick: () -> Unit,
    onSwitchToProfile: (String) -> Unit,
    onOpenService: (ServiceSetupRequest) -> Unit,
    onRequestDeleteProfile: (String) -> Unit,
    onShowProviderPicker: () -> Unit,
    onHideProviderPicker: () -> Unit,
    onDismissSwitchError: () -> Unit,
    onDismissDeleteConfirm: () -> Unit,
    onConfirmDeleteProfile: () -> Unit,
    onClearCache: () -> Unit,
    modifier: Modifier = Modifier,
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
    onOpenNeoDbSignIn: (String) -> Unit = {},
    onSaveNeoDbConfig: (String, String) -> Unit = { _, _ -> },
    onClearNeoDbToken: () -> Unit = {},
    // List-detail pane: accounts as rows, the open one highlighted (§7).
    listDetail: Boolean = false,
    openAccountId: String? = null,
    openFeature: SettingsFeature? = null,
    onOpenFeature: (SettingsFeature) -> Unit = {},
    // Settings › Storage › Cloud sync; null in previews/tests that have no app container.
    cloudSyncRow: (@Composable () -> Unit)? = null,
    cloudSyncSelected: Boolean = false,
    // The Yoin Labs row's modifier: the Tips demo finds the row by it.
    labsRowModifier: Modifier = Modifier,
    // The Tips demo opens the list scrolled and goes to its back button.
    scrollState: ScrollState = rememberScrollState(),
    backModifier: Modifier = Modifier,
    // Settings › About › Spotoolfy recap: the account in use's newest import, null when it has none (D15).
) {
    // Large title → app-bar title handoff (Pixel's collapsing header): the
    // positions land in plain float state and are read only in the bar
    // title's graphicsLayer, so scrolling redraws one layer.
    val viewportTop = remember { mutableFloatStateOf(0f) }
    val headlineTop = remember { mutableFloatStateOf(Float.NaN) }
    val headlineHeight = remember { mutableFloatStateOf(1f) }
    ProvideYoinMotionRole(role = YoinMotionRole.Standard) {
        SettingsPageBackground(listPane = listDetail, modifier = modifier) {
            Box(modifier = Modifier.fillMaxSize()) {
                Scaffold(
                    modifier = Modifier.fillMaxSize(),
                    containerColor = Color.Transparent,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    contentWindowInsets = WindowInsets(0, 0, 0, 0),
                    topBar = {
                        TopAppBar(
                            title = {
                                Text(
                                    text = stringResource(R.string.settings_title),
                                    modifier = Modifier.graphicsLayer {
                                        alpha = handoffProgress(viewportTop, headlineTop, headlineHeight)
                                        translationY = (1f - alpha) * size.height * 0.5f
                                    },
                                )
                            },
                            navigationIcon = { SettingsBackButton(onClick = onBackClick, modifier = backModifier) },
                            colors = TopAppBarDefaults.topAppBarColors(
                                containerColor = Color.Transparent,
                                titleContentColor = MaterialTheme.colorScheme.onSurface,
                                navigationIconContentColor = MaterialTheme.colorScheme.onSurface,
                            ),
                        )
                    },
                    snackbarHost = { YoinSnackbarHost(snackbarHostState) },
                ) { innerPadding ->
                    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            // Keep low-on-page fields (API key / token) above
                            // the IME (Scaffold contentWindowInsets is 0).
                            .imePadding()
                            .padding(innerPadding)
                            .onGloballyPositioned { viewportTop.floatValue = it.positionInWindow().y }
                            // Full width on every window (user, 2026-10-04):
                            // a centred reading column under a full-bleed
                            // card row read as two layouts.
                            // Rows break up and text fades under the bar, as in Library (owner 2026-11-08).
                            .seamDissolveViewport(top = SeamTop.Chrome) { scrollState.value.toFloat() }
                            .verticalScroll(scrollState)
                            .padding(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 24.dp + navBottom),
                    ) {
                        SettingsHeadline(
                            title = stringResource(R.string.settings_title),
                            titleModifier = Modifier.onGloballyPositioned {
                                headlineTop.floatValue = it.positionInWindow().y
                                headlineHeight.floatValue = it.size.height.toFloat().coerceAtLeast(1f)
                            },
                        )
                        AnimatedContent(
                            targetState = uiState,
                            transitionSpec = {
                                YoinMotion.fadeIn(role = YoinMotionRole.Standard) togetherWith
                                    YoinMotion.fadeOut(role = YoinMotionRole.Standard)
                            },
                            // Keyed on the state class so Content→Content data
                            // refreshes don't re-run the fade.
                            contentKey = { it::class },
                            label = "settingsState",
                            modifier = Modifier.fillMaxWidth(),
                        ) { state ->
                            when (state) {
                                is SettingsUiState.Loading -> Box(
                                    modifier = Modifier.fillMaxWidth(),
                                    contentAlignment = Alignment.Center,
                                ) { YoinLoadingIndicator() }

                                is SettingsUiState.Content -> Column(
                                    verticalArrangement = Arrangement.spacedBy(28.dp),
                                ) {
                                    AccountsSection(
                                        profileCards = state.profileCards,
                                        canAddProfile = state.canAddProfile,
                                        maxProfiles = state.maxProfiles,
                                        onSwitchToProfile = onSwitchToProfile,
                                        onOpenService = onOpenService,
                                        onRequestDeleteProfile = onRequestDeleteProfile,
                                        onAddAccount = onShowProviderPicker,
                                        asRows = listDetail,
                                        openAccountId = openAccountId,
                                    )
                                    SettingsGroup(title = stringResource(R.string.settings_section_features)) {
                                        item(key = SettingsFeature.SmartAssist, paintsOwnSegment = listDetail) {
                                            SmartAssistItem(
                                                apiKey = state.geminiApiKey,
                                                aiPrefs = state.aiPrefs,
                                                onOpenPage = { onOpenFeature(SettingsFeature.SmartAssist) },
                                                listDetail = listDetail,
                                                selected = openFeature in SmartAssistFeatures,
                                            )
                                        }
                                        item(key = SettingsFeature.Labs, paintsOwnSegment = listDetail) {
                                            LabsItem(
                                                listDetail = listDetail,
                                                selected = openFeature == SettingsFeature.Labs,
                                                onOpenPage = { onOpenFeature(SettingsFeature.Labs) },
                                                modifier = labsRowModifier,
                                            )
                                        }
                                        item(key = SettingsFeature.Appearance, paintsOwnSegment = listDetail) {
                                            AppearanceItem(
                                                listDetail = listDetail,
                                                selected = openFeature in setOf(
                                                    SettingsFeature.Appearance,
                                                    SettingsFeature.ScrollEdge,
                                                    SettingsFeature.ScreenCorners,
                                                ),
                                                onOpenPage = { onOpenFeature(SettingsFeature.Appearance) },
                                            )
                                        }
                                    }
                                    SettingsGroup(title = stringResource(R.string.settings_section_sync_storage)) {
                                        item(key = SettingsFeature.SyncAndBackups, paintsOwnSegment = listDetail) {
                                            SyncAndBackupsItem(
                                                listDetail = listDetail,
                                                selected = openFeature in setOf(
                                                    SettingsFeature.SyncAndBackups,
                                                    SettingsFeature.NeoDb,
                                                    SettingsFeature.PlaylistBackups,
                                                ) || cloudSyncSelected,
                                                onOpenPage = { onOpenFeature(SettingsFeature.SyncAndBackups) },
                                            )
                                        }
                                        item(key = SettingsFeature.Storage, paintsOwnSegment = listDetail) {
                                            StorageItem(
                                                cacheSizeBytes = state.cacheSizeBytes,
                                                activeProvider = state.profileCards.firstOrNull { it.isActive }?.provider,
                                                listDetail = listDetail,
                                                selected = openFeature in setOf(
                                                    SettingsFeature.Storage,
                                                    SettingsFeature.Downloads,
                                                ),
                                                onOpenPage = { onOpenFeature(SettingsFeature.Storage) },
                                            )
                                        }
                                    }
                                    SettingsGroup(title = stringResource(R.string.settings_section_help_about)) {
                                        item(key = SettingsFeature.HelpAndFeedback, paintsOwnSegment = listDetail) {
                                            HelpAndFeedbackItem(
                                                listDetail = listDetail,
                                                selected = openFeature == SettingsFeature.HelpAndFeedback ||
                                                    openFeature == SettingsFeature.Tips,
                                                onOpenPage = { onOpenFeature(SettingsFeature.HelpAndFeedback) },
                                            )
                                        }
                                        item(key = SettingsFeature.About, paintsOwnSegment = listDetail) {
                                            AboutYoinItem(
                                                listDetail = listDetail,
                                                selected = openFeature == SettingsFeature.About ||
                                                    openFeature == SettingsFeature.Licenses,
                                                onOpenPage = { onOpenFeature(SettingsFeature.About) },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                ProfileSwitchOverlay(
                    switchingState = switchingState,
                    activeName = (uiState as? SettingsUiState.Content)
                        ?.profileCards
                        ?.firstOrNull { card ->
                            card.id == (switchingState as? ProfileManager.SwitchState.Switching)?.profileId
                        }
                        ?.displayName,
                    onDismissError = onDismissSwitchError,
                )
            }
        }
    }

    if (providerPickerVisible) {
        AddAccountSheet(
            onDismiss = onHideProviderPicker,
            onPick = { service -> onOpenService(ServiceSetupRequest(service)) },
        )
    }

    (deleteConfirmState as? DeleteConfirmState.Confirming)?.let { confirm ->
        DeleteProfileDialog(
            displayName = confirm.displayName,
            onDismiss = onDismissDeleteConfirm,
            onConfirm = onConfirmDeleteProfile,
        )
    }
}

/**
 * Pixel's sub-page header: the page title set large (displaySmall) on the
 * 24dp line the group labels share, with generous air above and below.
 */
@Composable
internal fun SettingsHeadline(
    title: String,
    modifier: Modifier = Modifier,
    titleModifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Spacer(Modifier.height(40.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.displaySmall,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = titleModifier
                .padding(horizontal = 8.dp)
                .seamFade(MaterialTheme.typography.displaySmall.fontSize)
                .semantics { heading() },
        )
        Spacer(Modifier.height(36.dp))
    }
}

/** 0 while the large title is in view, 1 once it has slid fully under the bar; tracks the scroll 1:1. */
internal fun handoffProgress(
    viewportTop: MutableFloatState,
    titleTop: MutableFloatState,
    titleHeight: MutableFloatState,
): Float {
    val top = titleTop.floatValue
    if (top.isNaN()) return 0f
    return ((viewportTop.floatValue - top) / titleHeight.floatValue).coerceIn(0f, 1f)
}

/**
 * Pixel's back affordance: the arrow on a tonal circle, its left edge on the
 * same 24dp line as the large title and the group labels.
 */
@Composable
internal fun SettingsBackButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    DetailBackButton(
        onClick = onClick,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
        // End air so the handed-off bar title clears the filled circle.
        modifier = modifier.padding(start = 20.dp, end = 14.dp),
    )
}

// ── Accounts ──────────────────────────────────────────────────────────

@Composable
private fun AccountsSection(
    profileCards: List<ProfileCard>,
    canAddProfile: Boolean,
    maxProfiles: Int,
    onSwitchToProfile: (String) -> Unit,
    onOpenService: (ServiceSetupRequest) -> Unit,
    onRequestDeleteProfile: (String) -> Unit,
    onAddAccount: () -> Unit,
    asRows: Boolean = false,
    openAccountId: String? = null,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SettingsGroupLabel(
            title = stringResource(R.string.settings_section_accounts),
            trailingLabel = if (profileCards.isEmpty()) {
                null
            } else {
                stringResource(R.string.settings_accounts_count, profileCards.size, maxProfiles)
            },
        )
        if (profileCards.isEmpty()) {
            EmptyAccountsCard(onAddAccount)
            return@Column
        }
        if (asRows) {
            // List-detail: a row per account; tapping opens its page on the
            // right (the ⋮ menu keeps "Use" and "Remove").
            SettingsSegments {
                profileCards.forEach { card ->
                    item(key = card.id, paintsOwnSegment = true) {
                        ProfileAccountRow(
                            card = card,
                            selected = card.id == openAccountId,
                            onOpen = {
                                SetupService.forProvider(card.provider)?.let { service ->
                                    onOpenService(ServiceSetupRequest(service, profileId = card.id, face = card.face))
                                }
                            },
                            onUse = { onSwitchToProfile(card.id) },
                            onRemove = { onRequestDeleteProfile(card.id) },
                        )
                    }
                }
                if (canAddProfile) {
                    item(key = "add") {
                        SettingsItem(
                            icon = YoinSymbols.Add,
                            title = stringResource(R.string.settings_accounts_add),
                            onClick = onAddAccount,
                        )
                    }
                }
            }
            return@Column
        }
        AccountCardRow(
            profileCards = profileCards,
            canAddProfile = canAddProfile,
            onSwitchToProfile = onSwitchToProfile,
            onOpenService = onOpenService,
            onRequestDeleteProfile = onRequestDeleteProfile,
            onAddAccount = onAddAccount,
        )
    }
}

/**
 * The account switcher. It runs edge to edge of the screen, past the 16dp
 * page padding, so cards are only ever cut by the screen edge; resting, the
 * first card sits on the page margin. No edge fade: the row cuts cleanly.
 */
@Composable
private fun AccountCardRow(
    profileCards: List<ProfileCard>,
    canAddProfile: Boolean,
    onSwitchToProfile: (String) -> Unit,
    onOpenService: (ServiceSetupRequest) -> Unit,
    onRequestDeleteProfile: (String) -> Unit,
    onAddAccount: () -> Unit,
) {
    val bleed = 16.dp
    LazyRow(
        contentPadding = PaddingValues(horizontal = bleed, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .height(accountCardHeight())
            .ignoreParentHorizontalPadding(bleed),
    ) {
        items(items = profileCards, key = { it.id }) { card ->
            val manage = {
                SetupService.forProvider(card.provider)?.let { service ->
                    onOpenService(ServiceSetupRequest(service, profileId = card.id, face = card.face))
                }
                Unit
            }
            // Anything that needs attention — or the account you're
            // already on — opens its page; any other card switches.
            val opensPage = card.isActive || card.requiresReconnect || card.requiresCredentialsReentry
            ProfileCardTile(
                modifier = Modifier.animateItem(
                    fadeInSpec = YoinMotion.defaultEffectsSpec(),
                    placementSpec = YoinMotion.spatialSpring(),
                    fadeOutSpec = YoinMotion.defaultEffectsSpec(),
                ),
                card = card,
                tapLabel = stringResource(
                    if (opensPage) R.string.settings_cd_manage_account else R.string.settings_cd_switch_account,
                ),
                onTap = {
                    if (opensPage) manage() else onSwitchToProfile(card.id)
                },
                onManage = manage,
                onRemove = { onRequestDeleteProfile(card.id) },
            )
        }
        if (canAddProfile) {
            item(key = "add") {
                AddAccountTile(
                    onClick = onAddAccount,
                    modifier = Modifier.animateItem(
                        fadeInSpec = YoinMotion.defaultEffectsSpec(),
                        placementSpec = YoinMotion.spatialSpring(),
                        fadeOutSpec = YoinMotion.defaultEffectsSpec(),
                    ),
                )
            }
        }
    }
}

/**
 * Card height from its content, so text never clips at large font scales:
 * the fixed parts in dp (the row's 6+6 padding, the card's 16+16, the 48dp
 * avatar row, the pill's 10dp gap and 3+3 padding, a few dp of slack) plus
 * each text line converted on its own — Android 14+ scales large sp less than
 * small sp, so one summed sp value would undercount.
 */
@Composable
private fun accountCardHeight(): Dp {
    val type = MaterialTheme.typography
    return with(LocalDensity.current) {
        112.dp + type.titleMedium.lineHeight.toDp() * 2 + type.bodyMedium.lineHeight.toDp() +
            type.labelMedium.lineHeight.toDp()
    }
}

/** One account as a list-detail row: the open one detaches onto the detail pane's colour. */
@Composable
private fun ProfileAccountRow(
    card: ProfileCard,
    selected: Boolean,
    onOpen: () -> Unit,
    onUse: () -> Unit,
    onRemove: () -> Unit,
) {
    val haptics = rememberYoinHaptics()
    val identity = card.provider.serviceIdentity
    var menuOpen by remember { mutableStateOf(false) }
    SelectableSegment(selected = selected) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("account_row_${card.id}")
                .handPointer(),
            shape = LocalSettingsRowShape.current,
            color = Color.Transparent,
            onClick = {
                haptics.performClick()
                onOpen()
            },
        ) {
            Row(
                modifier = Modifier
                    .heightIn(min = 72.dp)
                    .padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                AccountAvatar(
                    monogram = monogramOf(card.title, stringResource(identity.nameRes)),
                    shapeIndex = card.avatarShape,
                    photoUrl = card.photoUrl,
                    identity = identity,
                    ringColor = LocalSettingsRowColor.current,
                    size = 40.dp,
                )
                Column(modifier = Modifier.weight(1f).seamFade()) {
                    Text(
                        text = card.title,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    accountCardLineGroups(
                        stringResource(identity.nameRes),
                        card.title,
                        card.subtitle,
                        identity.scopeRes?.let { stringResource(it) },
                    )?.let { groups ->
                        ServiceLine(groups = groups, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    AccountStatusPill(card = card, showInUse = true, modifier = Modifier.padding(top = 6.dp))
                }
                Box {
                    IconButton(
                        onClick = {
                            haptics.performTick()
                            menuOpen = true
                        },
                        modifier = Modifier.minimumTouchTarget().handPointer(),
                    ) {
                        Icon(
                            imageVector = YoinSymbols.MoreVertical,
                            contentDescription = stringResource(R.string.settings_cd_account_options_row, card.title),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    YoinDropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        if (!card.isActive) {
                            YoinDropdownMenuItem(
                                text = stringResource(R.string.settings_accounts_use),
                                onClick = {
                                    haptics.performContextClick()
                                    menuOpen = false
                                    onUse()
                                },
                            )
                        }
                        YoinDropdownMenuItem(
                            text = stringResource(R.string.settings_accounts_remove_menu),
                            onClick = {
                                haptics.performReject()
                                menuOpen = false
                                onRemove()
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyAccountsCard(onAddAccount: () -> Unit) {
    val haptics = rememberYoinHaptics()
    Surface(
        modifier = Modifier.fillMaxWidth().seamDissolve(),
        shape = YoinContainerShapes.Panel,
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                stringResource(R.string.settings_accounts_empty_title),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.seamFade(),
            )
            YoinButton(
                onClick = {
                    haptics.performClick()
                    onAddAccount()
                },
                modifier = Modifier.handPointer(),
            ) {
                Icon(YoinSymbols.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.settings_accounts_add))
            }
        }
    }
}

/**
 * One account in the switcher. The service is the colour (the account in use
 * fills with it) plus the badge on the avatar and its name on the line under
 * the account; the avatar's shape and letter tell two accounts on one
 * service apart.
 */
@Composable
private fun ProfileCardTile(
    card: ProfileCard,
    tapLabel: String,
    onTap: () -> Unit,
    onManage: () -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = rememberYoinHaptics()
    val identity = card.provider.serviceIdentity
    val tone = identity.hue.tone()
    val surfaces = settingsSurfaces()
    val containerColor by animateColorAsState(
        targetValue = if (card.isActive) tone.container else surfaces.row,
        animationSpec = YoinMotion.defaultEffectsSpec(),
        label = "accountCardContainer",
    )
    val contentColor by animateColorAsState(
        targetValue = if (card.isActive) tone.onContainer else MaterialTheme.colorScheme.onSurface,
        animationSpec = YoinMotion.defaultEffectsSpec(),
        label = "accountCardContent",
    )
    // Secondary text at full strength on the tinted card (AA at 12–14sp);
    // the usual variant colour on a plain one.
    val secondaryColor by animateColorAsState(
        targetValue = if (card.isActive) tone.onContainer else MaterialTheme.colorScheme.onSurfaceVariant,
        animationSpec = YoinMotion.defaultEffectsSpec(),
        label = "accountCardSecondary",
    )
    val scale by animateFloatAsState(
        targetValue = if (card.isActive) 1f else 0.96f,
        animationSpec = YoinMotion.spatialSpring(),
        label = "accountCardScale",
    )
    var menuOpen by remember { mutableStateOf(false) }

    Surface(
        modifier = modifier
            .width(200.dp)
            .fillMaxHeight()
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .testTag("account_card_${card.id}")
            .seamDissolve()
            .semantics {
                selected = card.isActive
                onClick(label = tapLabel) {
                    onTap()
                    true
                }
            }.handPointer(),
        shape = YoinContainerShapes.Card,
        color = containerColor,
        contentColor = contentColor,
        onClick = {
            haptics.performClick()
            onTap()
        },
    ) {
        Column(
            modifier = Modifier.padding(start = 16.dp, top = 16.dp, end = 4.dp, bottom = 16.dp),
        ) {
            Row(verticalAlignment = Alignment.Top) {
                AccountAvatar(
                    monogram = monogramOf(card.title, stringResource(identity.nameRes)),
                    shapeIndex = card.avatarShape,
                    photoUrl = card.photoUrl,
                    identity = identity,
                    ringColor = containerColor,
                )
                Spacer(Modifier.weight(1f))
                Box(modifier = Modifier.offset(y = (-8).dp)) {
                    IconButton(
                        onClick = {
                            haptics.performTick()
                            menuOpen = true
                        },
                        modifier = Modifier.minimumTouchTarget().handPointer(),
                    ) {
                        Icon(
                            imageVector = YoinSymbols.MoreVertical,
                            contentDescription = stringResource(R.string.settings_cd_account_options_card, card.title),
                            tint = secondaryColor,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    YoinDropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        YoinDropdownMenuItem(
                            text = stringResource(R.string.settings_accounts_manage),
                            onClick = {
                                haptics.performContextClick()
                                menuOpen = false
                                onManage()
                            },
                        )
                        YoinDropdownMenuItem(
                            text = stringResource(R.string.settings_accounts_remove_card),
                            onClick = {
                                haptics.performReject()
                                menuOpen = false
                                onRemove()
                            },
                        )
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            val lineGroups = accountCardLineGroups(
                stringResource(identity.nameRes),
                card.title,
                card.subtitle,
                identity.scopeRes?.let { stringResource(it) },
            )
            val stackedSublines = lineGroups != null && lineGroups.size >= 2
            // Name and service read as one cluster; the status pill is its own.
            Text(
                text = card.title,
                style = MaterialTheme.typography.titleMedium,
                maxLines = if (stackedSublines) 1 else 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(end = 12.dp).seamFade(),
            )
            lineGroups?.let { groups ->
                ServiceLine(
                    groups = groups,
                    color = secondaryColor,
                    stackedTwoPlain = true,
                    modifier = Modifier.padding(end = 12.dp).seamFade(),
                )
            }
            AccountCardPill(
                card = card,
                tone = tone,
                onManage = onManage,
                modifier = Modifier.padding(top = 10.dp),
            )
        }
    }
}

/**
 * The pill at the bottom of an account card (v4): an issue pill when the
 * account needs attention, otherwise a persistent clickable "Settings ›" pill
 * in the same slot (0 extra card height) that opens the account's page even
 * when the card itself switches on tap.
 */
@Composable
private fun AccountCardPill(
    card: ProfileCard,
    tone: SettingsTone,
    onManage: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (card.unavailableReason != null) {
        AccountStatusPill(card = card, modifier = modifier)
        return
    }
    val haptics = rememberYoinHaptics()
    val scheme = MaterialTheme.colorScheme
    val pillColor by animateColorAsState(
        targetValue = if (card.isActive) tone.onContainer.copy(alpha = 0.14f) else scheme.surfaceContainerHighest,
        animationSpec = YoinMotion.defaultEffectsSpec(),
        label = "accountManagePill",
    )
    val textColor by animateColorAsState(
        targetValue = if (card.isActive) tone.onContainer else scheme.onSurfaceVariant,
        animationSpec = YoinMotion.defaultEffectsSpec(),
        label = "accountManagePillText",
    )
    Surface(
        onClick = {
            haptics.performClick()
            onManage()
        },
        shape = YoinShapeTokens.Full,
        color = pillColor,
        contentColor = textColor,
        modifier = modifier.handPointer(),
    ) {
        Text(
            text = stringResource(R.string.settings_account_pill_manage),
            style = MaterialTheme.typography.labelMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
        )
    }
}

/**
 * The one status an account can need to say: a problem (error pill) beats
 * "In use" (a pill in the service's own accent on list rows, where the row
 * surface does not tint by active service). Otherwise nothing. Grows in and out
 * on the spatial spring.
 */
@Composable
private fun AccountStatusPill(
    card: ProfileCard,
    modifier: Modifier = Modifier,
    showInUse: Boolean = false,
) {
    val scheme = MaterialTheme.colorScheme
    val tone = card.provider.serviceIdentity.hue.tone()
    val issue = card.unavailableReason?.let { accountIssueLabel(it) }
    val status: Triple<String, Color, Color>? = when {
        issue != null -> Triple(issue, scheme.errorContainer, scheme.onErrorContainer)
        showInUse && card.isActive -> Triple(
            stringResource(R.string.landing_ready_in_use),
            tone.accent,
            tone.onAccent,
        )
        else -> null
    }
    // Keep the last label on screen while the pill shrinks away.
    var shown by remember { mutableStateOf(status) }
    if (status != null) shown = status
    AnimatedVisibility(
        visible = status != null,
        modifier = modifier,
        enter = expandVertically(
            animationSpec = YoinMotion.spatialSpring(),
            expandFrom = Alignment.Top,
        ) + YoinMotion.fadeIn(role = YoinMotionRole.Standard),
        exit = shrinkVertically(
            animationSpec = YoinMotion.spatialSpring(),
            shrinkTowards = Alignment.Top,
        ) + YoinMotion.fadeOut(role = YoinMotionRole.Standard),
    ) {
        val (label, container, content) = shown ?: return@AnimatedVisibility
        val pillColor by animateColorAsState(
            targetValue = container,
            animationSpec = YoinMotion.defaultEffectsSpec(),
            label = "accountStatusPill",
        )
        val textColor by animateColorAsState(
            targetValue = content,
            animationSpec = YoinMotion.defaultEffectsSpec(),
            label = "accountStatusPillText",
        )
        Surface(
            shape = YoinShapeTokens.Full,
            color = pillColor,
            contentColor = textColor,
        ) {
            AnimatedContent(
                targetState = label,
                transitionSpec = {
                    YoinMotion.fadeIn(role = YoinMotionRole.Standard) togetherWith
                        YoinMotion.fadeOut(role = YoinMotionRole.Standard)
                },
                label = "accountStatusLabel",
            ) { text ->
                Text(
                    text = text,
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                )
            }
        }
    }
}

@Composable
private fun AddAccountTile(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val haptics = rememberYoinHaptics()
    Surface(
        modifier = modifier
            .width(112.dp)
            .fillMaxHeight()
            .testTag("add_account")
            .seamDissolve()
            .handPointer(),
        shape = YoinContainerShapes.Card,
        color = settingsSurfaces().row,
        contentColor = MaterialTheme.colorScheme.primary,
        onClick = {
            haptics.performClick()
            onClick()
        },
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
        ) {
            Icon(YoinSymbols.Add, contentDescription = null, modifier = Modifier.size(28.dp))
            Text(
                stringResource(R.string.settings_accounts_add_short),
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.seamFade(),
            )
        }
    }
}

/** Settings' flat page colour (Pixel Settings), in place of the shell's gradient. */
@Composable
internal fun SettingsPageBackground(
    modifier: Modifier = Modifier,
    // The list pane of the two-pane split steps down to surfaceDim.
    listPane: Boolean = false,
    content: @Composable BoxScope.() -> Unit,
) {
    val page by animateColorAsState(
        targetValue = settingsSurfaces(listPane).page,
        animationSpec = YoinMotion.defaultEffectsSpec(),
        label = "settingsPage",
    )
    CompositionLocalProvider(LocalSettingsHueSource provides rememberSystemPrimary()) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(page),
            content = content,
        )
    }
}

// ── Add account sheet ────────────────────────────────────────────────

/**
 * Just the choice: name + one short line each. What a service can do is
 * told on its own page, after the user shows interest by tapping it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddAccountSheet(
    onDismiss: () -> Unit,
    onPick: (SetupService) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val pick: (SetupService) -> Unit = { service ->
        scope.launch {
            sheetState.hide()
            onDismiss()
            onPick(service)
        }
    }
    YoinModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 16.dp),
        ) {
            Text(
                text = stringResource(R.string.settings_add_sheet_title),
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(start = 24.dp, end = 24.dp, bottom = 12.dp),
            )
            ServiceChoiceRow(
                identity = ProviderKind.SUBSONIC.serviceIdentity,
                summary = stringResource(R.string.settings_provider_subsonic_summary),
                onClick = { pick(SetupService.Subsonic) },
            )
            ServiceChoiceRow(
                identity = ProviderKind.PLEX.serviceIdentity,
                summary = stringResource(R.string.settings_provider_plex_summary),
                onClick = { pick(SetupService.Plex) },
            )
            ServiceChoiceRow(
                identity = ProviderKind.SPOTIFY.serviceIdentity,
                summary = stringResource(R.string.settings_provider_spotify_summary),
                onClick = { pick(SetupService.Spotify) },
            )
            ServiceChoiceRow(
                identity = ProviderKind.APPLE_MUSIC.serviceIdentity,
                summary = stringResource(R.string.settings_provider_apple_summary),
                badge = stringResource(R.string.settings_provider_badge_preview),
                onClick = { pick(SetupService.AppleMusic) },
            )
            ServiceChoiceRow(
                identity = ProviderKind.LOCAL.serviceIdentity,
                summary = stringResource(R.string.settings_provider_local_summary),
                onClick = null,
            )
        }
    }
}

@Composable
private fun ServiceChoiceRow(
    identity: ServiceIdentity,
    summary: String,
    onClick: (() -> Unit)?,
    badge: String? = null,
) {
    val haptics = rememberYoinHaptics()
    val enabled = onClick != null
    Surface(
        modifier = (Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .alpha(if (enabled) 1f else 0.5f))
            .handPointer(enabled = enabled),
        onClick = {
            haptics.performClick()
            onClick?.invoke()
        },
        enabled = enabled,
        shape = YoinContainerShapes.Card,
        color = Color.Transparent,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SettingsRowIcon(identity.glyph, tone = identity.hue.tone())
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(identity.nameRes), style = MaterialTheme.typography.titleMedium)
                    if (badge != null) {
                        Surface(
                            shape = YoinShapeTokens.Full,
                            color = MaterialTheme.colorScheme.tertiaryContainer,
                            contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                        ) {
                            Text(
                                badge,
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                            )
                        }
                    }
                }
                Text(
                    summary,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (enabled) {
                Icon(
                    YoinSymbols.ChevronRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

// ── Features ─────────────────────────────────────────────────────────

/** The list's AI row: which service and tier are in use; opens the AI page (on the right in list-detail). */
@Composable
private fun SmartAssistItem(
    apiKey: String,
    aiPrefs: AiProviderPrefs,
    onOpenPage: () -> Unit,
    listDetail: Boolean = true,
    selected: Boolean = false,
) {
    val ai = AiSettings(aiPrefs, geminiKey = apiKey)
    FeaturePageRow(
        icon = YoinSymbols.Sparkle,
        title = stringResource(R.string.settings_assist_title),
        // Only the service (Rebecca: the tier alone, "Gemini 好", reads ambiguously); Smart assist › Online AI
        // names the tier. Without a key the row says what is inside (Magic links works without one).
        summary = if (ai.isReady) providerName(ai.provider) else stringResource(R.string.settings_assist_summary_empty),
        selected = selected,
        onClick = onOpenPage,
        listDetail = listDetail,
    )
}

/** Settings › Features › Yoin Labs: standalone experimental features entry parallel to Smart assist. */
@Composable
private fun LabsItem(
    listDetail: Boolean,
    selected: Boolean,
    onOpenPage: () -> Unit,
    modifier: Modifier = Modifier,
) {
    FeaturePageRow(
        icon = YoinSymbols.Insights,
        title = stringResource(R.string.settings_labs_title),
        summary = stringResource(R.string.settings_labs_summary),
        selected = selected,
        onClick = onOpenPage,
        listDetail = listDetail,
        modifier = modifier,
    )
}

/** Every page under Settings › Smart assist: the root row is the open one while any of them is. */
private val SmartAssistFeatures = setOf(
    SettingsFeature.SmartAssist,
    SettingsFeature.AssistLyrics,
    SettingsFeature.AssistAbout,
    SettingsFeature.AssistHome,
    SettingsFeature.AssistOnDevice,
    SettingsFeature.MusicLinks,
    SettingsFeature.Gemini,
    SettingsFeature.AiServices,
    SettingsFeature.AiService,
    SettingsFeature.AiTiers,
    SettingsFeature.AiTry,
    SettingsFeature.NanoDiagnostics,
    SettingsFeature.TensorEasterEgg,
)

@Composable
private fun NeoDbItem(
    instance: String,
    accessToken: String,
    initiallyExpanded: Boolean,
    onOpenSignIn: (String) -> Unit,
    onSaveConfig: (String, String) -> Unit,
    onClearToken: () -> Unit,
    onOpenPage: (() -> Unit)? = null,
    listDetail: Boolean = true,
    selected: Boolean = false,
    asPage: Boolean = false,
) {
    if (onOpenPage != null) {
        FeaturePageRow(
            icon = YoinSymbols.Reviews,
            title = stringResource(R.string.settings_neodb_title),
            summary = stringResource(
                if (accessToken.isNotBlank()) {
                    R.string.settings_neodb_summary_on
                } else {
                    R.string.settings_neodb_summary_off
                },
            ),
            selected = selected,
            onClick = onOpenPage,
            listDetail = listDetail,
        )
        return
    }
    var expanded by rememberSaveable { mutableStateOf(initiallyExpanded) }
    var draftInstance by rememberSaveable(instance) { mutableStateOf(instance) }
    var draftToken by rememberSaveable(accessToken) { mutableStateOf(accessToken) }
    var showManualToken by rememberSaveable { mutableStateOf(false) }
    val signedIn = accessToken.isNotBlank()

    SettingsExpandableItem(
        icon = YoinSymbols.Reviews,
        title = stringResource(R.string.settings_neodb_title_page),
        summary = stringResource(
            if (signedIn) R.string.settings_neodb_summary_on_page else R.string.settings_neodb_summary_off_page,
        ),
        expanded = expanded,
        onExpandedChange = { expanded = it },
        collapsible = !asPage,
    ) {
        ExpressiveTextField(
            value = draftInstance,
            onValueChange = { draftInstance = it },
            label = stringResource(R.string.settings_neodb_instance_label),
            placeholder = stringResource(R.string.settings_neodb_instance_placeholder),
            modifier = Modifier.fillMaxWidth(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            YoinButton(onClick = { onOpenSignIn(draftInstance) }, modifier = Modifier.handPointer()) {
                Text(
                    stringResource(
                        if (signedIn) R.string.settings_neodb_sign_in_again else R.string.settings_neodb_sign_in,
                    ),
                )
            }
            if (signedIn) {
                TextButton(
                    onClick = {
                        draftToken = ""
                        onClearToken()
                    },
                    modifier = Modifier.handPointer(),
                ) { Text(stringResource(R.string.settings_neodb_sign_out)) }
            }
        }
        // Manual token is an escape hatch, not a step — hidden until asked for.
        AnimatedContent(
            targetState = showManualToken,
            transitionSpec = {
                YoinMotion.fadeIn(role = YoinMotionRole.Standard) togetherWith
                    YoinMotion.fadeOut(role = YoinMotionRole.Standard)
            },
            contentAlignment = Alignment.TopStart,
            label = "neoDbManualToken",
        ) { manual ->
            if (!manual) {
                TextButton(onClick = { showManualToken = true }, modifier = Modifier.handPointer()) {
                    Text(stringResource(R.string.settings_neodb_use_token))
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    SecretTextField(
                        value = draftToken,
                        onValueChange = { draftToken = it },
                        label = stringResource(R.string.settings_neodb_token_label),
                        placeholder = stringResource(R.string.settings_neodb_token_placeholder),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedButton(
                        onClick = { onSaveConfig(draftInstance, draftToken) },
                        enabled = draftToken.isNotBlank() && draftToken.trim() != accessToken.trim(),
                        modifier = Modifier.handPointer(enabled = draftToken.isNotBlank() && draftToken.trim() != accessToken.trim()),
                    ) { Text(stringResource(R.string.settings_neodb_save_token)) }
                }
            }
        }
    }
}

/** A Features row in list-detail: opens the feature's page on the right, marked while open. */
@Composable
private fun FeaturePageRow(
    icon: ImageVector,
    title: String,
    summary: String?,
    selected: Boolean,
    onClick: () -> Unit,
    listDetail: Boolean = true,
    summaryContent: (@Composable ColumnScope.() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    if (!listDetail) {
        SettingsItem(
            icon = icon,
            title = title,
            summary = summary,
            summaryContent = summaryContent,
            onClick = onClick,
            modifier = modifier,
        )
        return
    }
    SelectableSegment(selected = selected) {
        SettingsItem(
            modifier = modifier,
            icon = icon,
            title = title,
            summary = summary,
            summaryContent = summaryContent,
            onClick = onClick,
            trailing = {
                Icon(
                    imageVector = YoinSymbols.ChevronRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            },
        )
    }
}

/**
 * A row that can be the open one in the two-pane list (Pixel): open, it takes
 * the detail pane's colour and rounds all its corners, detaching from its
 * neighbours — colour on the effects spring, corners on the spatial spring.
 * Its group item must be `paintsOwnSegment`. [selectedColor]: where the open
 * row is no pane's — Home's account card, where the picked account takes its
 * service's colour, as the account in use does here. [springs]: the caller
 * springs the selection itself (Home's account card, on paced frames) and the
 * segment draws it as it stands; null, the segment springs it on [selected].
 */
@Composable
internal fun SelectableSegment(
    selected: Boolean,
    selectedColor: Color = settingsSurfaces().rowSelected,
    springs: SegmentSelection? = null,
    content: @Composable () -> Unit
) {
    val surfaces = settingsSurfaces()
    val container = if (springs != null) {
        lerp(surfaces.row, selectedColor, springs.colour().coerceIn(0f, 1f))
    } else {
        animateColorAsState(
            targetValue = if (selected) selectedColor else surfaces.row,
            animationSpec = YoinMotion.defaultEffectsSpec(),
            label = "segmentSelection",
        ).value
    }
    val shape = if (springs != null) selectedRowShape(springs.corners()) else animateSelectedRowShape(selected)
    Surface(
        color = container,
        shape = shape,
        // The open row is the selected one for TalkBack, too.
        modifier = Modifier.seamDissolve().semantics { this.selected = selected },
    ) {
        CompositionLocalProvider(LocalSettingsRowShape provides shape, LocalSettingsRowColor provides container) {
            content()
        }
    }
}

/**
 * A [SelectableSegment]'s selection as its caller springs it, each 0 (the
 * row) to 1 (selected): its colour (an effects spring) and its corners (a
 * spatial one).
 */
internal class SegmentSelection(val colour: () -> Float, val corners: () -> Float)

/** The colour behind the current row (for badges that ring-cut against it). */
internal val LocalSettingsRowColor = staticCompositionLocalOf { Color.Unspecified }

/** Which Settings feature a [SettingsFeatureScreen] shows. */
enum class SettingsFeature {
    SmartAssist,
    AssistLyrics,
    AssistAbout,
    AssistHome,
    AssistOnDevice,
    Gemini,
    AiServices,

    /** One service's page; which one is [SettingsFeatureScreen]'s `aiService`. */
    AiService,
    AiTiers,
    AiTry,
    Appearance,
    MusicLinks,
    SyncAndBackups,
    Storage,
    HelpAndFeedback,
    NeoDb,
    Labs,
    NanoDiagnostics,
    TensorEasterEgg,
    ScrollEdge,
    ScreenCorners,
    StreamQuality,
    VolumeLeveling,
    Downloads,
    Tips,
    PlaylistBackups,
    Licenses,
    About,
}

/**
 * A Settings feature (AI features / NeoDB) as its own page — the right pane of
 * the Settings list-detail (断点交接 §7). Same controls as the in-place
 * expansion on narrow windows, always open.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SettingsFeatureScreen(
    viewModel: SettingsViewModel,
    feature: SettingsFeature,
    onBackClick: () -> Unit,
    modifier: Modifier = Modifier,
    aiService: AiProvider = AiProvider.Gemini,
) {
    if (feature == SettingsFeature.ScreenCorners) {
        // A page of its own: the whole window is its preview, no list scaffold.
        ScreenCornersPage(onBackClick = onBackClick, modifier = modifier)
        return
    }
    if (feature == SettingsFeature.TensorEasterEgg) {
        TensorEasterEggPage(onBackClick = onBackClick, modifier = modifier)
        return
    }
    val uiState by viewModel.uiState.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val neoDbOAuthLauncher = rememberLauncherForActivityResult(NeoDBOAuthContract()) { result ->
        viewModel.commitNeoDbOAuth(result)
    }
    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is SettingsOneShotEvent.LaunchNeoDbOAuth -> neoDbOAuthLauncher.launch(event.instance)
                is SettingsOneShotEvent.ShowError ->
                    scope.launch { snackbarHostState.showSnackbar(event.message.asString(context)) }
            }
        }
    }
    val featureTitle = when (feature) {
        SettingsFeature.SmartAssist -> stringResource(R.string.settings_assist_title)
        SettingsFeature.AssistLyrics -> stringResource(R.string.assist_lyrics_title)
        SettingsFeature.AssistAbout -> stringResource(R.string.assist_about_title)
        SettingsFeature.AssistHome -> stringResource(R.string.assist_home_title)
        SettingsFeature.AssistOnDevice -> stringResource(R.string.assist_on_device_title)
        SettingsFeature.Gemini -> stringResource(R.string.assist_ai_service_title)
        SettingsFeature.AiServices -> stringResource(R.string.ai_services_title)
        SettingsFeature.AiService -> providerName(aiService)
        SettingsFeature.AiTiers -> stringResource(R.string.ai_tiers_label)
        SettingsFeature.AiTry -> stringResource(R.string.ai_try)
        SettingsFeature.Appearance -> stringResource(R.string.settings_section_appearance)
        SettingsFeature.MusicLinks -> stringResource(R.string.settings_music_links_title)
        SettingsFeature.SyncAndBackups -> stringResource(R.string.settings_sync_backups_title)
        SettingsFeature.Storage -> stringResource(R.string.settings_section_storage)
        SettingsFeature.HelpAndFeedback -> stringResource(R.string.settings_help_feedback_title)
        SettingsFeature.NeoDb -> stringResource(R.string.settings_neodb_title_page)
        SettingsFeature.Labs -> stringResource(R.string.settings_labs_title)
        SettingsFeature.NanoDiagnostics -> stringResource(R.string.nano_diag_title)
        SettingsFeature.TensorEasterEgg -> stringResource(R.string.labs_sing_model_name)
        SettingsFeature.ScrollEdge -> stringResource(R.string.settings_motion_scroll_edge)
        SettingsFeature.ScreenCorners -> stringResource(R.string.settings_motion_screen_corners)
        SettingsFeature.StreamQuality -> stringResource(R.string.settings_stream_quality_title)
        SettingsFeature.VolumeLeveling -> stringResource(R.string.settings_volume_leveling_title)
        SettingsFeature.Downloads -> stringResource(R.string.settings_downloads_title)
        SettingsFeature.Tips -> stringResource(R.string.settings_about_tips)
        SettingsFeature.PlaylistBackups -> stringResource(R.string.settings_playlist_backups_title)
        SettingsFeature.Licenses -> stringResource(R.string.settings_about_licenses)
        SettingsFeature.About -> stringResource(R.string.settings_about_yoin_title)
    }
    SettingsFeaturePageFrame(
        title = featureTitle,
        onBackClick = onBackClick,
        modifier = modifier,
        snackbarHostState = snackbarHostState,
    ) {
        val content = uiState as? SettingsUiState.Content
        if (feature == SettingsFeature.SmartAssist) {
            SmartAssistPageContent()
        } else if (feature == SettingsFeature.AssistLyrics) {
            AssistLyricsPageContent()
        } else if (feature == SettingsFeature.AssistAbout) {
            AssistAboutPageContent()
        } else if (feature == SettingsFeature.AssistHome) {
            AssistHomePageContent()
        } else if (feature == SettingsFeature.AssistOnDevice) {
            AssistOnDevicePageContent()
        } else if (feature == SettingsFeature.Gemini) {
            // Its own ViewModel over the AI settings: no need to wait for the Settings state.
            AiSettingsPageContent()
        } else if (feature == SettingsFeature.AiServices) {
            AiServicesPageContent()
        } else if (feature == SettingsFeature.AiService) {
            AiServicePageContent(aiService)
        } else if (feature == SettingsFeature.AiTiers) {
            AiTiersPageContent()
        } else if (feature == SettingsFeature.AiTry) {
            AiTryPageContent()
        } else if (feature == SettingsFeature.Appearance) {
            AppearancePageContent()
        } else if (feature == SettingsFeature.MusicLinks) {
            // Reads only the clipboard setting: no need to wait for the Settings state.
            MusicLinksPageContent()
        } else if (feature == SettingsFeature.ScrollEdge) {
            // Reads only the global style: no need to wait for the Settings state.
            ScrollEdgePageContent()
        } else if (feature == SettingsFeature.StreamQuality) {
            StreamQualityPageContent()
        } else if (feature == SettingsFeature.VolumeLeveling) {
            VolumeLevelingPageContent()
        } else if (feature == SettingsFeature.Downloads) {
            DownloadsPageContent()
        } else if (feature == SettingsFeature.Labs) {
            LabsPageContent()
        } else if (feature == SettingsFeature.NanoDiagnostics) {
            NanoDiagnosticsPageContent()
        } else if (feature == SettingsFeature.HelpAndFeedback) {
            HelpAndFeedbackPageContent(snackbarHostState = snackbarHostState)
        } else if (feature == SettingsFeature.Tips) {
            TipsPageContent()
        } else if (feature == SettingsFeature.Licenses) {
            OpenSourceLicensesPageContent()
        } else if (feature == SettingsFeature.About) {
            AboutYoinPageContent(snackbarHostState = snackbarHostState)
        } else if (feature == SettingsFeature.PlaylistBackups) {
            // Its own ViewModel over the backups table: no need to wait for the Settings state.
            PlaylistBackupsPageContent()
        } else if (content == null) {
            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                YoinLoadingIndicator()
            }
        } else if (feature == SettingsFeature.SyncAndBackups) {
            SyncAndBackupsPageContent(content = content, viewModel = viewModel)
        } else if (feature == SettingsFeature.Storage) {
            StoragePageContent(content = content, onClearCache = viewModel::clearCache)
        } else {
            SettingsSegments {
                item {
                    when (feature) {
                        SettingsFeature.NeoDb -> NeoDbItem(
                            instance = content.neoDbInstance,
                            accessToken = content.neoDbAccessToken,
                            initiallyExpanded = true,
                            onOpenSignIn = viewModel::openNeoDbSignIn,
                            onSaveConfig = viewModel::saveNeoDbConfig,
                            onClearToken = viewModel::clearNeoDbToken,
                            asPage = true,
                        )
                        else -> Unit
                    }
                }
            }
        }
    }
}

/**
 * A Settings feature page's frame: the page colour, the back button and the bar title that takes over from
 * the large [title] as it scrolls under the bar, and [content] in a full-width scrolling column under the
 * headline. Every SettingsFeatureActivity page but the whole-window ones (Screen corners, the Tensor egg).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SettingsFeaturePageFrame(
    title: String,
    onBackClick: () -> Unit,
    modifier: Modifier = Modifier,
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
    scrollState: ScrollState = rememberScrollState(),
    backModifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val viewportTop = remember { mutableFloatStateOf(0f) }
    val headlineTop = remember { mutableFloatStateOf(Float.NaN) }
    val headlineHeight = remember { mutableFloatStateOf(1f) }
    ProvideYoinMotionRole(role = YoinMotionRole.Standard) {
        SettingsPageBackground(modifier = modifier) {
            Scaffold(
                modifier = Modifier.fillMaxSize(),
                containerColor = Color.Transparent,
                contentColor = MaterialTheme.colorScheme.onSurface,
                contentWindowInsets = WindowInsets(0, 0, 0, 0),
                topBar = {
                    TopAppBar(
                        title = {
                            Text(
                                text = title,
                                modifier = Modifier.graphicsLayer {
                                    alpha = handoffProgress(viewportTop, headlineTop, headlineHeight)
                                    translationY = (1f - alpha) * size.height * 0.5f
                                },
                            )
                        },
                        navigationIcon = { SettingsBackButton(onClick = onBackClick, modifier = backModifier) },
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = Color.Transparent,
                            navigationIconContentColor = MaterialTheme.colorScheme.onSurface,
                        ),
                    )
                },
                snackbarHost = { YoinSnackbarHost(snackbarHostState) },
            ) { innerPadding ->
                val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .imePadding()
                        .padding(innerPadding)
                        .onGloballyPositioned { viewportTop.floatValue = it.positionInWindow().y }
                        .seamDissolveViewport(top = SeamTop.Chrome) { scrollState.value.toFloat() }
                        .verticalScroll(scrollState)
                        .padding(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 24.dp + navBottom),
                ) {
                    SettingsHeadline(
                        title = title,
                        titleModifier = Modifier.onGloballyPositioned {
                            headlineTop.floatValue = it.positionInWindow().y
                            headlineHeight.floatValue = it.size.height.toFloat().coerceAtLeast(1f)
                        },
                    )
                    content()
                }
            }
        }
    }
}

// ── Appearance ───────────────────────────────────────────────────────

/** Settings › Features and appearance › Appearance (v4): scroll edge + screen corners summary. */
@Composable
private fun AppearanceItem(
    listDetail: Boolean,
    selected: Boolean,
    onOpenPage: () -> Unit,
) {
    val title = stringResource(R.string.settings_section_appearance)
    val edge = stringResource(currentSeamTopStyle().nameRes)
    val radius = currentScreenCornerRadius().value.roundToInt()
    val corners = if (ScreenCorners.userRadius == null) {
        stringResource(R.string.screen_corners_follow)
    } else {
        stringResource(R.string.screen_corners_value, radius)
    }
    FeaturePageRow(
        icon = YoinSymbols.Palette,
        title = title,
        summary = null,
        summaryContent = {
            MetaLine(
                groups = listOf(MetaGroup.Plain(edge), MetaGroup.Plain(corners, muted = true)),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
        selected = selected,
        onClick = onOpenPage,
        listDetail = listDetail,
    )
}

/**
 * The Appearance page (v4): inline Scroll edge live preview cards, Desktop layout, then the Screen corners row.
 * [demoDesktopLayout]: the Tips demo's own Desktop layout section; the page's other rows then change and open nothing.
 */
@Composable
internal fun AppearancePageContent(demoDesktopLayout: (@Composable () -> Unit)? = null) {
    val demo = demoDesktopLayout != null
    val context = LocalContext.current
    Column(verticalArrangement = Arrangement.spacedBy(28.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SettingsGroupLabel(title = stringResource(R.string.settings_motion_scroll_edge))
            ScrollEdgeCardsSection(onSelect = if (demo) { _ -> } else null)
        }
        if (demoDesktopLayout != null) demoDesktopLayout() else DesktopLayoutSection()
        SettingsSegments {
            item(key = SettingsFeature.ScreenCorners) {
                ScreenCornersItem(
                    listDetail = false,
                    selected = false,
                    onOpenPage = {
                        if (!demo) context.startActivity(SettingsFeatureActivity.intent(context, SettingsFeature.ScreenCorners))
                    },
                )
            }
            item(key = "nav3_detail_slide_transitions") {
                val haptics = rememberYoinHaptics()
                val enabled = com.gpo.yoin.ui.navigation.DetailNav3Transitions.enabled
                SettingsItem(
                    icon = YoinSymbols.Sparkle,
                    title = stringResource(R.string.settings_motion_nav3_transitions_title),
                    summary = stringResource(R.string.settings_motion_nav3_transitions_summary),
                    onClick = {
                        haptics.performContextClick()
                        if (!demo) com.gpo.yoin.ui.navigation.DetailNav3Transitions.setEnabled(context, !enabled)
                    },
                    checked = enabled,
                    trailing = {
                        androidx.compose.material3.Switch(
                            checked = enabled,
                            onCheckedChange = null,
                            modifier = Modifier.handPointer(),
                        )
                    },
                )
            }
        }
    }
}

/** Settings › Appearance › Screen corners: opens its page (ScreenCornersPage). Android only. */
@Composable
private fun ScreenCornersItem(
    listDetail: Boolean,
    selected: Boolean,
    onOpenPage: () -> Unit,
) {
    val title = stringResource(R.string.settings_motion_screen_corners)
    val radius = currentScreenCornerRadius().value.roundToInt()
    val value = stringResource(R.string.screen_corners_value, radius)
    val summary = if (ScreenCorners.userRadius == null) stringResource(R.string.screen_corners_follow) else value
    // Following the screen: "Match screen", then the value beside it as a MetaLine group, no glyph.
    val summaryContent: (@Composable ColumnScope.() -> Unit)? = if (ScreenCorners.userRadius == null) {
        {
            MetaLine(
                groups = listOf(MetaGroup.Plain(summary), MetaGroup.Stat(value)),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    } else {
        null
    }
    if (listDetail) {
        FeaturePageRow(
            icon = YoinSymbols.Smartphone,
            title = title,
            summary = summary,
            selected = selected,
            onClick = onOpenPage,
            summaryContent = summaryContent,
        )
    } else {
        SettingsItem(
            icon = YoinSymbols.Smartphone,
            title = title,
            summary = summary,
            summaryContent = summaryContent,
            onClick = onOpenPage,
        )
    }
}

// ── Sync & storage ───────────────────────────────────────────────────

/** Settings › Sync and storage › Sync and backups (v4): Cloud sync status + playlist backup count. */
@Composable
private fun SyncAndBackupsItem(
    listDetail: Boolean,
    selected: Boolean,
    onOpenPage: () -> Unit,
) {
    val context = LocalContext.current
    val app = context.applicationContext as? YoinApplication
    val title = stringResource(R.string.settings_sync_backups_title)
    if (app == null) {
        FeaturePageRow(
            icon = YoinSymbols.Cloud,
            title = title,
            summary = stringResource(R.string.settings_sync_backups_summary_fallback),
            selected = selected,
            onClick = onOpenPage,
            listDetail = listDetail,
        )
        return
    }
    val syncState by remember(app) { app.container.cloudSync.state }.collectAsState()
    val backups by remember(app) { app.container.playlistBackupStore.observeAll() }
        .collectAsState(initial = emptyList())
    val syncText = cloudSyncEntrySummary(syncState, rememberTickingNow(), context.resources)
    val syncLabel = syncText.detail ?: syncText.status
    FeaturePageRow(
        icon = YoinSymbols.Cloud,
        title = title,
        summary = null,
        summaryContent = {
            MetaLine(
                groups = buildList {
                    add(MetaGroup.Plain(syncLabel))
                    if (backups.isNotEmpty()) {
                        add(
                            MetaGroup.Stat(
                                backups.size.toString(),
                                pluralStringResource(R.plurals.settings_sync_unit_backups, backups.size),
                            ),
                        )
                    }
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
        selected = selected,
        onClick = onOpenPage,
        listDetail = listDetail,
    )
}

@Composable
private fun SyncAndBackupsPageContent(
    content: SettingsUiState.Content,
    viewModel: SettingsViewModel,
) {
    val context = LocalContext.current
    SettingsSegments {
        item(key = "cloud-sync") {
            CloudSyncSettingsRow(
                onClick = { context.startActivity(CloudSyncActivity.intent(context)) },
            )
        }
        item(key = SettingsFeature.NeoDb) {
            NeoDbItem(
                instance = content.neoDbInstance,
                accessToken = content.neoDbAccessToken,
                initiallyExpanded = false,
                onOpenSignIn = viewModel::openNeoDbSignIn,
                onSaveConfig = viewModel::saveNeoDbConfig,
                onClearToken = viewModel::clearNeoDbToken,
                onOpenPage = {
                    context.startActivity(SettingsFeatureActivity.intent(context, SettingsFeature.NeoDb))
                },
                listDetail = false,
            )
        }
        item(key = SettingsFeature.PlaylistBackups) {
            PlaylistBackupsItem(
                listDetail = false,
                selected = false,
                onOpenPage = {
                    context.startActivity(SettingsFeatureActivity.intent(context, SettingsFeature.PlaylistBackups))
                },
            )
        }
    }
}

/** Settings › Sync and storage › Storage (v4): downloaded + cache summary, no inline Clear button on root. */
@Composable
private fun StorageItem(
    cacheSizeBytes: Long,
    activeProvider: ProviderKind?,
    listDetail: Boolean,
    selected: Boolean,
    onOpenPage: () -> Unit,
) {
    val context = LocalContext.current
    val app = context.applicationContext as? YoinApplication
    val downloadBytes = if (app != null) {
        val flow = remember(app) { app.container.offlineDownloads.downloadBytes }
        val value by flow.collectAsState()
        value
    } else {
        0L
    }
    val hasDownloads = activeProvider == ProviderKind.SUBSONIC && downloadBytes > 0L
    val plainSummary = when {
        hasDownloads -> null
        cacheSizeBytes > 0L ->
            stringResource(R.string.settings_storage_playback_cache_summary, formatBytes(cacheSizeBytes, context.resources))
        else -> stringResource(R.string.settings_cache_empty)
    }
    FeaturePageRow(
        icon = YoinSymbols.Storage,
        title = stringResource(R.string.settings_section_storage),
        summary = plainSummary,
        summaryContent = if (hasDownloads) {
            {
                MetaLine(
                    groups = listOf(
                        MetaGroup.Plain(
                            stringResource(
                                R.string.settings_storage_downloaded_short,
                                formatBytes(downloadBytes, context.resources),
                            ),
                        ),
                        MetaGroup.Plain(
                            stringResource(
                                R.string.settings_storage_cache_short,
                                formatBytes(cacheSizeBytes, context.resources),
                            ),
                            muted = true,
                        ),
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            null
        },
        selected = selected,
        onClick = onOpenPage,
        listDetail = listDetail,
    )
}

@Composable
private fun StoragePageContent(
    content: SettingsUiState.Content,
    onClearCache: () -> Unit,
) {
    val context = LocalContext.current
    val app = context.applicationContext as? YoinApplication
    val activeCard = content.profileCards.firstOrNull { it.isActive }
    val showDownloads = app != null &&
        activeCard != null &&
        Capability.OFFLINE_DOWNLOAD in ServiceFeatureCatalog.forProvider(activeCard.provider.key).capabilities
    SettingsSegments {
        item(key = "cache") { CacheItem(content.cacheSizeBytes, onClearCache) }
        if (showDownloads) {
            item(key = SettingsFeature.Downloads) {
                val offline = app.container.offlineDownloads
                SettingsItem(
                    icon = YoinSymbols.Download,
                    title = stringResource(R.string.settings_downloads_title),
                    summary = downloadsSummary(offline),
                    summaryDetail = downloadsSummaryDetail(offline),
                    onClick = {
                        context.startActivity(SettingsFeatureActivity.intent(context, SettingsFeature.Downloads))
                    },
                )
            }
        }
    }
}

// ── Help & about ─────────────────────────────────────────────────────

/** Settings › Help and about › Help and feedback (v4): tips read summary; opens 2-group Help and feedback page. */
@Composable
private fun HelpAndFeedbackItem(
    listDetail: Boolean,
    selected: Boolean,
    onOpenPage: () -> Unit,
) {
    FeaturePageRow(
        icon = YoinSymbols.Comment,
        title = stringResource(R.string.settings_help_feedback_title),
        summary = helpTipsSummary(),
        selected = selected,
        onClick = onOpenPage,
        listDetail = listDetail,
    )
}

@Composable
internal fun HelpAndFeedbackPageContent(snackbarHostState: SnackbarHostState) {
    val context = LocalContext.current
    Column(verticalArrangement = Arrangement.spacedBy(28.dp)) {
        SettingsSegments {
            item(key = SettingsFeature.Tips) {
                TipsItem(
                    listDetail = false,
                    selected = false,
                    onOpenPage = {
                        context.startActivity(SettingsFeatureActivity.intent(context, SettingsFeature.Tips))
                    },
                )
            }
            item(key = "welcome-guide") { WelcomeGuideItem() }
            item(key = "docs") { DocsItem(snackbarHostState) }
        }
        SettingsSegments {
            item(key = "feedback") { FeedbackItem(snackbarHostState) }
            item(key = "export-log") { ExportLogItem(snackbarHostState) }
        }
    }
}

/** Settings › Help and feedback › Tips: every tip Home's bubble brings up, to read again or mark unread. */
@Composable
private fun TipsItem(
    listDetail: Boolean,
    selected: Boolean,
    onOpenPage: () -> Unit,
) {
    val title = stringResource(R.string.settings_about_tips)
    val summary = tipsReadSummary()
    if (listDetail) {
        FeaturePageRow(icon = YoinSymbols.Sparkle, title = title, summary = summary, selected = selected, onClick = onOpenPage)
    } else {
        SettingsItem(icon = YoinSymbols.Sparkle, title = title, summary = summary, onClick = onOpenPage)
    }
}

/** Settings › About Yoin › Open source licenses: the fonts and libraries Yoin ships, and their licenses. */
@Composable
private fun LicensesItem(
    listDetail: Boolean,
    selected: Boolean,
    onOpenPage: () -> Unit,
) {
    val title = stringResource(R.string.settings_about_licenses)
    if (listDetail) {
        FeaturePageRow(icon = YoinSymbols.Code, title = title, summary = null, selected = selected, onClick = onOpenPage)
    } else {
        SettingsItem(icon = YoinSymbols.Code, title = title, onClick = onOpenPage)
    }
}

/** Settings › Sync and backups › Playlist backups: the backups saved from playlist pages (docs/playlist-transfer.md §7). */
@Composable
private fun PlaylistBackupsItem(
    listDetail: Boolean,
    selected: Boolean,
    onOpenPage: () -> Unit,
) {
    val title = stringResource(R.string.settings_playlist_backups_title)
    if (listDetail) {
        FeaturePageRow(
            icon = YoinSymbols.Playlist,
            title = title,
            summary = null,
            selected = selected,
            onClick = onOpenPage,
        )
    } else {
        SettingsItem(icon = YoinSymbols.Playlist, title = title, onClick = onOpenPage)
    }
}

/** Settings › Help and about › About Yoin (v4): version summary; opens single 4-row group. */
@Composable
private fun AboutYoinItem(
    listDetail: Boolean,
    selected: Boolean,
    onOpenPage: () -> Unit,
) {
    val title = stringResource(R.string.settings_about_yoin_title)
    val summary = stringResource(R.string.settings_about_version, BuildConfig.VERSION_NAME)
    if (listDetail) {
        FeaturePageRow(icon = YoinSymbols.Info, title = title, summary = summary, selected = selected, onClick = onOpenPage)
    } else {
        SettingsItem(icon = YoinSymbols.Info, title = title, summary = summary, onClick = onOpenPage)
    }
}

/** The About Yoin page (v4): single group (Version, Website, Privacy policy, Yoin Symbols, Open source licenses). */
@Composable
internal fun AboutYoinPageContent(snackbarHostState: SnackbarHostState) {
    val context = LocalContext.current
    SettingsSegments {
        item(key = "version") {
            SettingsItem(
                icon = YoinSymbols.Info,
                title = stringResource(R.string.settings_about_version, BuildConfig.VERSION_NAME),
            )
        }
        item(key = "website") { WebsiteItem(snackbarHostState) }
        item(key = "privacy") { PrivacyPolicyItem(snackbarHostState) }
        item(key = "symbols") { YoinSymbolsItem(snackbarHostState) }
        item(key = SettingsFeature.Licenses) {
            LicensesItem(
                listDetail = false,
                selected = false,
                onOpenPage = {
                    context.startActivity(SettingsFeatureActivity.intent(context, SettingsFeature.Licenses))
                },
            )
        }
    }
    Text(
        text = stringResource(R.string.settings_trademark_plex),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 8.dp, end = 8.dp, top = 16.dp).seamFade(),
    )
}

/** Settings › About › Welcome guide: back to Home with the landing running again (accounts kept). */
@Composable
private fun WelcomeGuideItem() {
    val context = LocalContext.current
    SettingsItem(
        icon = YoinSymbols.Refresh,
        title = stringResource(R.string.settings_about_welcome_guide),
        summary = stringResource(R.string.settings_about_welcome_guide_summary),
        onClick = { context.startActivity(MainActivity.welcomeGuideIntent(context)) },
    )
}

/** Settings › About › Send feedback: the public feedback form, in the browser. */
@Composable
private fun FeedbackItem(snackbarHostState: SnackbarHostState) {
    ExternalPageItem(
        icon = YoinSymbols.Send,
        title = stringResource(R.string.settings_about_feedback),
        url = YoinLinks.FEEDBACK_FORM,
        openFailed = stringResource(R.string.settings_about_feedback_open_failed),
        snackbarHostState = snackbarHostState,
    )
}

/**
 * Settings › Help and about › Export log (iOS's row): the playback diagnostics log ([PlayTrace]) as a .txt
 * through the system share sheet; nothing leaves the phone unless the user picks where it goes.
 */
@Composable
private fun ExportLogItem(snackbarHostState: SnackbarHostState) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val failed = stringResource(R.string.settings_about_export_log_failed)
    SettingsItem(
        icon = YoinSymbols.Share,
        title = stringResource(R.string.settings_about_export_log),
        summary = stringResource(R.string.settings_about_export_log_summary),
        onClick = {
            scope.launch {
                val shared = runCatching {
                    val file = withContext(Dispatchers.IO) { PlayTrace.writeExport(context) }
                    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                    val send = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_STREAM, uri)
                        clipData = ClipData.newRawUri(null, uri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    context.startActivity(Intent.createChooser(send, null))
                }
                shared.exceptionOrNull()?.let { error ->
                    if (error is CancellationException) throw error
                    snackbarHostState.showSnackbar(failed)
                }
            }
        },
    )
}

/** Settings › About › Website: yoin.gojyuplus.com, in the app's language. */
@Composable
private fun WebsiteItem(snackbarHostState: SnackbarHostState) {
    val language = LocalConfiguration.current.locales[0].language
    ExternalPageItem(
        icon = YoinSymbols.Launch,
        title = stringResource(R.string.settings_about_website),
        url = YoinLinks.website(language),
        openFailed = stringResource(R.string.settings_about_website_open_failed),
        snackbarHostState = snackbarHostState,
    )
}

/** Settings › About › Docs: the user docs on the website, in the app's language. */
@Composable
private fun DocsItem(snackbarHostState: SnackbarHostState) {
    val language = LocalConfiguration.current.locales[0].language
    ExternalPageItem(
        icon = YoinSymbols.Note,
        title = stringResource(R.string.settings_about_docs),
        url = YoinLinks.docs(language),
        openFailed = stringResource(R.string.settings_about_docs_open_failed),
        snackbarHostState = snackbarHostState,
    )
}

@Composable
private fun PrivacyPolicyItem(snackbarHostState: SnackbarHostState) {
    ExternalPageItem(
        icon = YoinSymbols.Launch,
        title = stringResource(R.string.settings_about_privacy_policy),
        url = YoinLinks.PRIVACY_POLICY,
        openFailed = stringResource(R.string.settings_about_privacy_open_failed),
        snackbarHostState = snackbarHostState,
    )
}

/** Settings › About › Icons: the icon library's page (YOI-10). */
@Composable
private fun YoinSymbolsItem(snackbarHostState: SnackbarHostState) {
    ExternalPageItem(
        icon = YoinSymbols.Launch,
        title = stringResource(R.string.settings_about_symbols),
        url = YoinLinks.YOIN_SYMBOLS,
        openFailed = stringResource(R.string.settings_about_website_open_failed),
        snackbarHostState = snackbarHostState,
    )
}

/** A row that opens one of [YoinLinks] in the browser; [openFailed] when nothing can open it. */
@Composable
private fun ExternalPageItem(
    icon: ImageVector,
    title: String,
    url: String,
    openFailed: String,
    snackbarHostState: SnackbarHostState,
) {
    val uriHandler = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    SettingsItem(
        icon = icon,
        title = title,
        onClick = {
            runCatching { uriHandler.openUri(url) }
                .onFailure { scope.launch { snackbarHostState.showSnackbar(openFailed) } }
        },
    )
}

// ── Storage ──────────────────────────────────────────────────────────

@Composable
private fun CacheItem(cacheSizeBytes: Long, onClearCache: () -> Unit) {
    val haptics = rememberYoinHaptics()
    SettingsItem(
        icon = YoinSymbols.Storage,
        title = stringResource(R.string.settings_storage_cache),
        summary = formatBytes(cacheSizeBytes, LocalContext.current.resources),
        trailing = {
            TextButton(
                onClick = {
                    haptics.performReject()
                    onClearCache()
                },
                enabled = cacheSizeBytes > 0,
                modifier = Modifier.handPointer(enabled = cacheSizeBytes > 0),
            ) { Text(stringResource(R.string.settings_storage_clear)) }
        },
    )
}

// ── Account switch blocking overlay ──────────────────────────────────

@Composable
internal fun ProfileSwitchOverlay(
    switchingState: ProfileManager.SwitchState,
    activeName: String?,
    onDismissError: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // Drawn as it last was while it leaves: a switch that is done is Idle at once, and its account no longer named.
    val held = remember { arrayOf(ProfileSwitchShown(switchingState, activeName)) }
    if (switchingState !is ProfileManager.SwitchState.Idle) held[0] = ProfileSwitchShown(switchingState, activeName)
    val visible = switchingState !is ProfileManager.SwitchState.Idle
    // Paced: it comes in as the switch begins, on frames the outgoing
    // session's teardown keeps busy, where it would otherwise pop in.
    val alpha by animateFloatAsPacedState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = YoinMotion.defaultEffectsSpec(),
    )
    if (alpha <= 0f) return

    Box(
        modifier = modifier
            .fillMaxSize()
            .alpha(alpha)
            .leaving(!visible),
        contentAlignment = Alignment.Center,
    ) {
        Surface(color = Color.Black.copy(alpha = 0.42f), modifier = Modifier.fillMaxSize()) {}
        Surface(
            shape = YoinShapeTokens.ExtraLarge,
            color = MaterialTheme.colorScheme.surfaceContainerHighest,
            tonalElevation = 6.dp,
            shadowElevation = 12.dp,
            modifier = Modifier.width(280.dp),
        ) {
            val reduced = LocalMotionProfile.current == MotionProfile.AdaptiveReduced
            AnimatedContent(
                targetState = held[0],
                contentKey = { it.state::class },
                transitionSpec = { YoinMotion.stateSwap(heightAtOnce = reduced) },
                label = "profileSwitch",
            ) { shown ->
                Column(
                    modifier = Modifier
                        .leaving(transition.targetState == EnterExitState.PostExit)
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    when (val state = shown.state) {
                        is ProfileManager.SwitchState.Switching -> {
                            YoinLoadingIndicator(size = 36.dp)
                            Text(
                                text = stringResource(R.string.settings_switch_title),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = stageLabel(state.stage, shown.activeName),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        is ProfileManager.SwitchState.Error -> {
                            Icon(
                                imageVector = YoinSymbols.ErrorFilled,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(36.dp),
                            )
                            Text(
                                text = stringResource(R.string.settings_switch_failed),
                                style = MaterialTheme.typography.titleMedium,
                            )
                            Text(
                                text = state.cause?.toUserMessageText()?.asString() ?: state.message,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            YoinButton(onClick = onDismissError, modifier = Modifier.handPointer()) { Text(stringResource(R.string.settings_switch_ok)) }
                        }
                        ProfileManager.SwitchState.Idle -> Unit
                    }
                }
            }
        }
    }
}

/** What the switch card shows: the switch, and the name of the account it goes to. */
private data class ProfileSwitchShown(val state: ProfileManager.SwitchState, val activeName: String?)

@Composable
private fun stageLabel(stage: ProfileManager.SwitchState.Stage, activeName: String?): String {
    val name = activeName.orEmpty()
    return when (stage) {
        ProfileManager.SwitchState.Stage.Preparing -> stringResource(R.string.settings_switch_preparing)
        ProfileManager.SwitchState.Stage.Connecting ->
            if (name.isBlank()) {
                stringResource(R.string.settings_switch_connecting_unnamed)
            } else {
                stringResource(R.string.settings_switch_connecting, name)
            }
    }
}

// ── Remove account confirmation ──────────────────────────────────────

@Composable
private fun DeleteProfileDialog(
    displayName: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val haptics = rememberYoinHaptics()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.settings_remove_title)) },
        text = { Text(stringResource(R.string.settings_remove_body, displayName)) },
        confirmButton = {
            TextButton(
                onClick = {
                    haptics.performReject()
                    onConfirm()
                },
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                modifier = Modifier.handPointer(),
            ) { Text(stringResource(R.string.settings_remove_confirm)) }
        },
        dismissButton = { TextButton(onClick = onDismiss, modifier = Modifier.handPointer()) { Text(stringResource(R.string.settings_remove_cancel)) } },
    )
}

internal fun formatBytes(bytes: Long, resources: android.content.res.Resources): String = when {
    bytes <= 0L -> resources.getString(R.string.settings_cache_empty)
    bytes < 1_024L -> resources.getString(R.string.settings_cache_bytes, bytes)
    bytes < 1_048_576L -> resources.getString(R.string.settings_cache_kb, bytes / 1_024.0)
    bytes < 1_073_741_824L -> resources.getString(R.string.settings_cache_mb, bytes / 1_048_576.0)
    else -> resources.getString(R.string.settings_cache_gb, bytes / 1_073_741_824.0)
}

/** An account card's [ProfileCard.unavailableReason] in the app's language (Settings' pill, Home's switcher rows). */
@Composable
internal fun accountIssueLabel(reason: String): String = when (reason) {
    "No Client ID" -> stringResource(R.string.settings_spotify_no_client_id)
    "Install Spotify" -> stringResource(R.string.settings_spotify_install)
    "Premium required" -> stringResource(R.string.settings_spotify_premium_required)
    "Reconnect" -> stringResource(R.string.settings_account_reconnect)
    "Restore sign-in" -> stringResource(R.string.settings_spotify_restore_sign_in)
    "Sign in to Spotify app" -> stringResource(R.string.settings_spotify_app_sign_in)
    "Credentials missing" -> stringResource(R.string.settings_account_credentials_missing)
    else -> reason
}


// ── Previews ─────────────────────────────────────────────────────────

private val previewCards = listOf(
    ProfileCard(
        id = "a",
        displayName = "demo @ demo.navidrome.org",
        subtitle = "demo.navidrome.org",
        provider = ProviderKind.SUBSONIC,
        isActive = true,
        title = "demo",
        avatarShape = 0,
    ),
    ProfileCard(
        id = "b",
        displayName = "Chen",
        subtitle = null,
        provider = ProviderKind.SPOTIFY,
        isActive = false,
        unavailableReason = "Reconnect",
        requiresReconnect = true,
        avatarShape = 1,
    ),
    ProfileCard(
        id = "c",
        displayName = "Apple Music",
        subtitle = null,
        provider = ProviderKind.APPLE_MUSIC,
        isActive = false,
        avatarShape = 2,
    ),
)

@Composable
private fun SettingsPreviewHost(uiState: SettingsUiState) {
    YoinTheme {
        SettingsContent(
            uiState = uiState,
            switchingState = ProfileManager.SwitchState.Idle,
            providerPickerVisible = false,
            deleteConfirmState = DeleteConfirmState.Hidden,
            onBackClick = {},
            onSwitchToProfile = {},
            onOpenService = {},
            onRequestDeleteProfile = {},
            onShowProviderPicker = {},
            onHideProviderPicker = {},
            onDismissSwitchError = {},
            onDismissDeleteConfirm = {},
            onConfirmDeleteProfile = {},
            onClearCache = {},
        )
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF1C1B1F)
@Composable
fun SettingsContentPreview() {
    SettingsPreviewHost(
        SettingsUiState.Content(
            profileCards = previewCards,
            activeProfileId = "a",
            canAddProfile = true,
            cacheSizeBytes = 52_428_800L,
            geminiTargetLanguage = GeminiConfig.DEFAULT_TARGET_LANGUAGE,
        ),
    )
}

@Preview(showBackground = true, backgroundColor = 0xFF1C1B1F)
@Composable
fun SettingsContentEmptyPreview() {
    SettingsPreviewHost(
        SettingsUiState.Content(profileCards = emptyList(), activeProfileId = null, canAddProfile = true),
    )
}

@Preview(showBackground = true, backgroundColor = 0xFF1C1B1F)
@Composable
fun SettingsContentLoadingPreview() {
    SettingsPreviewHost(SettingsUiState.Loading)
}
