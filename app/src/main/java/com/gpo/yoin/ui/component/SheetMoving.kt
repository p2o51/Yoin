package com.gpo.yoin.ui.component

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SheetState

/**
 * True while the sheet is on its way up or down (or not up yet). Its content takes a new height in one step then:
 * a height that changes every frame moves the place the sheet is going to every frame, and it stops where it is
 * until the height has settled.
 */
@OptIn(ExperimentalMaterial3Api::class)
internal val SheetState.moving: Boolean get() = isAnimationRunning || !isVisible
