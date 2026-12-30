package com.gpo.yoin.ui.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.gpo.yoin.R
import com.gpo.yoin.YoinApplication
import com.gpo.yoin.data.highlight.NanoStatus
import com.gpo.yoin.data.local.GeminiConfig
import com.gpo.yoin.data.remote.ai.AiProvider
import com.gpo.yoin.data.remote.ai.AiProviderPrefs
import com.gpo.yoin.data.remote.ai.AiSettings
import com.gpo.yoin.player.sing.SingModelOverview
import com.gpo.yoin.shared.albumabout.YoinAlbumAbout
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.MetaGroup
import com.gpo.yoin.ui.component.MetaLine
import com.gpo.yoin.ui.component.aiProviderName
import com.gpo.yoin.ui.component.aiString
import com.gpo.yoin.ui.component.chatGptStateRes
import com.gpo.yoin.ui.component.handPointer
import com.gpo.yoin.ui.component.seamFade
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.home.HomeSection
import com.gpo.yoin.ui.home.titleRes
import com.gpo.yoin.ui.settings.ai.AiSettingsViewModel
import com.gpo.yoin.ui.settings.ai.providerName
import com.gpo.yoin.ui.settings.ai.tierName

/*
 * Settings › Smart assist (智慧辅助; owner 2026-12-02, prototype): what used to be AI features plus Magic links (魔法链接, was Music links).
 * The page opens on an illustration (SmartAssistHeader), then the assists as rows, each into its own page:
 *
 *   While you listen — Lyrics (translation, finding lyrics, Sing) · About and Ask (About, Ask, suggested
 *   questions) · Home and Memories (greeting, Lyric Cards, Memories titles) · Magic links (clipboard, share, apps)
 *   Models and services — Online AI (the old AI page: service, tier, key, language, Try a song) ·
 *   On-device models (Gemini Nano, Lyra Sing, diagnostics)
 *
 * A feature sits where the user meets it (lyrics page, About, Home), not by which model runs it; the two
 * model rows hold what the features share. On a sub-page what the online AI does (and has no switch of its own)
 * sits at the top as plain rows, icon and words without a card, not rows to tap (owner, YOI-90); the Gemini Nano
 * switches sit under "Powered by Gemini Nano".
 */

/** What the Smart assist rows summarise: the AI service, the clipboard switch and the on-device features. */
internal data class SmartAssistState(
    val aiPrefs: AiProviderPrefs = AiProviderPrefs(),
    val geminiKey: String = "",
    val targetLanguage: String = GeminiConfig.DEFAULT_TARGET_LANGUAGE,
    val clipboardOn: Boolean = true,
    /** Magic links › the apps turned off (LinkService keys). */
    val disabledLinkServices: Set<String> = emptySet(),
    /** Gemini Nano here; null while it has never been asked. */
    val nano: NanoStatus? = null,
    val nanoReason: String? = null,
    val lyricCardsOn: Boolean = false,
    val greetingsOn: Boolean = false,
    val followUpsOn: Boolean = false,
    val singModel: SingModelOverview? = null,
    /** The automatic lyrics sources (provider ids), in the order they are asked. */
    val lyricsSources: List<String> = emptyList(),
) {
    val ai: AiSettings get() = AiSettings(aiPrefs, geminiKey = geminiKey)
    val nanoHere: Boolean get() = nano != null && nano != NanoStatus.UNAVAILABLE
}

/** What each page's switches and buttons do; nothing behind them in previews and renders. */
internal interface SmartAssistActions {
    fun setClipboard(on: Boolean) = Unit
    fun setLyricCards(on: Boolean) = Unit
    fun setGreetings(on: Boolean) = Unit
    fun setFollowUps(on: Boolean) = Unit
    fun setAboutAutoGenerate(on: Boolean) = Unit
    fun downloadNano() = Unit
    fun checkNano() = Unit
    fun downloadSing() = Unit
    fun removeSing() = Unit
    fun setLyricsSources(names: List<String>) = Unit
    fun open(feature: SettingsFeature) = Unit
}

/** The app's own state and actions behind every Smart assist page. */
@Composable
private fun rememberSmartAssist(): Pair<SmartAssistState, SmartAssistActions> {
    val context = LocalContext.current
    val container = (context.applicationContext as YoinApplication).container
    val aiViewModel: AiSettingsViewModel = viewModel(factory = AiSettingsViewModel.Factory(container))
    val ai by aiViewModel.state.collectAsState()
    val openIn = container.openInSettingsStore
    val clipboardOn by openIn.clipboardDetectionEnabled.collectAsState()
    val linkServicesOff by openIn.disabledServices.collectAsState()
    val processor = container.lyricHighlightProcessor
    val singManager = container.singModelManager
    val status by processor.status.collectAsState()
    val downloading by processor.downloading.collectAsState()
    val reason by processor.unavailableReason.collectAsState()
    val lyricCardsOn by processor.optedIn.collectAsState()
    val greetingsOn by processor.greetingsEnabled.collectAsState()
    val followUpsOn by processor.aboutFollowUpsEnabled.collectAsState()
    val singModel by singManager.state.collectAsState()
    val lyricsRegistry = container.lyricsProviderRegistry
    val sourceOrder by lyricsRegistry.sourceOrder.collectAsState()
    val lyricsSources = remember(lyricsRegistry, sourceOrder) { lyricsRegistry.automaticNames }
    LaunchedEffect(processor, singManager) {
        processor.checkNow()
        singManager.refresh()
    }
    val state = SmartAssistState(
        aiPrefs = ai.prefs,
        geminiKey = ai.geminiKey,
        targetLanguage = ai.targetLanguage,
        clipboardOn = clipboardOn,
        disabledLinkServices = linkServicesOff,
        nano = if (downloading) NanoStatus.DOWNLOADING else status,
        nanoReason = reason,
        lyricCardsOn = lyricCardsOn,
        greetingsOn = greetingsOn,
        followUpsOn = followUpsOn,
        singModel = singModel,
        lyricsSources = lyricsSources,
    )
    val actions = object : SmartAssistActions {
        override fun setClipboard(on: Boolean) = openIn.setClipboardDetectionEnabled(on)
        override fun setLyricCards(on: Boolean) = processor.setOptedIn(on)
        override fun setGreetings(on: Boolean) = processor.setGreetingsEnabled(on)
        override fun setFollowUps(on: Boolean) = processor.setAboutFollowUpsEnabled(on)
        override fun setAboutAutoGenerate(on: Boolean) = container.aiProviderStore.update { it.copy(aboutAutoGenerate = on) }
        override fun downloadNano() = processor.downloadNow()
        override fun checkNano() = processor.checkNow()
        override fun downloadSing() = singManager.downloadNow()
        override fun removeSing() = singManager.removeModel()
        override fun setLyricsSources(names: List<String>) = lyricsRegistry.reorder(names)
        override fun open(feature: SettingsFeature) {
            context.startActivity(SettingsFeatureActivity.intent(context, feature))
        }
    }
    return state to actions
}

@Composable
internal fun SmartAssistPageContent() {
    val (state, actions) = rememberSmartAssist()
    SmartAssistPageBody(state = state, actions = actions)
}

@Composable
internal fun AssistLyricsPageContent() {
    val (state, actions) = rememberSmartAssist()
    AssistLyricsPageBody(state = state, actions = actions)
}

@Composable
internal fun AssistAboutPageContent() {
    val (state, actions) = rememberSmartAssist()
    AssistAboutPageBody(state = state, actions = actions)
}

@Composable
internal fun AssistHomePageContent() {
    val (state, actions) = rememberSmartAssist()
    AssistHomePageBody(state = state, actions = actions)
}

@Composable
internal fun AssistOnDevicePageContent() {
    val (state, actions) = rememberSmartAssist()
    AssistOnDevicePageBody(state = state, actions = actions)
}

// ── The page ──────────────────────────────────────────────────────────

@Composable
internal fun SmartAssistPageBody(
    state: SmartAssistState,
    actions: SmartAssistActions,
    modifier: Modifier = Modifier,
) {
    val haptics = rememberYoinHaptics()
    val open: (SettingsFeature) -> Unit = {
        haptics.performContextClick()
        actions.open(it)
    }
    val provider = providerName(state.ai.provider)
    val notReady = if (state.ai.provider == AiProvider.ChatGpt) {
        stringResource(chatGptStateRes(state.aiPrefs.chatGpt.state))
    } else {
        stringResource(R.string.assist_ai_no_key)
    }
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(28.dp)) {
        SmartAssistHeader()
        SettingsGroup(title = stringResource(R.string.settings_assist_group_listening)) {
            item(key = SettingsFeature.AssistLyrics) {
                AssistRow(
                    icon = YoinSymbols.Lyrics,
                    title = stringResource(R.string.assist_lyrics_title),
                    lead = if (state.ai.isReady) {
                        YoinAlbumAbout.tightenCjkSpaces(stringResource(R.string.assist_translation_by, provider))
                    } else {
                        notReady
                    },
                    detail = state.singModel?.let {
                        stringResource(if (it.isReady) R.string.assist_sing_ready else R.string.assist_sing_not_ready)
                    },
                    onClick = { open(SettingsFeature.AssistLyrics) },
                )
            }
            item(key = SettingsFeature.AssistAbout) {
                AssistRow(
                    icon = YoinSymbols.Dialogue,
                    title = stringResource(R.string.assist_about_title),
                    lead = if (state.ai.isReady) {
                        aiString(R.string.ai_ask_provider, state.ai.provider)
                    } else {
                        notReady
                    },
                    detail = nanoSwitchSummary(state, R.string.labs_about_followups_title, state.followUpsOn),
                    onClick = { open(SettingsFeature.AssistAbout) },
                )
            }
            item(key = SettingsFeature.AssistHome) {
                AssistRow(
                    icon = YoinSymbols.Home,
                    title = stringResource(R.string.assist_home_title),
                    lead = nanoSwitchSummary(state, R.string.labs_greetings_title, state.greetingsOn),
                    detail = if (state.nanoHere) {
                        nanoSwitchSummary(state, HomeSection.LyricHighlight.titleRes, state.lyricCardsOn)
                    } else {
                        null
                    },
                    onClick = { open(SettingsFeature.AssistHome) },
                )
            }
            item(key = SettingsFeature.MusicLinks) {
                AssistRow(
                    icon = YoinSymbols.Link,
                    title = stringResource(R.string.settings_music_links_title),
                    lead = stringResource(
                        if (state.clipboardOn) {
                            R.string.settings_music_links_summary_on
                        } else {
                            R.string.settings_music_links_summary_off
                        },
                    ),
                    detail = linkServicesSummary(state.disabledLinkServices),
                    onClick = { open(SettingsFeature.MusicLinks) },
                )
            }
        }
        SettingsGroup(title = stringResource(R.string.settings_assist_group_models)) {
            item(key = SettingsFeature.Gemini) {
                val ai = state.ai
                // "Gemini (Good)": the tier named beside the service, not as a word of its own (Rebecca).
                val withDetail = when {
                    ai.provider == AiProvider.Custom -> ai.modelId
                    ai.provider == AiProvider.ChatGpt -> state.aiPrefs.chatGpt.modelInUse?.name
                    ai.provider.tiers.size > 1 -> tierName(state.aiPrefs.activeTier)
                    else -> null
                }
                AssistRow(
                    icon = YoinSymbols.Sparkle,
                    title = stringResource(R.string.assist_ai_service_title),
                    lead = when {
                        !ai.isReady -> notReady
                        withDetail == null -> provider
                        else -> stringResource(R.string.assist_service_with_tier, provider, withDetail)
                    },
                    onClick = { open(SettingsFeature.Gemini) },
                )
            }
            item(key = SettingsFeature.AssistOnDevice) {
                AssistRow(
                    icon = YoinSymbols.Smartphone,
                    title = stringResource(R.string.assist_on_device_title),
                    lead = stringResource(R.string.labs_nano_name),
                    detail = stringResource(
                        when (state.nano) {
                            NanoStatus.AVAILABLE -> R.string.assist_nano_ready
                            NanoStatus.DOWNLOADABLE -> R.string.assist_nano_downloadable
                            NanoStatus.DOWNLOADING -> R.string.assist_nano_downloading
                            NanoStatus.UNAVAILABLE -> R.string.assist_nano_unsupported
                            null -> R.string.assist_nano_checking
                        },
                    ),
                    onClick = { open(SettingsFeature.AssistOnDevice) },
                )
            }
        }
    }
}

/** "All 8 apps" / "6 of 8 apps": the apps whose links Yoin reads. */
@Composable
private fun linkServicesSummary(off: Set<String>): String {
    val all = MusicLinkServices.size
    val on = MusicLinkServices.count { it.key !in off }
    return if (on == all) {
        stringResource(R.string.assist_link_services_all, all)
    } else {
        stringResource(R.string.assist_link_services_some, on, all)
    }
}

/** An answer language (GeminiConfig.SUPPORTED_TARGET_LANGUAGES, stored in English) in the app's language. */
@Composable
internal fun answerLanguageName(language: String): String = when (language) {
    "English" -> stringResource(R.string.assist_language_english)
    "Simplified Chinese" -> stringResource(R.string.assist_language_zh_hans)
    "Traditional Chinese" -> stringResource(R.string.assist_language_zh_hant)
    "Japanese" -> stringResource(R.string.assist_language_japanese)
    "Korean" -> stringResource(R.string.assist_language_korean)
    "Spanish" -> stringResource(R.string.assist_language_spanish)
    "French" -> stringResource(R.string.assist_language_french)
    "German" -> stringResource(R.string.assist_language_german)
    else -> language
}

/** "Greeting on" / "Greeting off", or that it needs Gemini Nano where there is none. */
@Composable
private fun nanoSwitchSummary(state: SmartAssistState, @StringRes name: Int, on: Boolean): String = when {
    !state.nanoHere -> stringResource(R.string.assist_needs_nano)
    on -> stringResource(R.string.assist_feature_on, stringResource(name))
    else -> stringResource(R.string.assist_feature_off, stringResource(name))
}

/** A Smart assist row: icon, title, and its state as a MetaLine (lead, then a muted detail). */
@Composable
private fun AssistRow(icon: ImageVector, title: String, lead: String, onClick: () -> Unit, detail: String? = null) {
    SettingsItem(
        icon = icon,
        title = title,
        summaryContent = {
            MetaLine(
                groups = listOfNotNull(MetaGroup.Plain(lead), detail?.let { MetaGroup.Plain(it, muted = true) }),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
        onClick = onClick,
    )
}

// ── Sub-pages ─────────────────────────────────────────────────────────

/** Lyrics: translation and finding lyrics (the AI service, plain rows), the sources' order, and Sing's on-device model. */
@Composable
internal fun AssistLyricsPageBody(state: SmartAssistState, actions: SmartAssistActions, modifier: Modifier = Modifier) {
    val provider = aiProviderName(state.ai.provider)
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(28.dp)) {
        OnlineAiRows {
            OnlineAiRow(
                icon = YoinSymbols.Translate,
                title = stringResource(R.string.assist_lyrics_translation_title),
                body = YoinAlbumAbout.tightenCjkSpaces(
                    stringResource(R.string.assist_lyrics_translation_body, provider, answerLanguageName(state.targetLanguage)),
                ),
            )
            OnlineAiRow(
                icon = YoinSymbols.Search,
                title = stringResource(R.string.assist_lyrics_find_title),
                body = YoinAlbumAbout.tightenCjkSpaces(stringResource(R.string.assist_lyrics_find_body, provider)),
            )
        }
        if (state.lyricsSources.isNotEmpty()) {
            LyricsSourceOrderGroup(sources = state.lyricsSources, onReorder = actions::setLyricsSources)
        }
        state.singModel?.let { overview ->
            SettingsGroup(title = stringResource(R.string.np_sing)) {
                item(key = "sing") {
                    LyraSingLabsRow(overview = overview, onDownload = actions::downloadSing, onRemove = actions::removeSing)
                }
            }
        }
    }
}

/** About and Ask: About and Ask (the AI service, plain rows), and suggested questions (Gemini Nano). */
@Composable
internal fun AssistAboutPageBody(state: SmartAssistState, actions: SmartAssistActions, modifier: Modifier = Modifier) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(28.dp)) {
        OnlineAiRows {
            OnlineAiRow(
                icon = YoinSymbols.Article,
                title = stringResource(R.string.assist_about_info_title),
                body = aiString(R.string.assist_about_info_body, state.ai.provider),
            )
            OnlineAiRow(
                icon = YoinSymbols.Dialogue,
                title = aiString(R.string.ai_ask_provider, state.ai.provider),
                body = stringResource(R.string.assist_about_ask_body),
            )
        }
        // Whether About writes itself when shown (51, YOI-146: on by default); off, About offers a button.
        SettingsSegments {
            item(key = "about-auto") {
                AboutAutoGenerateRow(on = state.aiPrefs.aboutAutoGenerate, onChange = actions::setAboutAutoGenerate)
            }
        }
        NanoSwitches(state) {
            item(key = "followups") {
                NanoSwitchRow(
                    state = state,
                    icon = YoinSymbols.Sparkle,
                    title = stringResource(R.string.labs_about_followups_title),
                    summary = stringResource(R.string.labs_about_followups_detail),
                    on = state.followUpsOn,
                    onChange = actions::setFollowUps,
                )
            }
        }
    }
}

/** Home and Memories: Memories titles (the AI service, a plain row), the greeting and Lyric Cards (Gemini Nano). */
@Composable
internal fun AssistHomePageBody(state: SmartAssistState, actions: SmartAssistActions, modifier: Modifier = Modifier) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(28.dp)) {
        OnlineAiRows {
            OnlineAiRow(
                icon = YoinSymbols.Memory,
                title = stringResource(R.string.assist_memories_title),
                body = aiString(R.string.assist_memories_body, state.ai.provider),
            )
        }
        NanoSwitches(state) {
            item(key = "greeting") {
                NanoSwitchRow(
                    state = state,
                    icon = YoinSymbols.LightMode,
                    title = stringResource(R.string.labs_greetings_title),
                    summary = stringResource(R.string.labs_greetings_detail),
                    on = state.greetingsOn,
                    onChange = actions::setGreetings,
                )
            }
            item(key = "cards") {
                NanoSwitchRow(
                    state = state,
                    icon = YoinSymbols.MusicNote,
                    title = stringResource(HomeSection.LyricHighlight.titleRes),
                    summary = stringResource(R.string.labs_lyrics_detail),
                    on = state.lyricCardsOn,
                    onChange = actions::setLyricCards,
                )
            }
        }
    }
}

/** On-device models: Gemini Nano (with diagnostics) and Lyra Sing. */
@Composable
internal fun AssistOnDevicePageBody(state: SmartAssistState, actions: SmartAssistActions, modifier: Modifier = Modifier) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(20.dp)) {
        SettingsSegments {
            item(key = "nano") {
                NanoStatusItem(
                    nano = state.nano,
                    reason = state.nanoReason,
                    onDownload = actions::downloadNano,
                    onCheckAgain = actions::checkNano,
                )
            }
            state.singModel?.let { overview ->
                item(key = "sing") {
                    LyraSingLabsRow(overview = overview, onDownload = actions::downloadSing, onRemove = actions::removeSing)
                }
            }
            item(key = "diagnostics") {
                SettingsItem(
                    icon = YoinSymbols.Insights,
                    title = stringResource(R.string.nano_diag_title),
                    summary = stringResource(R.string.nano_diag_entry_detail),
                    onClick = { actions.open(SettingsFeature.NanoDiagnostics) },
                )
            }
        }
        if (state.nano == NanoStatus.DOWNLOADABLE || state.nano == NanoStatus.DOWNLOADING) {
            PageNote(stringResource(R.string.labs_nano_download_note))
        }
    }
}

/**
 * What the online AI does on a page, at its top: rows that keep their icon, title and line but sit on no card, with
 * no tap, ripple or arrow (owner, YOI-90: these only said where the AI service is set, so they shouldn't look like
 * something to press). Plain text to TalkBack too.
 */
@Composable
private fun OnlineAiRows(content: @Composable () -> Unit) {
    Column(modifier = Modifier.fillMaxWidth()) { content() }
}

/**
 * One of [OnlineAiRows]: a [SettingsItem] without onClick, so no surface, ripple or click semantics. With no segment
 * under it to break up, its icon fades into the top bar with its words.
 */
@Composable
private fun OnlineAiRow(icon: ImageVector, title: String, body: String) {
    SettingsItem(icon = icon, title = title, summary = body, leading = { SettingsRowIcon(icon, Modifier.seamFade()) })
}

/** About and Ask › Auto-generate About: a switch to TalkBack, the whole row toggles. */
@Composable
private fun AboutAutoGenerateRow(on: Boolean, onChange: (Boolean) -> Unit) {
    val haptics = rememberYoinHaptics()
    SettingsItem(
        icon = YoinSymbols.Sparkle,
        title = stringResource(R.string.assist_about_auto_title),
        onClick = {
            haptics.performContextClick()
            onChange(!on)
        },
        checked = on,
        trailing = { Switch(checked = on, onCheckedChange = null, modifier = Modifier.handPointer()) },
    )
}

/** A group of Gemini Nano switches, "Powered by Gemini Nano", with the reason under it when this device has none. */
@Composable
private fun NanoSwitches(state: SmartAssistState, content: SettingsGroupScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SettingsGroup(title = stringResource(R.string.assist_powered_by_nano), content = content)
        if (state.nano == NanoStatus.UNAVAILABLE) PageNote(stringResource(R.string.labs_nano_unsupported))
    }
}

@Composable
private fun NanoSwitchRow(
    state: SmartAssistState,
    icon: ImageVector,
    title: String,
    summary: String,
    on: Boolean,
    onChange: (Boolean) -> Unit,
) {
    val haptics = rememberYoinHaptics()
    val enabled = state.nanoHere
    SettingsItem(
        icon = icon,
        title = title,
        summary = summary,
        onClick = if (enabled) {
            {
                haptics.performContextClick()
                onChange(!on)
            }
        } else {
            null
        },
        checked = on && enabled,
        trailing = {
            Switch(
                checked = on && enabled,
                onCheckedChange = null,
                enabled = enabled,
                modifier = Modifier.handPointer(enabled = enabled),
            )
        },
    )
}

@Composable
private fun PageNote(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 8.dp).seamFade(),
    )
}
