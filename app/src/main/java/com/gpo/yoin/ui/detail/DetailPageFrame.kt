@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.ui.detail

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * A page with no bar of its own in the detail pages' motion: it comes in and goes back as they do, out of the piece it
 * was opened from and into it again. [content] is given the page's own way back.
 */
@Composable
internal fun DetailPageFrame(onLeave: () -> Unit, content: @Composable (onBack: () -> Unit) -> Unit) {
    val back = rememberDetailBackCollapse(onBack = onLeave)
    val intro = rememberDetailEnterIntro(barHandoff = false, visualReady = true, back = back)
    Box(Modifier.fillMaxSize().then(rememberDetailMotionFrameRateModifier(back, intro))) {
        if (intro.pageVisible) {
            DetailEnterPageMountEffect(intro)
            Box(Modifier.fillMaxSize().detailBackCollapseTransform(back).detailEnterIntroTransform(intro)) { content(back::requestBack) }
        }
    }
}
