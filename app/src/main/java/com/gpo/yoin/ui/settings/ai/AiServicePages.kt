package com.gpo.yoin.ui.settings.ai

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.data.remote.ai.AiProvider
import com.gpo.yoin.data.remote.ai.AiTier
import com.gpo.yoin.data.remote.chatgpt.ChatGptSignIn
import com.gpo.yoin.data.remote.chatgpt.ChatGptState
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.handPointer
import com.gpo.yoin.ui.component.keepInViewAboveKeyboard
import com.gpo.yoin.ui.component.seamFade
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.settings.SecretTextField
import com.gpo.yoin.ui.settings.SettingsGroup
import com.gpo.yoin.ui.settings.SettingsItem
import com.gpo.yoin.ui.settings.SettingsSegments
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole

/** The services a person gets into with an account of theirs; the rest take a key. */
private val AccountServices = listOf(AiProvider.ChatGpt)

/** Settings › Online AI › AI services: all of them, by how the person gets in. */
@Composable
internal fun AiServicesPageBody(
    state: AiSettingsState,
    actions: AiSettingsActions,
    links: AiSettingsLinks,
    modifier: Modifier = Modifier,
    radioModifier: (AiProvider) -> Modifier = { Modifier },
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(20.dp)) {
        SettingsGroup(title = stringResource(R.string.ai_services_by_account)) {
            aiServices(AccountServices, state, onUse = actions::setProvider, onOpen = links.openService)
        }
        SettingsGroup(title = stringResource(R.string.ai_key_label)) {
            aiServices(
                services = AiProvider.entries - AccountServices.toSet(),
                state = state,
                onUse = actions::setProvider,
                onOpen = links.openService,
                radioModifier = radioModifier,
            )
        }
    }
}

/** One service's own page: the ChatGPT account, or the tiers and the key; Custom's endpoint, model and search. */
@Composable
internal fun AiServicePageBody(
    service: AiProvider,
    state: AiSettingsState,
    actions: AiSettingsActions,
    links: AiSettingsLinks,
    modifier: Modifier = Modifier,
    besideList: Boolean = false,
) {
    if (service == AiProvider.ChatGpt) {
        ChatGptPageBody(state, actions, links, modifier, besideList)
        return
    }
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(20.dp)) {
        if (service.tiers.size > 1) TierGroup(state, actions, links)
        if (service == AiProvider.Custom) {
            CustomSection(state = state, actions = actions, onOpenLink = links.openUrl)
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                SecretTextField(
                    value = state.keyFor(service),
                    onValueChange = { actions.setKey(service, it) },
                    label = stringResource(R.string.ai_key_label),
                    placeholder = if (service == AiProvider.Gemini) "AIza…" else "sk-…",
                    modifier = Modifier.fillMaxWidth().keepInViewAboveKeyboard(),
                )
                val (linkText, url) = keyLink(service)
                TextButton(onClick = { links.openUrl(url) }, modifier = Modifier.handPointer().seamFade()) {
                    Text(linkText)
                    Spacer(Modifier.width(4.dp))
                    Icon(YoinSymbols.Launch, contentDescription = null, modifier = Modifier.size(16.dp))
                }
            }
        }
        AnimatedVisibility(
            visible = state.ai.isReady(service) && state.prefs.provider != service,
            enter = expandVertically(YoinMotion.spatialSpring(), expandFrom = Alignment.Top) +
                YoinMotion.fadeIn(role = YoinMotionRole.Standard),
            exit = shrinkVertically(YoinMotion.spatialSpring(), shrinkTowards = Alignment.Top) +
                YoinMotion.fadeOut(role = YoinMotionRole.Standard),
        ) {
            UseServiceButton(onClick = { actions.setProvider(service) })
        }
    }
}

/** 「好」/「最佳」, and what sets them apart behind ⓘ. One choice for every service that has both. */
@Composable
internal fun TierGroup(
    state: AiSettingsState,
    actions: AiSettingsActions,
    links: AiSettingsLinks,
    modifier: Modifier = Modifier,
    tierModifier: (AiTier) -> Modifier = { Modifier },
) {
    val haptics = rememberYoinHaptics()
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionLabel(stringResource(R.string.ai_tiers_label), Modifier.weight(1f))
            IconButton(
                onClick = {
                    haptics.performClick()
                    links.openTiers()
                },
                modifier = Modifier.handPointer().seamFade(),
            ) {
                Icon(
                    YoinSymbols.Info,
                    contentDescription = stringResource(R.string.ai_cd_tier_details),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AiTier.entries.forEach { tier ->
                TierCard(
                    tier = tier,
                    selected = state.prefs.tier == tier,
                    onClick = {
                        haptics.performSegmentTick()
                        actions.setTier(tier)
                    },
                    modifier = Modifier.weight(1f).then(tierModifier(tier)),
                )
            }
        }
    }
}

/**
 * The first two rows of Online AI: the service in use, which leads to the others, and under it what it takes to get it
 * working or, once it works, its own page.
 */
@Composable
internal fun ServiceInUse(
    state: AiSettingsState,
    actions: AiSettingsActions,
    links: AiSettingsLinks,
    changeModifier: Modifier = Modifier,
) {
    val service = state.prefs.provider
    val activity = state.chatGptActivity
    val account = state.prefs.chatGpt
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SettingsSegments {
            item(key = "service", paintsOwnSegment = true) {
                AiServiceRow(
                    service = service,
                    title = providerName(service),
                    pieces = if (service == AiProvider.ChatGpt && account.state == ChatGptState.SignedIn) {
                        listOf(account.email).filter { it.isNotEmpty() }
                    } else {
                        serviceFacts(service, state)
                    },
                    rowTone = account.toneOf(service),
                    onClick = links.openServices,
                    trailing = {
                        val change = stringResource(R.string.ai_service_change)
                        // Large type leaves the word no room beside the name; TalkBack still says it.
                        if (!hasLargeType()) Text(change, style = MaterialTheme.typography.bodyMedium)
                        RowChevron(contentDescription = change.takeIf { hasLargeType() })
                    },
                    modifier = changeModifier,
                )
            }
            item(key = "next") {
                when {
                    service != AiProvider.ChatGpt -> KeyItem(service, state, links)
                    activity.signingIn -> ChatGptBusyRow(activity, actions::cancelSignIn)
                    else -> AccountItem(account.state, account.modelInUse?.name, links)
                }
            }
        }
        if (service == AiProvider.ChatGpt && account.state.tone != AiRowTone.Plain) {
            // What came of a sign-in begun in the row above.
            activity.problem?.takeUnless { it.saidBy(account.state) }?.let { ProblemText(it) }
        }
    }
}

@Composable
private fun KeyItem(service: AiProvider, state: AiSettingsState, links: AiSettingsLinks) {
    val filled = state.keyFor(service).isNotBlank()
    SettingsItem(
        icon = YoinSymbols.Lock,
        title = stringResource(R.string.ai_key_label),
        onClick = { links.openService(service) },
        trailing = {
            if (filled && !hasLargeType()) {
                Text(
                    stringResource(R.string.ai_key_filled),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            QuietIcon(YoinSymbols.ChevronRight)
        },
    )
}

@Composable
private fun AccountItem(state: ChatGptState, model: String?, links: AiSettingsLinks) = when (state) {
    ChatGptState.LoginEnded -> SettingsItem(
        icon = YoinSymbols.Refresh,
        title = stringResource(R.string.chatgpt_sign_in_again),
        onClick = { links.signIn(ChatGptSignIn.Account) },
        trailing = { QuietIcon(YoinSymbols.Launch) },
    )

    ChatGptState.LimitReached -> ManageUsageItem(links)

    ChatGptState.NoPlanPermission -> SettingsItem(
        icon = YoinSymbols.PersonCheck,
        title = stringResource(R.string.chatgpt_allow_plan),
        onClick = { links.signIn(ChatGptSignIn.PlanPermission) },
        trailing = { QuietIcon(YoinSymbols.Launch) },
    )

    ChatGptState.SignedOut, ChatGptState.SignedIn, ChatGptState.NotEligible -> SettingsItem(
        icon = YoinSymbols.Person,
        title = stringResource(R.string.chatgpt_account_and_model),
        summaryContent = if (state == ChatGptState.SignedIn) {
            { RowPieces(listOfNotNull(model, stringResource(R.string.chatgpt_using_plan))) }
        } else {
            null
        },
        onClick = { links.openService(AiProvider.ChatGpt) },
        trailing = { QuietIcon(YoinSymbols.ChevronRight) },
    )
}
