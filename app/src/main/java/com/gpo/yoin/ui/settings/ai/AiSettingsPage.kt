package com.gpo.yoin.ui.settings.ai

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateOffsetAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.toSize
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import com.gpo.yoin.R
import com.gpo.yoin.YoinApplication
import com.gpo.yoin.data.integration.chatgpt.ChatGptSignInActivity
import com.gpo.yoin.data.local.GeminiConfig
import com.gpo.yoin.data.remote.ai.AiApiFormat
import com.gpo.yoin.data.remote.ai.AiProvider
import com.gpo.yoin.data.remote.ai.AiProviderPrefs
import com.gpo.yoin.data.remote.ai.AiSearchService
import com.gpo.yoin.data.remote.ai.AiThinking
import com.gpo.yoin.data.remote.ai.AiTier
import com.gpo.yoin.data.remote.chatgpt.ChatGptPrefs
import com.gpo.yoin.data.remote.chatgpt.ChatGptState
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.ExpressiveTextField
import com.gpo.yoin.ui.component.YoinButton
import com.gpo.yoin.ui.component.YoinDropdownMenu
import com.gpo.yoin.ui.component.YoinDropdownMenuItem
import com.gpo.yoin.ui.component.endsSoftly
import com.gpo.yoin.ui.component.handPointer
import com.gpo.yoin.ui.component.keepInViewAboveKeyboard
import com.gpo.yoin.ui.component.leaving
import com.gpo.yoin.ui.component.measuresRoom
import com.gpo.yoin.ui.component.rememberOpeningRoom
import com.gpo.yoin.ui.component.seamDissolve
import com.gpo.yoin.ui.component.seamFade
import com.gpo.yoin.ui.component.toneGap
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.MotionProfile
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.settings.SecretTextField
import com.gpo.yoin.ui.settings.SettingsFeature
import com.gpo.yoin.ui.settings.SettingsFeatureActivity
import com.gpo.yoin.ui.settings.SettingsItem
import com.gpo.yoin.ui.settings.SettingsSegments
import com.gpo.yoin.ui.settings.answerLanguageName
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import com.gpo.yoin.ui.theme.YoinTheme

/**
 * Settings › Smart assist › Online AI (YOI-236): the service in use on top, leading to all of them; the tradeoff
 * chart with 「换个角度」, the tiers of a service that has two, the answer language and Try a song.
 */
@Composable
internal fun AiSettingsPageContent() {
    val viewModel = aiSettingsViewModel()
    val state by viewModel.state.collectAsState()
    AiSettingsPageBody(state = state, actions = viewModel, links = aiSettingsLinks())
    ChatGptWelcomeOnce(state, viewModel)
}

/** Settings › Online AI › AI services. */
@Composable
internal fun AiServicesPageContent() {
    val viewModel = aiSettingsViewModel()
    val state by viewModel.state.collectAsState()
    AiServicesPageBody(state = state, actions = viewModel, links = aiSettingsLinks())
}

/** One [service]'s page. */
@Composable
internal fun AiServicePageContent(service: AiProvider) {
    val viewModel = aiSettingsViewModel()
    val state by viewModel.state.collectAsState()
    AiServicePageBody(service = service, state = state, actions = viewModel, links = aiSettingsLinks())
    ChatGptWelcomeOnce(state, viewModel)
}

@Composable
private fun aiSettingsViewModel(): AiSettingsViewModel {
    val app = LocalContext.current.applicationContext as YoinApplication
    val viewModel: AiSettingsViewModel = viewModel(factory = AiSettingsViewModel.Factory(app.container))
    LifecycleStartEffect(viewModel) {
        viewModel.onVisible()
        onStopOrDispose { viewModel.onHidden() }
    }
    return viewModel
}

@Composable
private fun aiSettingsLinks(): AiSettingsLinks {
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    return remember(context, uriHandler) {
        val open = { feature: SettingsFeature ->
            context.startActivity(SettingsFeatureActivity.intent(context, feature))
        }
        AiSettingsLinks(
            openServices = { open(SettingsFeature.AiServices) },
            openService = { context.startActivity(SettingsFeatureActivity.serviceIntent(context, it)) },
            openTiers = { open(SettingsFeature.AiTiers) },
            openTry = { open(SettingsFeature.AiTry) },
            // No app to open a link with (no browser on the device) must not take the page down.
            openUrl = { url -> runCatching { uriHandler.openUri(url) } },
            signIn = { context.startActivity(ChatGptSignInActivity.intent(context, it)) },
        )
    }
}

@Composable
private fun ChatGptWelcomeOnce(state: AiSettingsState, actions: AiSettingsActions) {
    val account = state.prefs.chatGpt
    if (account.state == ChatGptState.SignedIn && !account.welcomed) {
        ChatGptWelcome(onDone = actions::dismissChatGptWelcome)
    }
}

/** From this width the services stand beside the page of one of them. */
private val TwoPaneMinWidth = 680.dp
private val ServiceListWidth = 300.dp

/** From this width the chart stands beside the open service instead of under it. */
private val ChartBesideMinWidth = 760.dp

/**
 * The page over plain state: what [AiSettingsPageContent] shows, and what the Tips demo and the preview show with
 * state of their own. The modifiers name the parts the demo touches.
 */
@Composable
internal fun AiSettingsPageBody(
    state: AiSettingsState,
    actions: AiSettingsActions,
    links: AiSettingsLinks,
    modifier: Modifier = Modifier,
    changeModifier: Modifier = Modifier,
    tierModifier: (AiTier) -> Modifier = { Modifier },
    tryModifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier = modifier) {
        if (maxWidth >= TwoPaneMinWidth) {
            AiSettingsPanes(state, actions, links, tryModifier)
        } else {
            AiSettingsColumn(state, actions, links, changeModifier, tierModifier, tryModifier)
        }
    }
}

@Composable
private fun AiSettingsColumn(
    state: AiSettingsState,
    actions: AiSettingsActions,
    links: AiSettingsLinks,
    changeModifier: Modifier,
    tierModifier: (AiTier) -> Modifier,
    tryModifier: Modifier,
) {
    val prefs = state.prefs
    Column {
        ServiceInUse(state, actions, links, changeModifier)
        Spacer(Modifier.height(20.dp))
        TradeoffChart(provider = prefs.provider, tier = prefs.activeTier, searchService = prefs.searchService)
        // The service changes on another page, but the demo changes it here: its tiers open and close.
        val room = rememberOpeningRoom()
        AnimatedVisibility(
            visible = prefs.provider.tiers.size > 1,
            modifier = Modifier.measuresRoom(room),
            enter = expandVertically(YoinMotion.spatialSpring(), expandFrom = Alignment.Top) +
                YoinMotion.fadeIn(role = YoinMotionRole.Standard),
            exit = shrinkVertically(YoinMotion.spatialSpring(), shrinkTowards = Alignment.Top) +
                YoinMotion.fadeOut(role = YoinMotionRole.Standard),
        ) {
            // The gap above folds away with the tiers.
            TierGroup(state, actions, links, Modifier.endsSoftly(room).padding(top = 20.dp), tierModifier)
        }
        Spacer(Modifier.height(20.dp))
        LanguageRow(language = state.targetLanguage, onPick = actions::setTargetLanguage)
        Spacer(Modifier.height(20.dp))
        TryButton(links.openTry, tryModifier)
    }
}

/** A tablet: every service on the left, on the right the page of the one tapped (at first the one in use). */
@Composable
private fun AiSettingsPanes(
    state: AiSettingsState,
    actions: AiSettingsActions,
    links: AiSettingsLinks,
    tryModifier: Modifier,
) {
    val prefs = state.prefs
    var open by rememberSaveable { mutableStateOf(prefs.provider) }
    Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
        Column(modifier = Modifier.width(ServiceListWidth), verticalArrangement = Arrangement.spacedBy(20.dp)) {
            SettingsSegments {
                aiServices(
                    services = AiProvider.entries,
                    state = state,
                    onUse = {
                        open = it
                        actions.setProvider(it)
                    },
                    onOpen = { open = it },
                    open = open,
                )
            }
            LanguageRow(language = state.targetLanguage, onPick = actions::setTargetLanguage)
            TryButton(links.openTry, tryModifier)
        }
        val reduced = LocalMotionProfile.current == MotionProfile.AdaptiveReduced
        AnimatedContent(
            targetState = open,
            transitionSpec = { YoinMotion.stateSwap(heightAtOnce = reduced) },
            label = "openAiService",
            modifier = Modifier.weight(1f),
        ) { service ->
            BoxWithConstraints(Modifier.leaving(service != open)) {
                val page = @Composable { modifier: Modifier ->
                    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        Text(
                            providerName(service),
                            style = MaterialTheme.typography.headlineSmall,
                            modifier = Modifier.padding(horizontal = 8.dp).seamFade().semantics { heading() },
                        )
                        AiServicePageBody(service, state, actions, links, besideList = true)
                    }
                }
                val chart = @Composable { modifier: Modifier ->
                    Box(modifier) {
                        TradeoffChart(
                            provider = service,
                            tier = prefs.copy(provider = service).activeTier,
                            searchService = prefs.searchService,
                        )
                    }
                }
                if (maxWidth >= ChartBesideMinWidth) {
                    Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                        page(Modifier.weight(1.18f))
                        chart(Modifier.weight(0.82f))
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
                        page(Modifier)
                        chart(Modifier)
                    }
                }
            }
        }
    }
}

@Composable
private fun TryButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val haptics = rememberYoinHaptics()
    YoinButton(
        onClick = {
            haptics.performClick()
            onClick()
        },
        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).then(modifier).seamDissolve().handPointer(),
    ) {
        Icon(YoinSymbols.PlayCircle, contentDescription = null, modifier = Modifier.size(20.dp).seamFade())
        Spacer(Modifier.width(8.dp))
        Text(stringResource(R.string.ai_try), modifier = Modifier.seamFade())
    }
}

@Composable
internal fun keyLink(provider: AiProvider): Pair<String, String> = when (provider) {
    AiProvider.Gemini -> stringResource(R.string.ai_get_key_gemini) to "https://aistudio.google.com/apikey"
    AiProvider.DeepSeek -> stringResource(R.string.ai_get_key_deepseek) to "https://platform.deepseek.com/api_keys"
    AiProvider.Qwen -> stringResource(R.string.ai_get_key_qwen) to "https://bailian.console.aliyun.com/?tab=model#/api-key"
    AiProvider.Custom, AiProvider.ChatGpt -> "" to ""
}

@Composable
internal fun providerName(provider: AiProvider): String = when (provider) {
    AiProvider.ChatGpt -> stringResource(R.string.ai_provider_chatgpt)
    AiProvider.Gemini -> stringResource(R.string.ai_provider_gemini)
    AiProvider.DeepSeek -> stringResource(R.string.ai_provider_deepseek)
    AiProvider.Qwen -> stringResource(R.string.ai_provider_qwen)
    AiProvider.Custom -> stringResource(R.string.ai_provider_custom)
}

@Composable
internal fun tierName(tier: AiTier): String = when (tier) {
    AiTier.Good -> stringResource(R.string.ai_tier_good)
    AiTier.Best -> stringResource(R.string.ai_tier_best)
}

@Composable
internal fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.padding(start = 4.dp).seamFade(),
    )
}

/** The word's colour on a choice filling or emptying: it turns half-way, never the colour of what is under it. */
@Composable
private fun onChoice(container: Color): Color {
    val scheme = MaterialTheme.colorScheme
    val filled = toneGap(container, scheme.primary) < toneGap(container, scheme.surfaceBright)
    return if (filled) scheme.onPrimary else scheme.onSurface
}

/** A choice that rounds into a pill and fills when picked (the services, formats, thinking, models). */
@Composable
internal fun ChoiceChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    rest: Int = 14,
    height: Int = 44,
    // A chip of a set width (a weighted row) keeps only a thin edge: its word is centred, and a
    // 360dp phone leaves 「DeepSeek」 no room for more.
    horizontalPadding: Int = 12,
) {
    val scheme = MaterialTheme.colorScheme
    val corner by animateDpAsState(
        if (selected) (height / 2).dp else rest.dp,
        YoinMotion.fastSpatialSpec(role = YoinMotionRole.Standard),
        label = "choiceCorner",
    )
    val container by animateColorAsState(
        if (selected) scheme.primary else scheme.surfaceBright,
        YoinMotion.fastEffectsSpec(),
        label = "choiceColor",
    )
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(corner),
        color = container,
        contentColor = onChoice(container),
        modifier = modifier
            .heightIn(min = height.dp)
            .seamDissolve()
            .semantics { this.selected = selected; role = Role.RadioButton }
            .handPointer(),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.heightIn(min = height.dp).padding(horizontal = horizontalPadding.dp),
        ) {
            Text(text, style = MaterialTheme.typography.labelLarge, maxLines = 1, modifier = Modifier.seamFade())
        }
    }
}

/** 「好」/「最佳」: just the word; filled when picked, never outlined (owner 2026-11-12). */
@Composable
internal fun TierCard(tier: AiTier, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val corner by animateDpAsState(
        if (selected) 32.dp else 22.dp,
        YoinMotion.defaultSpatialSpec(role = YoinMotionRole.Standard),
        label = "tierCorner",
    )
    val container by animateColorAsState(
        if (selected) scheme.primary else scheme.surfaceBright,
        YoinMotion.fastEffectsSpec(),
        label = "tierColor",
    )
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(corner),
        color = container,
        contentColor = onChoice(container),
        modifier = modifier
            .heightIn(min = 84.dp)
            .seamDissolve()
            .semantics { this.selected = selected; role = Role.RadioButton }
            .handPointer(),
    ) {
        Box(
            contentAlignment = Alignment.CenterStart,
            modifier = Modifier.heightIn(min = 84.dp).padding(horizontal = 18.dp),
        ) {
            val style = MaterialTheme.typography.headlineMedium
            Text(tierName(tier), style = style, fontWeight = FontWeight.Bold, modifier = Modifier.seamFade(style.fontSize))
        }
    }
}

private fun providerColor(provider: AiProvider, dark: Boolean): Color = when (provider) {
    // No dot yet: ChatGPT hasn't been run on the 500 songs.
    AiProvider.ChatGpt -> Color.Unspecified
    AiProvider.Gemini -> if (dark) Color(0xFF7FA9FF) else Color(0xFF2F6FE4)
    AiProvider.DeepSeek -> if (dark) Color(0xFF5FD3AC) else Color(0xFF1F9A74)
    AiProvider.Qwen -> if (dark) Color(0xFFF2A463) else Color(0xFFC4661B)
    AiProvider.Custom -> if (dark) Color(0xFFFF8FCF) else Color(0xFFC2338A)
}

/**
 * Custom's search services on the chart, made the way [providerColor] is: a pair per theme.
 * DeepSeek keeps its service colour; No search, the baseline, is the scheme's outline.
 */
private fun searchServiceColor(service: AiSearchService, dark: Boolean, outline: Color): Color = when (service) {
    AiSearchService.DeepSeek -> providerColor(AiProvider.DeepSeek, dark)
    AiSearchService.Exa -> if (dark) Color(0xFFB9A3FF) else Color(0xFF6A4CD6)
    AiSearchService.Tavily -> providerColor(AiProvider.Gemini, dark)
    AiSearchService.Brave -> providerColor(AiProvider.Qwen, dark)
    AiSearchService.Doubao -> providerColor(AiProvider.Custom, dark)
    AiSearchService.None -> outline
}

/** One dot of the chart, from either set. [label] is empty for a dot that goes unnamed. */
private class ChartDot(
    val point: AiChartPoint,
    val set: AiChartSet,
    val color: Color,
    val label: String,
    /** Picked: the tier in use (its service's), or Custom's search service. */
    val chosen: Boolean,
    /** Drawn at full strength and named (a search dot only once chosen); another service's tiers are faded. */
    val mine: Boolean,
    /** [mine] shows its name; not while ChatGPT, which has no dot, puts every service's forward as its equals. */
    val named: Boolean,
    val bold: Boolean,
)

/** The dot the chart highlights: the tier in use, or with Custom the search service picked. */
internal fun chosenChartPoint(provider: AiProvider, tier: AiTier, searchService: AiSearchService): AiChartPoint? =
    when (AiChartSet.forProvider(provider)) {
        AiChartSet.Tiers -> AiTierBenchmark.point(provider, tier)
        AiChartSet.Search -> AiSearchBenchmark.point(searchService)
    }

/**
 * Every tier as a dot, or with Custom every search service Custom can use (DeepSeek writing with
 * each). It opens on cost against the overall score (accuracy and speed together); the button
 * beside the legend steps through [AiChartViews], the other three being two of speed / cost /
 * accuracy, and the dots spring to their new places. Each set has its own axis ranges
 * ([AiChartSet.range]); going to or from Custom cross-fades the two sets. The chosen dot grows
 * and haloes on a spring, so picking another tier or search moves the highlight. A dot whose
 * numbers are estimates says so in its name.
 */
@Composable
private fun TradeoffChart(provider: AiProvider, tier: AiTier, searchService: AiSearchService) {
    val scheme = MaterialTheme.colorScheme
    val dark = scheme.surface.luminance() < 0.5f
    val haptics = rememberYoinHaptics()
    // It opens on cost, but ChatGPT's plan has no price per song to weigh: there it opens on speed and accuracy.
    val withPlan = provider == AiProvider.ChatGpt
    var view by rememberSaveable(withPlan) { mutableIntStateOf(if (withPlan) 1 else 0) }
    var turns by rememberSaveable { mutableIntStateOf(0) }
    val (xAxis, yAxis) = AiChartViews[view % AiChartViews.size]
    val set = AiChartSet.forProvider(provider)
    // The chart's springs are read as it is drawn: a dot on its way redraws the chart, nothing is measured again.
    val searchShown by animateFloatAsState(
        if (set == AiChartSet.Search) 1f else 0f,
        YoinMotion.defaultEffectsSpec(),
        label = "searchSetShown",
    )
    val chosen = chosenChartPoint(provider, tier, searchService)
    val tierDots = AiTierBenchmark.points.map { point ->
        ChartDot(
            point = point,
            set = AiChartSet.Tiers,
            color = providerColor(point.provider, dark),
            // A service with one tier has no tier to name: its dot goes without. An estimated
            // tier's name carries the mark the tier page puts on an estimated cost.
            label = when {
                point.provider.tiers.size <= 1 -> ""
                point.estimated -> stringResource(R.string.ai_tier_estimated, tierName(point.tier))
                else -> tierName(point.tier)
            },
            chosen = point == chosen,
            mine = withPlan || point.provider == provider,
            named = !withPlan,
            bold = point.tier == tier,
        )
    }
    val searchDots = AiSearchBenchmark.points.map { point ->
        val name = searchServiceName(point.service)
        ChartDot(
            point = point,
            set = AiChartSet.Search,
            color = searchServiceColor(point.service, dark, scheme.outline),
            label = if (point.estimated) stringResource(R.string.ai_tier_estimated, name) else name,
            chosen = point == chosen,
            mine = true,
            named = true,
            bold = true,
        )
    }
    val dots = tierDots + searchDots
    val spring = YoinMotion.defaultSpatialSpec<Float>(role = YoinMotionRole.Standard)
    // Fixed order and count: one pair of springs per dot, each on its own set's ranges.
    val positions = dots.map { dot ->
        val x = animateFloatAsState(xAxis.fraction(dot.point, dot.set), spring, label = "dotX")
        val y = animateFloatAsState(yAxis.fraction(dot.point, dot.set), spring, label = "dotY")
        x to y
    }
    // 0 → 1 as a dot becomes the chosen one. Its size moves on the spatial spring; its halo
    // and a search dot's name fade on the effects spring.
    val emphasis = dots.map { dot ->
        animateFloatAsState(if (dot.chosen) 1f else 0f, spring, label = "dotChosen")
    }
    val chosenAlpha = dots.map { dot ->
        animateFloatAsState(
            if (dot.chosen) 1f else 0f,
            YoinMotion.defaultEffectsSpec(),
            label = "dotChosenAlpha",
        )
    }
    // A dot of the picked service comes forward; its name with it, in the second half, once the last names are gone.
    val mineShown = dots.map { dot ->
        animateFloatAsState(if (dot.mine) 1f else 0f, YoinMotion.defaultEffectsSpec(), label = "dotMine")
    }
    val nameShown = dots.map { dot ->
        animateFloatAsState(
            if (dot.mine && dot.named) 1f else 0f,
            YoinMotion.defaultEffectsSpec(),
            label = "dotName",
        )
    }
    val axisLabel = mapOf(
        AiAxis.Speed to stringResource(R.string.ai_axis_speed),
        AiAxis.Cost to stringResource(R.string.ai_axis_cost),
        AiAxis.Accuracy to stringResource(R.string.ai_axis_accuracy),
        AiAxis.Overall to stringResource(R.string.ai_axis_overall),
    )
    val measurer = rememberTextMeasurer()
    // From the type scale: a bare TextStyle has no font family, and the canvas would draw the
    // system font instead of the app's.
    val typography = MaterialTheme.typography
    val small = typography.labelSmall.copy(fontSize = 10.sp, color = scheme.onSurfaceVariant)
    val axisStyle = typography.labelMedium.copy(fontWeight = FontWeight.SemiBold, color = scheme.onSurface)
    val dotLabel = typography.labelMedium.copy(color = scheme.onSurface)
    val iconTurn by animateFloatAsState(turns * 180f, YoinMotion.defaultSpatialSpec(role = YoinMotionRole.Standard), label = "flipTurn")

    Column {
        // The plot is a graphic (its labels are drawn on the canvas): under the bar it breaks up whole.
        BoxWithConstraints(modifier = Modifier.fillMaxWidth().height(200.dp).seamDissolve()) {
            val density = LocalDensity.current
            val plot = density.chartPlot(Size(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat()))
            // The names are measured here, not while drawing: where each goes depends on its size.
            // Every name has a place worked out, so picking a service shows its names where they
            // belong rather than sliding them there.
            val labelLayouts = dots.map { dot ->
                dot.label.takeIf { it.isNotEmpty() }?.let {
                    measurer.measure(it, dotLabel.copy(fontWeight = if (dot.bold) FontWeight.Bold else FontWeight.Medium))
                }
            }
            val labelTargets = with(density) {
                val centres = dots.map { dot ->
                    Offset(
                        plot.left + xAxis.fraction(dot.point, dot.set) * plot.width,
                        plot.bottom - yAxis.fraction(dot.point, dot.set) * plot.height,
                    )
                }
                val targets = Array(dots.size) { Offset.Zero }
                AiChartSet.entries.forEach { chartSet ->
                    val inSet = dots.indices.filter { dots[it].set == chartSet }
                    val setCentres = inSet.map { centres[it] }
                    // A tier's names are placed with its service's other tier (both show); a search
                    // service's name shows alone, so each is placed on its own.
                    inSet.indices.filter { labelLayouts[inSet[it]] != null }
                        .groupBy { k ->
                            when (val point = dots[inSet[k]].point) {
                                is AiTierPoint -> point.provider.name
                                is AiSearchPoint -> point.service.name
                            }
                        }
                        .values
                        .forEach { group ->
                            val placed = AiChartLabels.place(
                                plot = plot,
                                dots = setCentres,
                                dotRadius = 9.5.dp.toPx(),
                                gap = 10.dp.toPx(),
                                labels = group.map { k -> k to labelLayouts[inSet[k]]!!.size.toSize() },
                            )
                            group.forEachIndexed { n, k -> targets[inSet[k]] = placed[n] }
                        }
                }
                targets
            }
            val labelSpring = YoinMotion.defaultSpatialSpec<Offset>(role = YoinMotionRole.Standard)
            val labelOffsets = dots.indices.map { i ->
                animateOffsetAsState(labelTargets[i], labelSpring, label = "labelAt")
            }
            Canvas(modifier = Modifier.fillMaxSize()) {
                val chart = chartPlot(size)
                val left = chart.left
                val right = chart.right
                val top = chart.top
                val bottom = chart.bottom
                val gridColor = scheme.outlineVariant
                for (i in 0..4) {
                    val gx = left + (right - left) * i / 4f
                    val gy = top + (bottom - top) * i / 4f
                    drawLine(gridColor, Offset(gx, top), Offset(gx, bottom), 1.dp.toPx())
                    drawLine(gridColor, Offset(left, gy), Offset(right, gy), 1.dp.toPx())
                }
                fun at(f: Offset) = Offset(left + f.x * (right - left), bottom - f.y * (bottom - top))
                val setAlpha = { chartSet: AiChartSet ->
                    if (chartSet == AiChartSet.Search) searchShown else 1f - searchShown
                }

                // Axis ends: worst at the origin, best at the far end. An end the two sets print
                // differently cross-fades with them.
                fun drawEnds(axis: AiAxis, worst: Boolean, anchor: Offset, alignEnd: Boolean) {
                    val tiers = axisValue(axis, AiChartSet.Tiers, worst)
                    val search = axisValue(axis, AiChartSet.Search, worst)
                    if (tiers == search) {
                        drawEnd(measurer, tiers, small, anchor, alignEnd)
                    } else {
                        drawEnd(measurer, tiers, small, anchor, alignEnd, alpha = setAlpha(AiChartSet.Tiers))
                        drawEnd(measurer, search, small, anchor, alignEnd, alpha = setAlpha(AiChartSet.Search))
                    }
                }
                drawEnds(xAxis, worst = true, Offset(left, bottom + 4.dp.toPx()), alignEnd = false)
                drawEnds(xAxis, worst = false, Offset(right, bottom + 4.dp.toPx()), alignEnd = true)
                drawEnds(yAxis, worst = true, Offset(left - 6.dp.toPx(), bottom - 12.dp.toPx()), alignEnd = true)
                drawEnds(yAxis, worst = false, Offset(left - 6.dp.toPx(), top), alignEnd = true)
                val xText = measurer.measure("${axisLabel.getValue(xAxis)} →", axisStyle)
                drawText(xText, topLeft = Offset((left + right - xText.size.width) / 2f, bottom + 16.dp.toPx()))
                val gutter = left - 6.dp.toPx()
                val yText = measurer.measure("↑${axisLabel.getValue(yAxis)}", axisStyle)
                if (yText.size.width <= gutter) {
                    drawText(yText, topLeft = Offset(gutter - yText.size.width, (top + bottom - yText.size.height) / 2f))
                } else {
                    // Too long to sit beside the plot (「More accurate」): it runs up the axis instead,
                    // written like the x label, so its arrow still points at the better end.
                    val along = measurer.measure("${axisLabel.getValue(yAxis)} →", axisStyle)
                    val centre = Offset(along.size.height / 2f, (top + bottom) / 2f)
                    val unturned = Offset(centre.x - along.size.width / 2f, centre.y - along.size.height / 2f)
                    rotate(degrees = -90f, pivot = centre) { drawText(along, topLeft = unturned) }
                }

                // Set by set; in each, the chosen dot last: two dots can overlap, and the chosen
                // one stays whole.
                val drawOrder = dots.indices.sortedWith(compareBy({ dots[it].set.ordinal }, { dots[it].chosen }))
                drawOrder.forEach { i ->
                    val dot = dots[i]
                    val shown = setAlpha(dot.set)
                    if (shown <= 0.001f) return@forEach
                    val e = emphasis[i].value
                    val glow = chosenAlpha[i].value.coerceIn(0f, 1f)
                    val mine = mineShown[i].value.coerceIn(0f, 1f)
                    val alpha = (0.3f + 0.7f * mine) * shown
                    val c = at(Offset(positions[i].first.value, positions[i].second.value))
                    if (glow > 0f) drawCircle(dot.color.copy(alpha = 0.18f * glow * shown), radius = 13.dp.toPx(), center = c)
                    drawCircle(scheme.surface.copy(alpha = shown), radius = (7.5f + 2f * e).dp.toPx(), center = c)
                    drawCircle(dot.color.copy(alpha = dot.color.alpha * alpha), radius = (5.5f + 2f * e).dp.toPx(), center = c)
                    val name = labelLayouts[i]
                    if (name != null) {
                        // A search dot's name shows only on the chosen one, fading in as it is picked.
                        val nameAlpha = if (dot.set == AiChartSet.Search) {
                            glow
                        } else {
                            (2f * nameShown[i].value - 1f).coerceIn(0f, 1f)
                        }
                        if (nameAlpha * shown > 0.001f) {
                            drawText(name, topLeft = c + labelOffsets[i].value, alpha = nameAlpha * shown)
                        }
                    }
                }
            }
        }
        BoxWithConstraints(modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) {
            val showText = maxWidth >= 360.dp
            Row(verticalAlignment = Alignment.CenterVertically) {
                val reduced = LocalMotionProfile.current == MotionProfile.AdaptiveReduced
                AnimatedContent(
                    targetState = set,
                    transitionSpec = { YoinMotion.stateSwap(heightAtOnce = reduced) },
                    label = "chartLegend",
                    modifier = Modifier.weight(1f).seamFade(),
                ) { shownSet ->
                    Legend(set = shownSet, dark = dark)
                }
                Surface(
                    onClick = {
                        haptics.performSegmentTick()
                        view = (view + 1) % AiChartViews.size
                        turns += 1
                    },
                    shape = CircleShape,
                    color = scheme.surfaceBright,
                    contentColor = scheme.onSurface,
                    modifier = Modifier.seamDissolve().handPointer(),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.height(36.dp).padding(horizontal = if (showText) 12.dp else 9.dp).seamFade(),
                    ) {
                        Icon(
                            YoinSymbols.Refresh,
                            contentDescription = if (showText) null else stringResource(R.string.ai_flip),
                            modifier = Modifier.size(18.dp).graphicsLayer { rotationZ = iconTurn },
                        )
                        if (showText) {
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.ai_flip), style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
        }
        val noteRoom = rememberOpeningRoom()
        AnimatedVisibility(
            visible = set == AiChartSet.Search,
            modifier = Modifier.measuresRoom(noteRoom),
            enter = expandVertically(YoinMotion.spatialSpring(), expandFrom = Alignment.Top) +
                YoinMotion.fadeIn(role = YoinMotionRole.Standard),
            exit = shrinkVertically(YoinMotion.spatialSpring(), shrinkTowards = Alignment.Top) +
                YoinMotion.fadeOut(role = YoinMotionRole.Standard),
        ) {
            Text(
                text = stringResource(R.string.ai_search_chart_note),
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
                // The gap above folds away with the note: a gap of the column's would go in one frame at the end.
                modifier = Modifier.endsSoftly(noteRoom).padding(start = 4.dp, top = 8.dp).seamFade(),
            )
        }
    }
}

/** The chart's plot in a canvas of [size]: room for the y values on the left and the x axis below. */
private fun Density.chartPlot(size: Size): Rect {
    // Large type needs the axis's name and its values side by side.
    val left = if (fontScale >= 1.5f) 80.dp else 52.dp
    return Rect(left.toPx(), top = 8.dp.toPx(), size.width - 8.dp.toPx(), size.height - 34.dp.toPx())
}

private fun DrawScope.drawEnd(
    measurer: androidx.compose.ui.text.TextMeasurer,
    text: String,
    style: TextStyle,
    anchor: Offset,
    alignEnd: Boolean,
    alpha: Float = 1f,
) {
    if (alpha <= 0.001f) return
    val layout = measurer.measure(text, style)
    drawText(layout, topLeft = Offset(if (alignEnd) anchor.x - layout.size.width else anchor.x, anchor.y), alpha = alpha)
}

/** The value printed at an axis end in [set]: [worst] is the origin side. */
internal fun axisValue(axis: AiAxis, set: AiChartSet, worst: Boolean): String {
    val atMin = axis.higherIsBetter == worst
    val range = set.range(axis)
    val v = if (atMin) range.start else range.endInclusive
    return when (axis) {
        AiAxis.Speed -> "${trimNumber(v)}s"
        AiAxis.Cost -> "$${trimNumber(v)}"
        AiAxis.Accuracy -> "${trimNumber(v)}%"
        AiAxis.Overall -> trimNumber(v)
    }
}

internal fun trimNumber(v: Float): String =
    if (v == v.toInt().toFloat()) v.toInt().toString() else "%.1f".format(java.util.Locale.ROOT, v)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Legend(set: AiChartSet, dark: Boolean, modifier: Modifier = Modifier) {
    val outline = MaterialTheme.colorScheme.outline
    val entries: List<Pair<String, Color>> = when (set) {
        AiChartSet.Tiers -> listOf(AiProvider.Gemini, AiProvider.DeepSeek, AiProvider.Qwen).map {
            providerName(it) to providerColor(it, dark)
        }
        AiChartSet.Search -> AiSearchBenchmark.points.map {
            searchServiceName(it.service) to searchServiceColor(it.service, dark, outline)
        }
    }
    FlowRow(modifier = modifier, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        entries.forEach { (name, color) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Canvas(Modifier.size(8.dp)) { drawCircle(color) }
                Spacer(Modifier.width(4.dp))
                Text(
                    name,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CustomSection(state: AiSettingsState, actions: AiSettingsActions, onOpenLink: (String) -> Unit) {
    val prefs = state.prefs
    val haptics = rememberYoinHaptics()
    // Drafts so a half-typed address or model isn't trimmed under the cursor.
    var baseUrl by rememberSaveable { mutableStateOf(prefs.customBaseUrl) }
    var model by rememberSaveable(prefs.customModel) { mutableStateOf(prefs.customModel) }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionLabel(stringResource(R.string.ai_custom_format))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            AiApiFormat.entries.forEach { format ->
                ChoiceChip(
                    text = stringResource(
                        if (format == AiApiFormat.OpenAi) R.string.ai_format_openai else R.string.ai_format_anthropic,
                    ),
                    selected = prefs.customFormat == format,
                    onClick = {
                        haptics.performSegmentTick()
                        actions.setCustomFormat(format)
                    },
                    modifier = Modifier.weight(1f),
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        ExpressiveTextField(
            value = baseUrl,
            onValueChange = {
                baseUrl = it
                actions.setCustomBaseUrl(it)
            },
            label = stringResource(R.string.ai_custom_url),
            placeholder = if (prefs.customFormat == AiApiFormat.OpenAi) "https://api.openai.com/v1" else "https://api.anthropic.com",
            modifier = Modifier.fillMaxWidth().keepInViewAboveKeyboard(),
        )
        SecretTextField(
            value = prefs.customKey,
            onValueChange = { actions.setKey(AiProvider.Custom, it) },
            label = stringResource(R.string.ai_key_label),
            placeholder = "sk-…",
            modifier = Modifier.fillMaxWidth().keepInViewAboveKeyboard(),
        )
        // The model field and the rows that come and go under it. They bring their own gaps, so a
        // row opening or closing moves what is below it the whole way, with no jump at either end.
        Column {
            ExpressiveTextField(
                value = model,
                onValueChange = {
                    model = it
                    actions.setCustomModel(it)
                },
                label = stringResource(R.string.ai_custom_model),
                placeholder = "",
                trailingContent = {
                    // The trailing slot sits inline with the ~24dp text row: pin it to that height and let
                    // the button overflow into the field's padding, as SecretTextField's eye does. A plain
                    // 40dp button would make this field taller than the address and the key above it.
                    Box(modifier = Modifier.height(24.dp), contentAlignment = Alignment.Center) {
                        TextButton(
                            onClick = {
                                haptics.performClick()
                                actions.pullModels()
                            },
                            enabled = !state.models.loading &&
                                prefs.customBaseUrl.isNotBlank() &&
                                prefs.customKey.isNotBlank(),
                            modifier = Modifier.requiredHeight(40.dp).handPointer(enabled = !state.models.loading &&
                                prefs.customBaseUrl.isNotBlank() &&
                                prefs.customKey.isNotBlank()),
                        ) { Text(stringResource(R.string.ai_custom_pull)) }
                    }
                },
                modifier = Modifier.fillMaxWidth().keepInViewAboveKeyboard(),
            )
            val chips = modelChips(state.models.ids, model)
            Column(modifier = Modifier.fillMaxWidth().animateContentSize(YoinMotion.spatialSpring())) {
                state.models.error?.let { error ->
                    Text(
                        stringResource(R.string.ai_models_error, error),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 8.dp).seamFade(),
                    )
                }
                if (chips.isNotEmpty()) {
                    FlowRow(
                        modifier = Modifier.padding(top = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        chips.forEach { id ->
                            ChoiceChip(
                                text = id,
                                selected = prefs.customModel == id,
                                onClick = {
                                    haptics.performSegmentTick()
                                    actions.setCustomModel(id)
                                },
                                height = 36,
                                rest = 12,
                            )
                        }
                    }
                }
            }
            // Thinking once there is a model to think with (owner 2026-11-12).
            AnimatedVisibility(
                visible = prefs.customModel.isNotBlank(),
                enter = expandVertically(YoinMotion.spatialSpring(), expandFrom = Alignment.Top) +
                    YoinMotion.fadeIn(role = YoinMotionRole.Standard),
                exit = shrinkVertically(YoinMotion.spatialSpring(), shrinkTowards = Alignment.Top) +
                    YoinMotion.fadeOut(role = YoinMotionRole.Standard),
            ) {
                Column(modifier = Modifier.padding(top = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionLabel(stringResource(R.string.ai_custom_thinking))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        AiThinking.entries.forEach { level ->
                            ChoiceChip(
                                text = stringResource(
                                    when (level) {
                                        AiThinking.Off -> R.string.ai_thinking_off
                                        AiThinking.Low -> R.string.ai_thinking_low
                                        AiThinking.Medium -> R.string.ai_thinking_medium
                                        AiThinking.High -> R.string.ai_thinking_high
                                    },
                                ),
                                selected = prefs.customThinking == level,
                                onClick = {
                                    haptics.performSegmentTick()
                                    actions.setCustomThinking(level)
                                },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        Column {
            // Six services: a value row and its menu, as the answer language is (a chip row no
            // longer fits a phone).
            SearchServiceRow(service = prefs.searchService, onPick = actions::setSearchService)
            val searchOn = prefs.searchService != AiSearchService.None
            // Keep the last service's field on screen while it folds away for 「不搜索」.
            var keyService by remember { mutableStateOf(prefs.searchService) }
            if (searchOn) keyService = prefs.searchService
            AnimatedVisibility(
                visible = searchOn,
                enter = expandVertically(YoinMotion.spatialSpring(), expandFrom = Alignment.Top) +
                    YoinMotion.fadeIn(role = YoinMotionRole.Standard),
                exit = shrinkVertically(YoinMotion.spatialSpring(), shrinkTowards = Alignment.Top) +
                    YoinMotion.fadeOut(role = YoinMotionRole.Standard),
            ) {
                Column(modifier = Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val name = searchServiceName(keyService)
                    // One field per service: its own key, and a key shown in the clear for one
                    // service is masked again for the next.
                    key(keyService) {
                        SecretTextField(
                            value = prefs.searchKeyFor(keyService),
                            onValueChange = { actions.setSearchKey(keyService, it) },
                            label = stringResource(R.string.ai_search_key, name),
                            placeholder = "",
                            modifier = Modifier.fillMaxWidth().keepInViewAboveKeyboard(),
                        )
                    }
                    TextButton(onClick = { onOpenLink(searchKeyUrl(keyService)) }, modifier = Modifier.handPointer().seamFade()) {
                        Text(searchKeyLink(keyService))
                        Spacer(Modifier.width(4.dp))
                        Icon(YoinSymbols.Launch, contentDescription = null, modifier = Modifier.size(16.dp))
                    }
                }
            }
        }
    }
}

private const val MAX_MODEL_CHIPS = 24

/**
 * The fetched model ids to offer as chips. An endpoint with a short list shows all of it; an
 * aggregator's hundreds are narrowed by what is [typed] in the model field, so any of them can
 * be reached, and never more than [MAX_MODEL_CHIPS] are drawn.
 */
internal fun modelChips(ids: List<String>, typed: String): List<String> {
    if (ids.size <= MAX_MODEL_CHIPS) return ids
    val query = typed.trim()
    return ids.asSequence().filter { it.contains(query, ignoreCase = true) }.take(MAX_MODEL_CHIPS).toList()
}

@Composable
internal fun searchServiceName(service: AiSearchService): String = when (service) {
    AiSearchService.DeepSeek -> stringResource(R.string.ai_provider_deepseek)
    AiSearchService.Exa -> "Exa"
    AiSearchService.Tavily -> "Tavily"
    AiSearchService.Brave -> "Brave"
    AiSearchService.Doubao -> stringResource(R.string.ai_search_doubao)
    AiSearchService.None -> stringResource(R.string.ai_search_none)
}

/** Custom's search service: a value row (the service on the right) opening a menu of all of them. */
@Composable
private fun SearchServiceRow(service: AiSearchService, onPick: (AiSearchService) -> Unit) {
    val haptics = rememberYoinHaptics()
    var open by remember { mutableStateOf(false) }
    SettingsSegments {
        item {
            Box {
                SettingsItem(
                    icon = YoinSymbols.Search,
                    title = stringResource(R.string.ai_search_label),
                    onClick = { open = true },
                    trailing = {
                        Text(
                            text = searchServiceName(service),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    },
                )
                YoinDropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                    AiSearchService.entries.forEach { option ->
                        YoinDropdownMenuItem(
                            text = searchServiceName(option),
                            onClick = {
                                haptics.performContextClick()
                                open = false
                                onPick(option)
                            },
                        )
                    }
                }
            }
        }
    }
}

/** "Get a … key", one string per service: English's article follows the name (an Exa key). */
@Composable
private fun searchKeyLink(service: AiSearchService): String = when (service) {
    AiSearchService.DeepSeek -> stringResource(R.string.ai_get_search_key_deepseek)
    AiSearchService.Exa -> stringResource(R.string.ai_get_search_key_exa)
    AiSearchService.Tavily -> stringResource(R.string.ai_get_search_key_tavily)
    AiSearchService.Brave -> stringResource(R.string.ai_get_search_key_brave)
    AiSearchService.Doubao -> stringResource(R.string.ai_get_search_key_doubao)
    AiSearchService.None -> ""
}

private fun searchKeyUrl(service: AiSearchService): String = when (service) {
    AiSearchService.DeepSeek -> "https://platform.deepseek.com/api_keys"
    AiSearchService.Exa -> "https://dashboard.exa.ai/api-keys"
    AiSearchService.Tavily -> "https://app.tavily.com/home"
    AiSearchService.Brave -> "https://api-dashboard.search.brave.com/app/keys"
    AiSearchService.Doubao -> "https://console.volcengine.com/search-infinity/api-key"
    AiSearchService.None -> ""
}

/** The answer language: a value row (the language on the right) opening the same menu. */
@Composable
private fun LanguageRow(language: String, onPick: (String) -> Unit) {
    val haptics = rememberYoinHaptics()
    var open by remember { mutableStateOf(false) }
    SettingsSegments {
        item {
            Box {
                SettingsItem(
                    icon = YoinSymbols.Translate,
                    title = stringResource(R.string.ai_answer_language),
                    // Side by side, large type would leave the title a letter a line.
                    summary = answerLanguageName(language).takeIf { hasLargeType() },
                    onClick = { open = true },
                    trailing = {
                        if (!hasLargeType()) {
                            Text(
                                text = answerLanguageName(language),
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                            )
                        }
                    },
                )
                YoinDropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                    GeminiConfig.SUPPORTED_TARGET_LANGUAGES.forEach { option ->
                        YoinDropdownMenuItem(
                            text = answerLanguageName(option),
                            onClick = {
                                haptics.performContextClick()
                                open = false
                                onPick(option)
                            },
                        )
                    }
                }
            }
        }
    }
}

/**
 * The page's actions over state the caller holds, with nothing behind them: no file, no Room, no
 * network. For the Tips demo and the preview.
 */
internal class AiSettingsStateActions(private val state: MutableState<AiSettingsState>) : AiSettingsActions {
    private fun prefs(transform: (AiProviderPrefs) -> AiProviderPrefs) {
        state.value = state.value.copy(prefs = transform(state.value.prefs))
    }

    override fun setProvider(provider: AiProvider) = prefs { it.copy(provider = provider) }

    override fun setTier(tier: AiTier) = prefs { it.copy(tier = tier) }

    override fun setKey(provider: AiProvider, key: String) {
        when (provider) {
            AiProvider.ChatGpt -> Unit
            AiProvider.Gemini -> state.value = state.value.copy(geminiKey = key)
            AiProvider.DeepSeek -> prefs { it.copy(deepSeekKey = key) }
            AiProvider.Qwen -> prefs { it.copy(qwenKey = key) }
            AiProvider.Custom -> prefs { it.copy(customKey = key) }
        }
    }

    override fun setCustomFormat(format: AiApiFormat) = prefs { it.copy(customFormat = format) }

    override fun setCustomBaseUrl(url: String) = prefs { it.copy(customBaseUrl = url) }

    override fun setCustomModel(model: String) = prefs { it.copy(customModel = model) }

    override fun setCustomThinking(thinking: AiThinking) = prefs { it.copy(customThinking = thinking) }

    override fun setSearchService(service: AiSearchService) = prefs { it.copy(searchService = service) }

    override fun setSearchKey(service: AiSearchService, key: String) = prefs { it.withSearchKey(service, key) }

    override fun setTargetLanguage(language: String) {
        state.value = state.value.copy(targetLanguage = language)
    }

    override fun pullModels() = Unit

    override fun cancelSignIn() = Unit

    override fun signOutOfChatGpt() = prefs { it.copy(chatGpt = ChatGptPrefs(welcomed = it.chatGpt.welcomed)) }

    override fun selectChatGptModel(slug: String) = prefs { it.copy(chatGpt = it.chatGpt.copy(model = slug)) }

    override fun reloadChatGptModels() = Unit

    override fun dismissChatGptWelcome() = prefs { it.copy(chatGpt = it.chatGpt.copy(welcomed = true)) }
}

@Preview(showBackground = true, widthDp = 360)
@Composable
private fun AiSettingsPageBodyPreview() {
    YoinTheme {
        val state = remember {
            mutableStateOf(AiSettingsState(AiProviderPrefs(provider = AiProvider.DeepSeek, tier = AiTier.Best)))
        }
        AiSettingsPageBody(
            state = state.value,
            actions = remember { AiSettingsStateActions(state) },
            links = AiSettingsLinks(),
            modifier = Modifier.padding(16.dp),
        )
    }
}
