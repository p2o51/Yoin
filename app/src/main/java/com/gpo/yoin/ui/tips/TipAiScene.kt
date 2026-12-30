package com.gpo.yoin.ui.tips

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.data.remote.ai.AiProvider
import com.gpo.yoin.data.remote.ai.AiProviderPrefs
import com.gpo.yoin.data.remote.ai.AiTier
import com.gpo.yoin.ui.settings.SettingsHeadline
import com.gpo.yoin.ui.settings.SettingsPageBackground
import com.gpo.yoin.ui.settings.ai.AiServicesPageBody
import com.gpo.yoin.ui.settings.ai.AiSettingsLinks
import com.gpo.yoin.ui.settings.ai.AiSettingsPageBody
import com.gpo.yoin.ui.settings.ai.AiSettingsState
import com.gpo.yoin.ui.settings.ai.AiSettingsStateActions
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import kotlinx.coroutines.delay

/**
 * Online AI (owner 2026-11-12, AI settings v2; its services in a list of their own since YOI-236): Settings › Smart
 * assist › Online AI in the little phone, the real pages. The dot taps the service in use, picks DeepSeek in the list,
 * goes back and picks the Best tier, then goes down to Try a song. The demo keeps its choices to itself: it never
 * changes the real ones, opens no link, and its fields take no typing.
 */
@Composable
internal fun AiServicesDemo(playing: Boolean) {
    val state = remember { mutableStateOf(demoSettings()) }
    val actions = remember { AiSettingsStateActions(state) }
    val links = remember { AiSettingsLinks() }
    var listOpen by remember { mutableStateOf(false) }
    val scroll = rememberScrollState()
    DemoPhone(playing = playing, script = {
        state.value = demoSettings()
        listOpen = false
        scroll.scrollTo(0)
        delay(700)
        moveTo("ai-change")
        delay(250)
        tap { listOpen = true }
        delay(700)
        moveTo("ai-service-${AiProvider.DeepSeek.name}")
        delay(250)
        tap { actions.setProvider(AiProvider.DeepSeek) }
        delay(700)
        listOpen = false
        delay(500)
        moveTo("ai-tier-${AiTier.Best.name}")
        delay(250)
        tap { actions.setTier(AiTier.Best) }
        lift()
        delay(900)
        scroll.animateScrollTo(scroll.maxValue, tween(900))
        moveTo("ai-try")
        delay(250)
        tap {}
        lift()
        delay(1_200)
        scroll.animateScrollTo(0, tween(900))
        delay(300)
    }) {
        SettingsPageBackground(modifier = Modifier.fillMaxSize()) {
            AnimatedContent(
                targetState = listOpen,
                transitionSpec = {
                    YoinMotion.fadeIn(role = YoinMotionRole.Standard) togetherWith
                        YoinMotion.fadeOut(role = YoinMotionRole.Standard)
                },
                label = "aiDemoPage",
            ) { list ->
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .then(if (list) Modifier else Modifier.verticalScroll(scroll))
                        // The fields are there to be seen: no focus, so no keyboard comes up over the tip.
                        .focusProperties { canFocus = false }
                        .padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
                ) {
                    if (list) {
                        SettingsHeadline(title = stringResource(R.string.ai_services_title))
                        AiServicesPageBody(
                            state = state.value,
                            actions = actions,
                            links = links,
                            radioModifier = { Modifier.demoTarget("ai-service-${it.name}") },
                        )
                    } else {
                        SettingsHeadline(title = stringResource(R.string.assist_ai_service_title))
                        AiSettingsPageBody(
                            state = state.value,
                            actions = actions,
                            links = links,
                            changeModifier = Modifier.demoTarget("ai-change"),
                            tierModifier = { tier -> Modifier.demoTarget("ai-tier-${tier.name}") },
                            tryModifier = Modifier.demoTarget("ai-try"),
                        )
                    }
                }
            }
        }
    }
}

/** Two services with a key, so that there is one to change to. The keys are never shown and lead nowhere. */
private fun demoSettings() = AiSettingsState(AiProviderPrefs(deepSeekKey = "demo"), geminiKey = "demo")
