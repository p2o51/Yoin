package com.gpo.yoin.ui.tips

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import com.gpo.yoin.ui.navigation.back.BackMotionTokens
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import com.gpo.yoin.ui.theme.YoinMotionSpeed

/**
 * A page and the one it opens, on the demo phone: pages that are windows of their own in the app (All Memories, a
 * Settings page) open and go back as the system moves a window (YoinMotion.crossActivitySlideIn, as the detail
 * column does): the new page rides in over the one beneath; going back it shrinks away and that one rides back.
 */
@Composable
internal fun DemoPagePush(opened: Boolean, page: @Composable () -> Unit, under: @Composable () -> Unit) {
    val offset = with(LocalDensity.current) { BackMotionTokens.EnteringStartOffset.roundToPx() }
    AnimatedContent(
        targetState = opened,
        transitionSpec = {
            val motion = if (targetState) {
                (YoinMotion.crossActivitySlideIn(offset) + YoinMotion.fadeIn(YoinMotionRole.Standard, YoinMotionSpeed.Fast)) togetherWith
                    YoinMotion.crossActivitySlideOut(-offset)
            } else {
                YoinMotion.crossActivitySlideIn(-offset) togetherWith
                    (
                        YoinMotion.scaleOut(
                            role = YoinMotionRole.Standard,
                            targetScale = BackMotionTokens.PopPageScaleTarget,
                        ) + YoinMotion.fadeOut(role = YoinMotionRole.Standard)
                        )
            }
            motion.apply { targetContentZIndex = if (targetState) 1f else 0f }
        },
        label = "demoPagePush",
        modifier = Modifier.fillMaxSize(),
    ) { onPage -> if (onPage) page() else under() }
}
