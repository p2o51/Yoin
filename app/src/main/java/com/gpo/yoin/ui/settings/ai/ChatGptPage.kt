package com.gpo.yoin.ui.settings.ai

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.data.remote.ai.AiProvider
import com.gpo.yoin.data.remote.chatgpt.ChatGptActivity
import com.gpo.yoin.data.remote.chatgpt.ChatGptConnection
import com.gpo.yoin.data.remote.chatgpt.ChatGptProblem
import com.gpo.yoin.data.remote.chatgpt.ChatGptSignIn
import com.gpo.yoin.data.remote.chatgpt.ChatGptState
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.common.asString
import com.gpo.yoin.ui.component.YoinButton
import com.gpo.yoin.ui.component.YoinFilledTonalButton
import com.gpo.yoin.ui.component.YoinLoadingIndicator
import com.gpo.yoin.ui.component.chatGptStateRes
import com.gpo.yoin.ui.component.handPointer
import com.gpo.yoin.ui.component.seamDissolve
import com.gpo.yoin.ui.component.seamFade
import com.gpo.yoin.ui.component.text
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.settings.ServiceMarks
import com.gpo.yoin.ui.settings.SettingsGroup
import com.gpo.yoin.ui.settings.SettingsGroupLabel
import com.gpo.yoin.ui.settings.SettingsGroupScope
import com.gpo.yoin.ui.settings.SettingsItem
import com.gpo.yoin.ui.settings.SettingsSegments

/**
 * ChatGPT's own page, in its six states ([ChatGptState]): the account, the one button that gets the person on, the
 * account's models, and what can be done with the account. [besideList]: the services stand beside it, so nothing
 * here leads to them.
 */
@Composable
internal fun ChatGptPageBody(
    state: AiSettingsState,
    actions: AiSettingsActions,
    links: AiSettingsLinks,
    modifier: Modifier = Modifier,
    besideList: Boolean = false,
) {
    val account = state.prefs.chatGpt
    val activity = state.chatGptActivity
    val inUse = state.prefs.provider == AiProvider.ChatGpt
    val busy = activity.phase != ChatGptActivity.Phase.Idle
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(20.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SettingsSegments {
                item(key = "account", paintsOwnSegment = true) { AccountRow(state, inUse && account.usable) }
                if (busy) item(key = "busy") { ChatGptBusyRow(activity, actions::cancelSignIn) }
            }
            activity.problem?.takeUnless { it.saidBy(account.state) }?.let { ProblemText(it) }
        }
        if (!busy) {
            val nextStep = nextStep(account.state, inUse, besideList)
            if (nextStep != null) NextStepButton(nextStep, actions, links)
        }
        if (account.usable) ModelGroup(state, actions)
        val rows = accountRows(account.state, activity.problem, inUse, besideList)
        if (rows.isNotEmpty() && !busy) {
            SettingsGroup(title = stringResource(R.string.chatgpt_account)) {
                rows.forEach { accountRow(it, actions, links) }
            }
        }
    }
}

@Composable
private fun AccountRow(state: AiSettingsState, inUse: Boolean) {
    val account = state.prefs.chatGpt
    val large = hasLargeType()
    AiServiceRow(
        service = AiProvider.ChatGpt,
        title = account.email.ifEmpty { providerName(AiProvider.ChatGpt) },
        pieces = buildList {
            if (large && inUse) add(stringResource(R.string.ai_service_in_use))
            add(stringResource(chatGptStateRes(account.state)))
            if (inUse && account.state == ChatGptState.SignedIn) add(stringResource(R.string.chatgpt_using_plan))
        },
        rowTone = account.state.tone,
        trailing = if (inUse && !large) {
            { InUseBadge() }
        } else {
            null
        },
    )
}

/** What is going on with the browser or with signing out, and the way out of it. */
@Composable
internal fun ChatGptBusyRow(activity: ChatGptActivity, onCancel: () -> Unit) {
    SettingsItem(
        icon = YoinSymbols.Person,
        leading = { YoinLoadingIndicator(size = 40.dp, contained = false) },
        title = stringResource(
            when (activity.phase) {
                ChatGptActivity.Phase.WaitingBrowser -> R.string.chatgpt_waiting
                ChatGptActivity.Phase.SigningOut -> R.string.chatgpt_signing_out
                ChatGptActivity.Phase.Finishing, ChatGptActivity.Phase.Idle -> R.string.chatgpt_finishing
            },
        ),
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        trailing = if (activity.phase == ChatGptActivity.Phase.WaitingBrowser) {
            {
                TextButton(onClick = onCancel, modifier = Modifier.handPointer()) {
                    Text(stringResource(R.string.chatgpt_cancel))
                }
            }
        } else {
            null
        },
    )
}

/** The account's row already says it. */
internal fun ChatGptProblem.saidBy(state: ChatGptState): Boolean = when (this) {
    ChatGptProblem.NotSignedIn -> state == ChatGptState.SignedOut
    ChatGptProblem.LoginEnded -> state == ChatGptState.LoginEnded
    ChatGptProblem.NotEligible -> state == ChatGptState.NotEligible
    ChatGptProblem.UsageLimit -> state == ChatGptState.LimitReached
    ChatGptProblem.NoPlanPermission -> state == ChatGptState.NoPlanPermission
    else -> false
}

@Composable
internal fun ProblemText(problem: ChatGptProblem) = Text(
    text = problem.text().asString(),
    style = MaterialTheme.typography.bodyMedium,
    color = if (problem == ChatGptProblem.Cancelled) {
        MaterialTheme.colorScheme.onSurfaceVariant
    } else {
        MaterialTheme.colorScheme.error
    },
    modifier = Modifier.padding(horizontal = 8.dp).seamFade().semantics { liveRegion = LiveRegionMode.Polite },
)

/** The one button that gets the person on. */
private enum class NextStep { Continue, ManageUsage, AllowPlan, OtherService, Use }

private fun nextStep(state: ChatGptState, inUse: Boolean, besideList: Boolean): NextStep? = when (state) {
    ChatGptState.SignedOut, ChatGptState.LoginEnded -> NextStep.Continue
    ChatGptState.LimitReached -> NextStep.ManageUsage
    ChatGptState.NoPlanPermission -> NextStep.AllowPlan
    ChatGptState.NotEligible -> NextStep.OtherService.takeUnless { besideList }
    ChatGptState.SignedIn -> NextStep.Use.takeUnless { inUse }
}

@Composable
private fun NextStepButton(step: NextStep, actions: AiSettingsActions, links: AiSettingsLinks) {
    val haptics = rememberYoinHaptics()
    val modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).seamDissolve().handPointer()
    when (step) {
        NextStep.Continue -> ContinueWithChatGptButton(onClick = { links.signIn(ChatGptSignIn.Account) })

        NextStep.ManageUsage -> YoinButton(
            onClick = {
                haptics.performClick()
                links.openUrl(ChatGptConnection.USAGE_URL)
            },
            modifier = modifier,
        ) { ButtonLabel(stringResource(R.string.chatgpt_manage_usage), YoinSymbols.Launch) }

        NextStep.AllowPlan -> YoinButton(
            onClick = {
                haptics.performClick()
                links.signIn(ChatGptSignIn.PlanPermission)
            },
            modifier = modifier,
        ) { ButtonLabel(stringResource(R.string.chatgpt_allow_plan)) }

        NextStep.OtherService -> YoinFilledTonalButton(
            onClick = {
                haptics.performClick()
                links.openServices()
            },
            modifier = modifier,
        ) { ButtonLabel(stringResource(R.string.chatgpt_other_service)) }

        NextStep.Use -> UseServiceButton(onClick = { actions.setProvider(AiProvider.ChatGpt) })
    }
}

/** Makes the service of this page the one in use. */
@Composable
internal fun UseServiceButton(onClick: () -> Unit) {
    val haptics = rememberYoinHaptics()
    YoinButton(
        onClick = {
            haptics.performConfirm()
            onClick()
        },
        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).seamDissolve().handPointer(),
    ) { ButtonLabel(stringResource(R.string.ai_service_use)) }
}

@Composable
private fun ButtonLabel(text: String, end: ImageVector? = null) = Row(
    horizontalArrangement = Arrangement.spacedBy(8.dp),
    verticalAlignment = Alignment.CenterVertically,
    modifier = Modifier.seamFade(),
) {
    Text(text, textAlign = TextAlign.Center, modifier = Modifier.weight(1f, fill = false))
    if (end != null) Icon(end, contentDescription = null, modifier = Modifier.size(20.dp))
}

/**
 * OpenAI's sign-in button, to their drawing: their logo and wording, black on light and white on dark, corners of
 * 8dp. Nothing of it is Yoin's to change, so it takes neither the theme's colours nor its typeface.
 */
@Composable
internal fun ContinueWithChatGptButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val haptics = rememberYoinHaptics()
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    Surface(
        onClick = {
            haptics.performClick()
            onClick()
        },
        shape = RoundedCornerShape(8.dp),
        color = if (dark) Color.White else ChatGptBlack,
        contentColor = if (dark) ChatGptBlack else Color.White,
        modifier = modifier.fillMaxWidth().seamDissolve().handPointer().semantics { role = Role.Button },
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 11.dp).seamFade(),
        ) {
            Icon(ServiceMarks.OpenAi, contentDescription = null, modifier = Modifier.size(21.dp))
            Text(
                stringResource(R.string.chatgpt_continue),
                style = MaterialTheme.typography.bodyLarge.copy(
                    fontFamily = FontFamily.SansSerif,
                    fontWeight = FontWeight.Medium,
                ),
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f, fill = false),
            )
        }
    }
}

/** The account's models as OpenAI lists them for it, by their own names. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ModelGroup(state: AiSettingsState, actions: AiSettingsActions) {
    val account = state.prefs.chatGpt
    val haptics = rememberYoinHaptics()
    if (account.models.isEmpty()) {
        SettingsGroup(title = stringResource(R.string.ai_custom_model)) {
            item(key = "models") {
                if (state.chatGptActivity.listing) {
                    SettingsItem(
                        icon = YoinSymbols.Refresh,
                        leading = { YoinLoadingIndicator(size = 40.dp, contained = false) },
                        title = stringResource(R.string.chatgpt_models_loading),
                    )
                } else {
                    SettingsItem(
                        icon = YoinSymbols.Refresh,
                        title = stringResource(R.string.chatgpt_models_reload),
                        onClick = actions::reloadChatGptModels,
                    )
                }
            }
        }
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SettingsGroupLabel(title = stringResource(R.string.ai_custom_model))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            account.models.forEach { model ->
                ChoiceChip(
                    text = model.name,
                    selected = model == account.modelInUse,
                    onClick = {
                        haptics.performSegmentTick()
                        actions.selectChatGptModel(model.slug)
                    },
                )
            }
        }
    }
}

private enum class AccountAction { OtherService, SwitchAccount, ManageUsage, SignInAgain, SignOut }

private fun accountRows(
    state: ChatGptState,
    problem: ChatGptProblem?,
    inUse: Boolean,
    besideList: Boolean,
): List<AccountAction> = buildList {
    val blocked = state == ChatGptState.LimitReached || state == ChatGptState.NoPlanPermission
    if (blocked && inUse && !besideList) add(AccountAction.OtherService)
    // OpenAI ties Yoin's sign-in to the first account; another one starts a new tie, which must be asked for.
    if (state == ChatGptState.NotEligible || problem == ChatGptProblem.OtherAccount) add(AccountAction.SwitchAccount)
    if (state == ChatGptState.SignedOut) return@buildList
    if (state != ChatGptState.LimitReached) add(AccountAction.ManageUsage)
    if (state == ChatGptState.SignedIn || state == ChatGptState.LimitReached) add(AccountAction.SignInAgain)
    add(AccountAction.SignOut)
}

private fun SettingsGroupScope.accountRow(
    action: AccountAction,
    actions: AiSettingsActions,
    links: AiSettingsLinks,
) = item(key = action) {
    val danger = MaterialTheme.colorScheme.error
    when (action) {
        AccountAction.OtherService -> SettingsItem(
            icon = YoinSymbols.ViewList,
            title = stringResource(R.string.chatgpt_other_service),
            onClick = links.openServices,
            trailing = { QuietIcon(YoinSymbols.ChevronRight) },
        )

        AccountAction.SwitchAccount -> SettingsItem(
            icon = YoinSymbols.Person,
            title = stringResource(R.string.chatgpt_switch_account),
            onClick = { links.signIn(ChatGptSignIn.AnotherAccount) },
            trailing = { QuietIcon(YoinSymbols.Launch) },
        )

        AccountAction.ManageUsage -> ManageUsageItem(links)

        AccountAction.SignInAgain -> SettingsItem(
            icon = YoinSymbols.Refresh,
            title = stringResource(R.string.chatgpt_sign_in_again),
            onClick = { links.signIn(ChatGptSignIn.Account) },
            trailing = { QuietIcon(YoinSymbols.Launch) },
        )

        AccountAction.SignOut -> SettingsItem(
            icon = YoinSymbols.Logout,
            title = stringResource(R.string.chatgpt_sign_out),
            contentColor = danger,
            onClick = actions::signOutOfChatGpt,
        )
    }
}

/** ChatGPT's own usage page, in the browser. */
@Composable
internal fun ManageUsageItem(links: AiSettingsLinks) = SettingsItem(
    icon = YoinSymbols.Poll,
    title = stringResource(R.string.chatgpt_manage_usage),
    onClick = { links.openUrl(ChatGptConnection.USAGE_URL) },
    trailing = { QuietIcon(YoinSymbols.Launch) },
)

@Composable
internal fun QuietIcon(icon: ImageVector) = Icon(
    imageVector = icon,
    contentDescription = null,
    tint = MaterialTheme.colorScheme.onSurfaceVariant,
    modifier = Modifier.size(20.dp),
)

/** Once, after the first sign-in with plan use: whose allowance Yoin's requests count against. */
@Composable
internal fun ChatGptWelcome(onDone: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDone,
        icon = { AiServiceMark(AiProvider.ChatGpt) },
        title = { Text(stringResource(R.string.chatgpt_welcome_title), textAlign = TextAlign.Center) },
        text = { Text(stringResource(R.string.chatgpt_welcome_text)) },
        confirmButton = {
            YoinButton(onClick = onDone, modifier = Modifier.handPointer()) {
                Text(stringResource(R.string.chatgpt_welcome_ok))
            }
        },
    )
}
