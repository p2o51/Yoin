package com.gpo.yoin.ui.settings.service

import com.gpo.yoin.ui.component.YoinButton
import com.gpo.yoin.ui.component.handPointer
import com.gpo.yoin.ui.component.seamDissolve
import com.gpo.yoin.ui.component.seamDissolveViewport
import com.gpo.yoin.ui.component.seamFade
import com.gpo.yoin.ui.component.SeamTop
import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.expandVertically
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.data.source.spotify.SpotifyAuthConfig
import com.gpo.yoin.data.source.spotify.SpotifyOAuthContract
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.common.UiText
import com.gpo.yoin.ui.common.asString
import com.gpo.yoin.ui.component.ExpressiveTextField
import com.gpo.yoin.ui.component.MetaGroup
import com.gpo.yoin.ui.component.MetaLine
import com.gpo.yoin.ui.component.YoinLoadingIndicator
import com.gpo.yoin.ui.component.YoinSnackbarHost
import com.gpo.yoin.ui.experience.LocalYoinWindowInfo
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.landing.CopyRow
import com.gpo.yoin.ui.landing.guide.ConnectGuide
import com.gpo.yoin.ui.settings.AccountAvatar
import com.gpo.yoin.ui.settings.ProfileServiceSettings
import com.gpo.yoin.ui.settings.SecretTextField
import com.gpo.yoin.ui.settings.ServiceIdentity
import com.gpo.yoin.ui.settings.SettingsBackButton
import com.gpo.yoin.ui.settings.SettingsExpandableItem
import com.gpo.yoin.ui.settings.SettingsGroup
import com.gpo.yoin.ui.settings.SettingsGroupLabel
import com.gpo.yoin.ui.settings.SettingsItem
import com.gpo.yoin.ui.settings.SettingsPageBackground
import com.gpo.yoin.ui.settings.applemusic.AppleMusicNameRegionGroup
import com.gpo.yoin.ui.settings.applemusic.AppleMusicValidationSection
import com.gpo.yoin.ui.settings.monogramOf
import com.gpo.yoin.ui.settings.provider
import com.gpo.yoin.ui.settings.serviceIdentity
import com.gpo.yoin.ui.settings.serviceLineGroups
import com.gpo.yoin.ui.settings.settingsSurfaces
import com.gpo.yoin.ui.settings.tone
import com.gpo.yoin.ui.theme.ProvideYoinMotionRole
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import com.gpo.yoin.ui.theme.YoinShapeTokens
import com.gpo.yoin.ui.theme.YoinTheme
import kotlinx.coroutines.launch

@Composable
fun ServiceSetupScreen(
    viewModel: ServiceSetupViewModel,
    focusClientId: Boolean,
    onBackClick: () -> Unit,
    onDone: (activateProfileId: String?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val spotifyOAuthLauncher = rememberLauncherForActivityResult(SpotifyOAuthContract()) {
        viewModel.commitSpotifyOAuth(it)
    }
    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is ServiceSetupEvent.LaunchSpotifyOAuth -> spotifyOAuthLauncher.launch(event.targetProfileId)
                is ServiceSetupEvent.ShowError ->
                    scope.launch { snackbarHostState.showSnackbar(event.message.asString(context)) }
                is ServiceSetupEvent.Done -> onDone(event.activateProfileId)
                is ServiceSetupEvent.OpenPlexPage -> if (!context.openPlexPage(event.url)) {
                    viewModel.cancelPlexSignIn()
                    val message = UiText.Res(R.string.settings_plex_no_browser)
                    scope.launch { snackbarHostState.showSnackbar(message.asString(context)) }
                }
                ServiceSetupEvent.PlexPageDone -> (context as? Activity)?.returnFromPlexPage()
            }
        }
    }
    ServiceSetupContent(
        state = uiState,
        snackbarHostState = snackbarHostState,
        focusClientId = focusClientId,
        onBackClick = onBackClick,
        onTestSubsonic = viewModel::testSubsonicConnection,
        onSaveSubsonic = viewModel::saveSubsonicProfile,
        onSubsonicAddressChange = viewModel::onSubsonicAddressChanged,
        onSaveSpotifyClientId = viewModel::saveSpotifyClientId,
        onConnectSpotify = viewModel::connectSpotify,
        plexActions = remember(viewModel) { viewModel.plexActions() },
        appleMusicContent = { AppleMusicValidationSection(profileId = viewModel.profileId, onSaved = { onDone(it) }) },
        appleMusicAccountContent = { AppleMusicNameRegionGroup(profileId = viewModel.profileId) },
        accountSettingsContent = {
            ProfileServiceSettings(providerKey = uiState.service.provider.key, profileId = viewModel.profileId)
        },
        modifier = modifier,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ServiceSetupContent(
    state: ServiceSetupUiState,
    onBackClick: () -> Unit,
    modifier: Modifier = Modifier,
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
    focusClientId: Boolean = false,
    onTestSubsonic: (String, String, String) -> Unit = { _, _, _ -> },
    onSaveSubsonic: (String, String, String) -> Unit = { _, _, _ -> },
    onSubsonicAddressChange: () -> Unit = {},
    onSaveSpotifyClientId: (String) -> Unit = {},
    onConnectSpotify: () -> Unit = {},
    plexActions: PlexSignInActions = PlexSignInActions(),
    appleMusicContent: @Composable () -> Unit = {},
    // The Apple Music account's own settings, under its connection: only for an account that exists.
    appleMusicAccountContent: @Composable () -> Unit = {},
    // The service's playback / storage settings, at the bottom of an existing account's page.
    accountSettingsContent: @Composable () -> Unit = {},
) {
    val intro = state.service.intro
    val identity = state.service.provider.serviceIdentity
    val haptics = rememberYoinHaptics()
    val introName = stringResource(intro.nameRes)
    val serviceName = stringResource(identity.nameRes)
    val heroTitle = if (state.isManaging) {
        state.account?.title ?: state.existingProfileName ?: introName
    } else {
        introName
    }
    val managingLine = if (state.isManaging) {
        serviceLineGroups(serviceName, heroTitle, state.account?.detail)
    } else {
        null
    }
    val heroTagline = if (state.isManaging) null else stringResource(intro.taglineRes)
    // Hero title → app-bar title handoff. Positions land in plain float state
    // and are read only inside the bar title's graphicsLayer, so scrolling
    // redraws one layer and never recomposes the page.
    val viewportTop = remember { mutableFloatStateOf(0f) }
    val scroll = rememberScrollState()
    val sideScroll = rememberScrollState()
    val heroTitleTop = remember { mutableFloatStateOf(Float.NaN) }
    val heroTitleHeight = remember { mutableFloatStateOf(1f) }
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
                                text = heroTitle,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.graphicsLayer {
                                    // 0 while the hero title is in view, 1 once it has
                                    // fully slid under the bar; tracks the scroll 1:1.
                                    val top = heroTitleTop.floatValue
                                    val progress = if (top.isNaN()) {
                                        0f
                                    } else {
                                        ((viewportTop.floatValue - top) / heroTitleHeight.floatValue)
                                            .coerceIn(0f, 1f)
                                    }
                                    alpha = progress
                                    translationY = (1f - progress) * size.height * 0.5f
                                },
                            )
                        },
                        navigationIcon = { SettingsBackButton(onClick = onBackClick) },
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = Color.Transparent,
                            navigationIconContentColor = MaterialTheme.colorScheme.onSurface,
                        ),
                    )
                },
                snackbarHost = { YoinSnackbarHost(snackbarHostState) },
            ) { innerPadding ->
                val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
                val connectGroup: @Composable () -> Unit = {
                    when (state.service) {
                        SetupService.Subsonic -> SubsonicConnectGroup(
                            state = state,
                            onTest = onTestSubsonic,
                            onSave = onSaveSubsonic,
                            onAddressChange = onSubsonicAddressChange,
                        )
                        SetupService.Plex -> PlexConnectGroup(state, plexActions)
                        SetupService.Spotify -> SpotifyConnectGroup(
                            state = state,
                            focusClientId = focusClientId,
                            onSaveClientId = onSaveSpotifyClientId,
                            onConnect = onConnectSpotify,
                        )
                        SetupService.AppleMusic -> {
                            SettingsGroup(
                                title = stringResource(R.string.settings_setup_section_account),
                            ) {
                                item { appleMusicContent() }
                            }
                            if (state.isManaging) appleMusicAccountContent()
                        }
                    }
                }
                if (LocalYoinWindowInfo.current.isCompactHeight) {
                    // Landscape handset (SetupLandscape, 断点交接 §7): the left
                    // column stays put — back, hero, what you'll need — so the
                    // keyboard never scrolls the service away; the right column
                    // scrolls with the form FIRST and "What you get" after it.
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                            .windowInsetsPadding(
                                WindowInsets.displayCutout
                                    .union(WindowInsets.navigationBars)
                                    .only(WindowInsetsSides.Horizontal),
                            )
                            .imePadding(),
                        horizontalArrangement = Arrangement.spacedBy(32.dp),
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(0.42f)
                                .fillMaxHeight()
                                .padding(start = 16.dp, top = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(20.dp),
                        ) {
                            ServiceHero(
                                intro = intro,
                                identity = identity,
                                account = state.account.takeIf { state.isManaging },
                                title = heroTitle,
                                tagline = heroTagline,
                                serviceLine = managingLine,
                                compactTitle = true,
                            )
                            if (!state.isManaging) {
                                RequirementsGroup(intro.requirements)
                            }
                        }
                        Column(
                            modifier = Modifier
                                .weight(0.58f)
                                .fillMaxHeight()
                                .seamDissolveViewport(top = SeamTop.Chrome) { sideScroll.value.toFloat() }
                                .verticalScroll(sideScroll)
                                .padding(end = 16.dp, top = 4.dp, bottom = 24.dp + navBottom),
                            verticalArrangement = Arrangement.spacedBy(28.dp),
                        ) {
                            connectGroup()
                            if (state.isManaging) {
                                accountSettingsContent()
                            } else {
                                HighlightsGroup(intro)
                            }
                        }
                    }
                    return@Scaffold
                }
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .imePadding()
                        .padding(innerPadding)
                        .onGloballyPositioned { viewportTop.floatValue = it.positionInWindow().y }
                        // Rows break up and text fades under the bar, as on Settings itself.
                        .seamDissolveViewport(top = SeamTop.Chrome) { scroll.value.toFloat() }
                        .verticalScroll(scroll)
                        .padding(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 24.dp + navBottom),
                    verticalArrangement = Arrangement.spacedBy(28.dp),
                ) {
                    ServiceHero(
                        intro = intro,
                        identity = identity,
                        account = state.account.takeIf { state.isManaging },
                        title = heroTitle,
                        tagline = heroTagline,
                        serviceLine = managingLine,
                        compactTitle = state.isManaging,
                        titleModifier = Modifier.onGloballyPositioned {
                            heroTitleTop.floatValue = it.positionInWindow().y
                            heroTitleHeight.floatValue = it.size.height.toFloat().coerceAtLeast(1f)
                        },
                    )
                    // Adding: pitch first, then connect. Managing: the user
                    // already knows the service — go straight to the controls.
                    if (!state.isManaging) {
                        HighlightsGroup(intro)
                        RequirementsGroup(intro.requirements)
                    }
                    connectGroup()
                    if (state.isManaging) accountSettingsContent()
                }
            }
        }
    }
}

// ── Hero ──────────────────────────────────────────────────────────────

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ServiceHero(
    intro: ServiceIntro,
    identity: ServiceIdentity,
    account: AccountFace?,
    title: String,
    tagline: String?,
    serviceLine: List<MetaGroup>? = null,
    compactTitle: Boolean = false,
    titleModifier: Modifier = Modifier,
) {
    val tone = identity.hue.tone()
    // One-shot entrance: the mark blooms in on the spatial spring while the
    // page itself rides the native Activity open. Saveable so rotation and
    // process restore don't replay it.
    var played by rememberSaveable { mutableStateOf(false) }
    val bloom = remember { Animatable(if (played) 1f else 0.6f) }
    val bloomSpec = YoinMotion.slowSpatialSpring<Float>()
    LaunchedEffect(Unit) {
        played = true
        bloom.animateTo(1f, bloomSpec)
    }
    // On the 24dp line the back button and the group labels share.
    Column(
        modifier = Modifier.padding(horizontal = 8.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        val bloomModifier = Modifier.graphicsLayer {
            scaleX = bloom.value
            scaleY = bloom.value
            rotationZ = (1f - bloom.value) * -40f
        }
        if (account != null) {
            // Managing: the account's own avatar — same shape, letter and
            // service badge as its card in Settings.
            AccountAvatar(
                monogram = monogramOf(account.title, stringResource(identity.nameRes)),
                shapeIndex = account.avatarShape,
                photoUrl = account.photoUrl,
                identity = identity,
                ringColor = settingsSurfaces().page,
                size = 96.dp,
                modifier = bloomModifier.seamDissolve(),
            )
        } else {
            // Adding: the service's mark in the service's own colour.
            Surface(
                modifier = bloomModifier.size(96.dp).seamDissolve(),
                shape = MaterialShapes.Cookie9Sided.toShape(),
                color = tone.iconContainer,
                contentColor = tone.iconContent,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(identity.glyph, contentDescription = null, modifier = Modifier.size(44.dp))
                }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = titleModifier,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // Account names ("user @ host") run long; the service's
                // own name gets the display size, a managed account one step down.
                val titleStyle = if (compactTitle) {
                    MaterialTheme.typography.headlineLarge
                } else {
                    MaterialTheme.typography.displaySmall
                }
                Text(
                    text = title,
                    style = titleStyle,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .semantics { heading() }
                        .seamFade(titleStyle.fontSize),
                )
                intro.badgeRes?.let { badgeRes ->
                    Surface(
                        modifier = Modifier.seamDissolve(),
                        shape = YoinShapeTokens.Full,
                        color = MaterialTheme.colorScheme.tertiaryContainer,
                        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                    ) {
                        Text(
                            text = stringResource(badgeRes),
                            style = MaterialTheme.typography.labelLarge,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp).seamFade(),
                        )
                    }
                }
            }
            if (!serviceLine.isNullOrEmpty()) {
                MetaLine(
                    groups = serviceLine,
                    modifier = Modifier.seamFade(),
                    style = MaterialTheme.typography.bodyLarge,
                )
            } else if (tagline != null) {
                Text(
                    text = tagline,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.seamFade(),
                )
            }
        }
    }
}

// ── What you get / what you need ─────────────────────────────────────

@Composable
private fun HighlightsGroup(intro: ServiceIntro) {
    SettingsGroup(title = stringResource(R.string.settings_setup_section_what_you_get)) {
        intro.highlights.forEach { highlight ->
            item(key = highlight.titleRes) {
                SettingsItem(
                    icon = highlight.icon,
                    title = stringResource(highlight.titleRes),
                    summary = stringResource(highlight.bodyRes),
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RequirementsGroup(requirements: List<Int>) {
    if (requirements.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SettingsGroupLabel(title = stringResource(R.string.settings_setup_section_need))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            requirements.forEach { requirement ->
                Surface(
                    modifier = Modifier.seamDissolve(),
                    shape = YoinShapeTokens.Full,
                    color = settingsSurfaces().row,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                ) {
                    Row(
                        modifier = Modifier.padding(start = 10.dp, end = 14.dp, top = 8.dp, bottom = 8.dp).seamFade(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = YoinSymbols.Check,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(text = stringResource(requirement), style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
    }
}

// ── Subsonic ──────────────────────────────────────────────────────────

@Composable
private fun SubsonicConnectGroup(
    state: ServiceSetupUiState,
    onTest: (String, String, String) -> Unit,
    onSave: (String, String, String) -> Unit,
    onAddressChange: () -> Unit = {},
) {
    val form = state.subsonic
    var serverUrl by rememberSaveable { mutableStateOf(form.initialUrl) }
    var username by rememberSaveable { mutableStateOf(form.initialUsername) }
    var password by rememberSaveable { mutableStateOf(form.initialPassword) }
    // The stored values the fields were last filled from (a hash, saved with
    // them). An edit form takes them in once, as they arrive, whatever its
    // first frame said (a loaded empty form, or none); typing, a test and a
    // failed save leave them be — and so does a page brought back after its
    // process went, whose new page reads the same values again.
    var seededFrom by rememberSaveable { mutableStateOf<Int?>(null) }
    val stored = listOf(form.initialUrl, form.initialUsername, form.initialPassword).hashCode()
    LaunchedEffect(form.loaded, stored) {
        if (form.loaded && seededFrom != stored) {
            serverUrl = form.initialUrl
            username = form.initialUsername
            password = form.initialPassword
            seededFrom = stored
        }
    }
    val filled = serverUrl.isNotBlank() && username.isNotBlank() && password.isNotBlank()
    val canSubmit = filled && !form.isBusy && form.loaded && state.canAddProfile

    SettingsGroup(
        title = stringResource(
            if (state.isManaging) R.string.settings_setup_section_server else R.string.settings_setup_section_connect,
        ),
    ) {
        item {
            Column(
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                if (form.credentialsMissing) {
                    InlineNotice(stringResource(R.string.settings_setup_password_missing))
                }
                // What is wrong with the address sits right under it, and goes once the address changes.
                Column {
                    ExpressiveTextField(
                        value = serverUrl,
                        onValueChange = {
                            if (it != serverUrl) onAddressChange()
                            serverUrl = it
                        },
                        label = stringResource(R.string.settings_setup_address_label),
                        placeholder = stringResource(R.string.settings_setup_address_placeholder),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    SubsonicAddressError(form.addressError)
                }
                ExpressiveTextField(
                    value = username,
                    onValueChange = { username = it },
                    label = stringResource(R.string.settings_setup_username_label),
                    placeholder = stringResource(R.string.settings_setup_username_placeholder),
                    modifier = Modifier.fillMaxWidth(),
                )
                SecretTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = stringResource(R.string.settings_setup_password_label),
                    placeholder = stringResource(R.string.settings_setup_password_placeholder),
                    modifier = Modifier.fillMaxWidth(),
                )
                SubsonicStatusLine(form.status)
                if (!state.canAddProfile) {
                    InlineNotice(stringResource(R.string.settings_setup_limit_subsonic))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedButton(
                        onClick = { onTest(serverUrl, username, password) },
                        enabled = filled && !form.isBusy,
                        modifier = Modifier.weight(1f).handPointer(enabled = filled && !form.isBusy),
                    ) { Text(stringResource(R.string.settings_setup_test)) }
                    YoinButton(
                        onClick = { onSave(serverUrl, username, password) },
                        enabled = canSubmit,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("subsonic_connect")
                            .handPointer(enabled = canSubmit),
                    ) {
                        Text(
                            stringResource(
                                if (state.isManaging) R.string.settings_setup_save else R.string.settings_setup_connect,
                            ),
                        )
                    }
                }
            }
        }
    }
}

/** The address field's error: unfolds under the field on the spatial spring and folds away again. */
@Composable
private fun SubsonicAddressError(error: UiText?) {
    // Kept while it folds away, so the words don't vanish before the space does.
    var shown by remember { mutableStateOf(error) }
    if (error != null) shown = error
    AnimatedVisibility(
        visible = error != null,
        enter = expandVertically(YoinMotion.spatialSpring(), expandFrom = Alignment.Top) +
            YoinMotion.fadeIn(role = YoinMotionRole.Standard),
        exit = shrinkVertically(YoinMotion.spatialSpring(), shrinkTowards = Alignment.Top) +
            YoinMotion.fadeOut(role = YoinMotionRole.Standard),
    ) {
        shown?.let { message ->
            Box(Modifier.padding(start = 4.dp, top = 8.dp)) {
                StatusRow(YoinSymbols.Error, message.asString(), MaterialTheme.colorScheme.error)
            }
        }
    }
}

/** Only speaks when there's something to say; animates between states. */
@Composable
private fun SubsonicStatusLine(status: SubsonicStatus) {
    AnimatedContent(
        targetState = status,
        transitionSpec = {
            YoinMotion.fadeIn(role = YoinMotionRole.Standard) togetherWith
                YoinMotion.fadeOut(role = YoinMotionRole.Standard)
        },
        contentKey = { it::class },
        label = "subsonicStatus",
    ) { current ->
        val color by animateColorAsState(
            targetValue = when (current) {
                is SubsonicStatus.Failed -> MaterialTheme.colorScheme.error
                is SubsonicStatus.Reachable -> MaterialTheme.colorScheme.primary
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            },
            animationSpec = YoinMotion.effectsSpring(),
            label = "subsonicStatusColor",
        )
        when (current) {
            SubsonicStatus.Idle -> Spacer(Modifier.height(0.dp))
            SubsonicStatus.Testing, SubsonicStatus.Saving -> Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                YoinLoadingIndicator(size = 24.dp)
                Text(
                    text = stringResource(
                        if (current == SubsonicStatus.Testing) {
                            R.string.settings_setup_reaching
                        } else {
                            R.string.settings_setup_connecting
                        },
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = color,
                )
            }
            is SubsonicStatus.Reachable -> Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                StatusRow(
                    YoinSymbols.Check,
                    stringResource(R.string.settings_setup_reachable),
                    color,
                )
                // What the server calls itself ("Navidrome 0.64.2"), under the
                // status and on its text's line; a plain Subsonic server gives none.
                current.server?.let { server ->
                    Text(
                        text = server,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = StatusIconSize + StatusIconGap),
                    )
                }
            }
            is SubsonicStatus.Failed -> StatusRow(YoinSymbols.Error, current.message.asString(), color)
        }
    }
}

private val StatusIconSize = 20.dp
private val StatusIconGap = 8.dp

@Composable
internal fun StatusRow(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String, color: Color) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(StatusIconGap),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(StatusIconSize))
        Text(text = text, style = MaterialTheme.typography.bodyMedium, color = color)
    }
}

@Composable
internal fun InlineNotice(text: String) {
    Surface(
        shape = YoinShapeTokens.Large,
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
        )
    }
}

// ── Spotify ───────────────────────────────────────────────────────────

@Composable
private fun SpotifyConnectGroup(
    state: ServiceSetupUiState,
    focusClientId: Boolean,
    onSaveClientId: (String) -> Unit,
    onConnect: () -> Unit,
) {
    val spotify = state.spotify
    val hasClientId = spotify.clientId.isNotBlank()
    val haptics = rememberYoinHaptics()

    SettingsGroup(
        title = stringResource(
            if (state.isManaging) {
                R.string.settings_setup_section_account_spotify
            } else {
                R.string.settings_setup_section_connect_spotify
            },
        ),
    ) {
        item {
            Column(
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                val issue = spotify.accountIssue
                val message = when {
                    !hasClientId -> stringResource(R.string.settings_setup_spotify_need_client)
                    spotify.needsReconnect -> stringResource(R.string.settings_setup_spotify_reconnect_body)
                    issue != null -> issue.asString()
                    state.isManaging -> stringResource(R.string.settings_setup_spotify_connected)
                    else -> null
                }
                if (message != null) {
                    Text(
                        message,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (!state.canAddProfile) {
                    InlineNotice(stringResource(R.string.settings_setup_limit_spotify))
                }
                YoinButton(
                    onClick = {
                        haptics.performConfirm()
                        onConnect()
                    },
                    enabled = hasClientId && state.canAddProfile,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("spotify_connect")
                        .handPointer(enabled = hasClientId && state.canAddProfile),
                ) {
                    Text(
                        stringResource(
                            if (state.isManaging) {
                                R.string.settings_setup_spotify_sign_in_again
                            } else {
                                R.string.settings_setup_spotify_continue
                            },
                        ),
                    )
                }
            }
        }
    }

    SpotifyDeveloperGroup(
        clientId = spotify.clientId,
        usesBuildFallback = spotify.usesBuildFallback,
        focusClientId = focusClientId,
        onSaveClientId = onSaveClientId,
    )
}

/**
 * Client ID is a one-time developer chore, not the pitch — tucked into an
 * expandable row that opens by itself only when it's actually blocking.
 */
@Composable
private fun SpotifyDeveloperGroup(
    clientId: String,
    usesBuildFallback: Boolean,
    focusClientId: Boolean,
    onSaveClientId: (String) -> Unit,
) {
    var expanded by rememberSaveable { mutableStateOf(focusClientId || clientId.isBlank()) }
    var draft by rememberSaveable(clientId) { mutableStateOf(clientId) }
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(focusClientId) {
        if (focusClientId) runCatching { focusRequester.requestFocus() }
    }
    SettingsGroup(title = stringResource(R.string.settings_setup_developer)) {
        item {
            SettingsExpandableItem(
                icon = YoinSymbols.Code,
                title = stringResource(R.string.settings_setup_client_id),
                summary = when {
                    clientId.isBlank() -> stringResource(R.string.settings_setup_client_not_set)
                    usesBuildFallback -> stringResource(R.string.settings_setup_client_fallback)
                    else -> stringResource(R.string.settings_setup_client_set)
                },
                expanded = expanded,
                onExpandedChange = { expanded = it },
            ) {
                Text(
                    text = stringResource(R.string.settings_setup_client_help),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                // Each with its own Copy, as the first-run guide gives them (Gemini review
                // 2026-10-20: copying both off one selectable block was the hard part).
                CopyRow(SpotifyAuthConfig.REDIRECT_URI)
                CopyRow(SpotifyAuthConfig.APP_REMOTE_REDIRECT_URI)
                val context = LocalContext.current
                OutlinedButton(onClick = { ConnectGuide.openSpotify(context) }, modifier = Modifier.handPointer()) {
                    Text(stringResource(R.string.landing_spotify_open))
                }
                ExpressiveTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    label = stringResource(R.string.settings_setup_client_id_field),
                    placeholder = stringResource(R.string.settings_setup_client_placeholder),
                    modifier = Modifier
                        .testTag("spotify_client_id_field")
                        .fillMaxWidth()
                        .focusRequester(focusRequester),
                )
                YoinButton(
                    onClick = { onSaveClientId(draft) },
                    enabled = draft.isNotBlank() && draft.trim() != clientId,
                    modifier = Modifier.handPointer(enabled = draft.isNotBlank() && draft.trim() != clientId),
                ) { Text(stringResource(R.string.settings_setup_client_save)) }
            }
        }
    }
}

// ── Previews ─────────────────────────────────────────────────────────

@Preview(showBackground = true, backgroundColor = 0xFF1C1B1F, heightDp = 1400)
@Composable
private fun ServiceSetupSubsonicPreview() {
    YoinTheme {
        ServiceSetupContent(
            state = ServiceSetupUiState(service = SetupService.Subsonic, isManaging = false),
            onBackClick = {},
        )
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF1C1B1F, heightDp = 1400)
@Composable
private fun ServiceSetupSpotifyPreview() {
    YoinTheme {
        ServiceSetupContent(
            state = ServiceSetupUiState(service = SetupService.Spotify, isManaging = false),
            onBackClick = {},
        )
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF1C1B1F, heightDp = 900, name = "Subsonic account, tested")
@Composable
private fun ServiceSetupManageSubsonicPreview() {
    YoinTheme {
        ServiceSetupContent(
            state = ServiceSetupUiState(
                service = SetupService.Subsonic,
                isManaging = true,
                account = AccountFace(title = "qa", detail = "music.example.com"),
                subsonic = SubsonicFormState(
                    initialUrl = "https://music.example.com",
                    initialUsername = "qa",
                    initialPassword = "password",
                    status = SubsonicStatus.Reachable(server = "Navidrome 0.64.2"),
                ),
            ),
            onBackClick = {},
        )
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF1C1B1F)
@Composable
private fun ServiceSetupManageSpotifyPreview() {
    YoinTheme {
        ServiceSetupContent(
            state = ServiceSetupUiState(
                service = SetupService.Spotify,
                isManaging = true,
                existingProfileName = "Chen's Spotify",
                spotify = SpotifySetupState(clientId = "abc", needsReconnect = true),
            ),
            onBackClick = {},
        )
    }
}
