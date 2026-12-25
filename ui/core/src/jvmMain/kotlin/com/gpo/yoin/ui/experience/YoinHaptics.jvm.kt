package com.gpo.yoin.ui.experience

import androidx.compose.runtime.Composable

private object SilentHaptics : YoinHaptics

/** A Mac or a PC has nothing to vibrate. */
@Composable
actual fun rememberYoinHaptics(): YoinHaptics = SilentHaptics
