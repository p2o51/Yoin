package com.gpo.yoin.shared.share

import com.gpo.yoin.shared.theme.ExpressiveRoles
import contrast.Contrast
import utils.ColorUtils
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * A Story's brand row sits on the backdrop, not on the card (51, 2026-12-21): its ink ([YoinShareCards.onBackdrop])
 * reads on every tone's backdrop, in both themes and across cover palettes. 3:1 is WCAG's bar for large text and
 * graphics (the 潮汐码 is a graphic; its reader wants the contrast too).
 */
class ShareBackdropInkTest {

    private val seeds = listOf(0xFF6750A4, 0xFFE0B419, 0xFFD0478F, 0xFF2F5FD0, 0xFFE0702E, 0xFF3A7D44, 0xFF808080).map { it.toInt() }

    private fun resolve(roles: Map<String, Int>, ink: ShareInk): Int {
        val base = when (ink.source) {
            ShareInkSource.White -> 0xFFFFFFFF.toInt()
            else -> roles.getValue(ink.source.name.replaceFirstChar(Char::lowercase))
        }
        return ink.tone?.let { YoinShareCards.retone(base, it) } ?: base
    }

    @Test
    fun should_readOnEveryBackdrop_when_theBrandMovesOffTheCard() {
        var worst = Double.MAX_VALUE
        var worstAt = ""
        for (seed in seeds) {
            for (dark in listOf(false, true)) {
                val roles = ExpressiveRoles.argbRoles(seed, dark)
                for (role in ShareRole.entries) {
                    for (tone in ShareTone.entries) {
                        val backdrop = resolve(roles, YoinShareCards.toneColors(tone, role).backdrop)
                        val ink = resolve(roles, YoinShareCards.onBackdrop(tone, role))
                        val ratio = Contrast.ratioOfTones(ColorUtils.lstarFromArgb(ink), ColorUtils.lstarFromArgb(backdrop))
                        if (ratio < worst) {
                            worst = ratio
                            worstAt = "seed ${seed.toUInt().toString(16)} dark=$dark $role $tone"
                        }
                    }
                }
            }
        }
        assertTrue(worst >= 3.0, "brand row contrast $worst at $worstAt")
    }
}
