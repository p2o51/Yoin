package com.gpo.yoin.wear

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.gpo.yoin.wear.ui.YoinWearApp

/** Yoin on Wear OS (docs/wear.md): one Activity, Compose for Wear OS Material 3. */
class WearActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { YoinWearApp() }
    }
}
