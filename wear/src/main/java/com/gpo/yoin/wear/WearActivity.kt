package com.gpo.yoin.wear

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.mutableIntStateOf
import com.gpo.yoin.wear.ongoing.PhoneChip
import com.gpo.yoin.wear.ui.YoinWearApp

/**
 * Yoin on Wear OS (docs/wear.md): one Activity, Compose for Wear OS Material 3. Opened onto the player page by
 * the Yoin chip ([PhoneChip.ACTION_OPEN_PLAYER]) and, Wear OS 7.1+, by the system for the phone's bridged Yoin
 * session ([PhoneChip.ACTION_REMOTE_MEDIA]).
 */
class WearActivity : ComponentActivity() {
    /** Bumped by every intent that asks for the player; the app turns to it. */
    private val openPlayer = mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) handle(intent)
        setContent { YoinWearApp(openPlayer = openPlayer.intValue) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handle(intent)
    }

    private fun handle(intent: Intent?) {
        if (intent?.action == PhoneChip.ACTION_OPEN_PLAYER || intent?.action == PhoneChip.ACTION_REMOTE_MEDIA) {
            openPlayer.intValue++
        }
    }
}
