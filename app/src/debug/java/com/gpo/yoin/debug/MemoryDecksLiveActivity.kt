package com.gpo.yoin.debug

import android.content.Context
import android.content.res.Configuration
import android.os.Bundle
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.gpo.yoin.enableYoinEdgeToEdge
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.MotionProfile
import com.gpo.yoin.ui.memories.decks.MemoryCardSet
import com.gpo.yoin.ui.memories.decks.MemoryCardSamples
import com.gpo.yoin.ui.memories.decks.MemoryDecksPage
import com.gpo.yoin.ui.theme.YoinTheme
import java.io.File
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * YOI-96: All Memories as month decks (the shipping page, [MemoryDecksPage]) on a sample listener, with the real gestures
 * (scroll the list, tap a deck to open it, snap through the stream, pull past the last card or press back to
 * fold). Debug only, no account, no network. Launch:
 *   adb shell am start -n com.gpo.yoin/com.gpo.yoin.debug.MemoryDecksLiveActivity
 *
 * Covers are not in the repo: push `<name>-512.png` (the names in MemoryCardSamples) to
 * /sdcard/Android/data/com.gpo.yoin/files/yoi96-covers/ first; without them the cards draw on their fallback
 * colour. The page is Chinese (the decks' labels are) and full screen, so the recording is the page alone.
 * `--ez touches true` draws the finger (the system's show-touches skips injected `input` events, so a screen
 * recording driven by adb would otherwise show none). `--es focus <card key>` opens on that card as the Memories
 * widget does (its deck open at it), e.g. `--es focus 'me|subsonic|al-tuno'`. `--ez urls true` hands the page cover
 * paths only, no decoded bitmaps, as the live page has them (the image loader draws every cover and thumbnail).
 */
class MemoryDecksLiveActivity : ComponentActivity() {
    private var previousLocale: Locale? = null
    private var showTouches = false
    private val finger = mutableStateOf<Offset?>(null)
    private val fingerDown = mutableStateOf(false)

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (showTouches) {
            when (ev.actionMasked) {
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> fingerDown.value = false
                else -> {
                    finger.value = Offset(ev.x, ev.y)
                    fingerDown.value = true
                }
            }
        }
        return super.dispatchTouchEvent(ev)
    }

    override fun attachBaseContext(newBase: Context) {
        val config = Configuration(newBase.resources.configuration).apply { setLocale(Locale.SIMPLIFIED_CHINESE) }
        super.attachBaseContext(newBase.createConfigurationContext(config))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // the card's day labels read Locale.getDefault(); put it back when the page goes
        previousLocale = Locale.getDefault()
        Locale.setDefault(Locale.SIMPLIFIED_CHINESE)
        enableYoinEdgeToEdge()
        WindowCompat.getInsetsController(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        showTouches = intent.getBooleanExtra("touches", false)
        val focus = intent.getStringExtra("focus")
        val urlsOnly = intent.getBooleanExtra("urls", false)
        val covers = File(getExternalFilesDir(null), "yoi96-covers")
        setContent {
            var deck by remember { mutableStateOf<MemoryCardSet?>(null) }
            LaunchedEffect(Unit) {
                deck = withContext(Dispatchers.Default) { MemoryCardSamples.deck(covers, serifDir = null, urlsOnly = urlsOnly) }
            }
            CompositionLocalProvider(LocalMotionProfile provides MotionProfile.Full) {
                YoinTheme {
                    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
                        deck?.let { MemoryDecksPage(it, onBack = ::finish, onOpenCard = {}, focusKey = focus) }
                        if (showTouches) Finger(finger.value, fingerDown.value)
                    }
                }
            }
        }
    }

    override fun onDestroy() {
        previousLocale?.let(Locale::setDefault)
        super.onDestroy()
    }
}

/** Where the finger is: a soft disc that lets go with a short fade. */
@Composable
private fun Finger(at: Offset?, down: Boolean) {
    val alpha by animateFloatAsState(if (down) 1f else 0f, tween(if (down) 60 else 220), label = "finger")
    if (at == null || alpha == 0f) return
    Canvas(Modifier.fillMaxSize()) {
        val r = 26.dp.toPx()
        drawCircle(Color.White.copy(alpha = 0.38f * alpha), r, at)
        drawCircle(Color.Black.copy(alpha = 0.25f * alpha), r, at, style = Stroke(1.5.dp.toPx()))
    }
}
