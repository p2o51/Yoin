package com.gpo.yoin.ui.newname

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.coerceIn
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import com.gpo.yoin.R
import com.gpo.yoin.YoinActivityRoot
import com.gpo.yoin.enableYoinEdgeToEdge
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.ExpressivePageBackground
import com.gpo.yoin.ui.component.SeamTop
import com.gpo.yoin.ui.component.YoinButton
import com.gpo.yoin.ui.component.handPointer
import com.gpo.yoin.ui.component.seamDissolve
import com.gpo.yoin.ui.component.seamDissolveViewport
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.experience.topBarsPadding

/**
 * C (YOI-146): naming on a page of its own, after Apple Music's: the cover the name makes on top, the title
 * under it, ✕ and 创建 in the page's top row. A plain Activity (native cross-Activity predictive back, Pattern A,
 * like Settings' pages); it only returns the name, and the caller creates the playlist / Blend as the dialog
 * did ([NewNameContract]).
 */
class NewNameActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableYoinEdgeToEdge()
        val kind = intent.getStringExtra(EXTRA_KIND)
            ?.let { raw -> NewNameKind.entries.firstOrNull { it.name == raw } }
            ?: NewNameKind.Playlist
        setContent {
            YoinActivityRoot {
                NewNamePage(
                    kind = kind,
                    onCancel = ::finish,
                    onCreate = { name ->
                        setResult(Activity.RESULT_OK, Intent().putExtra(EXTRA_NAME, name))
                        finish()
                    },
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }

    internal companion object {
        const val EXTRA_KIND = "kind"
        const val EXTRA_NAME = "name"
    }
}

/** Opens [NewNameActivity] for a kind; the result is the trimmed name, or null when it was left. */
internal object NewNameContract : ActivityResultContract<NewNameKind, String?>() {
    override fun createIntent(context: Context, input: NewNameKind): Intent =
        Intent(context, NewNameActivity::class.java).putExtra(NewNameActivity.EXTRA_KIND, input.name)

    override fun parseResult(resultCode: Int, intent: Intent?): String? =
        intent?.getStringExtra(NewNameActivity.EXTRA_NAME)
            ?.trim()
            ?.takeIf { resultCode == Activity.RESULT_OK && it.isNotEmpty() }
}

@Composable
internal fun NewNamePage(
    kind: NewNameKind,
    onCancel: () -> Unit,
    onCreate: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = rememberYoinHaptics()
    var name by rememberSaveable { mutableStateOf("") }
    val trimmed = name.trim()
    val focus = remember { FocusRequester() }
    val scroll = rememberScrollState()
    fun create() {
        if (trimmed.isEmpty()) return
        haptics.performConfirm()
        onCreate(trimmed)
    }
    ExpressivePageBackground(modifier = modifier) {
        Column(Modifier.fillMaxSize().topBarsPadding().navigationBarsPadding().imePadding()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 4.dp, end = 16.dp, top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = {
                        haptics.performTick()
                        onCancel()
                    },
                    modifier = Modifier.handPointer(),
                ) {
                    Icon(
                        YoinSymbols.Close,
                        contentDescription = stringResource(R.string.library_playlist_cancel),
                        tint = MaterialTheme.colorScheme.onSurface,
                    )
                }
                Spacer(Modifier.weight(1f))
                YoinButton(
                    onClick = ::create,
                    enabled = trimmed.isNotEmpty(),
                    modifier = Modifier.handPointer(enabled = trimmed.isNotEmpty()),
                ) {
                    Text(stringResource(kind.createRes), style = MaterialTheme.typography.titleSmall)
                }
            }
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                // The cover takes what the page can spare: big on a tablet, smaller once the keyboard is up.
                val viewport = maxHeight
                val cover = min(maxWidth - 48.dp, viewport * 0.5f).coerceIn(NewNamePageCoverMin, NewNamePageCoverMax)
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .seamDissolveViewport(top = SeamTop.Chrome) { scroll.value.toFloat() }
                        .verticalScroll(scroll),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = viewport)
                            .padding(horizontal = 24.dp, vertical = 16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(28.dp, Alignment.CenterVertically),
                    ) {
                        NewNameCover(name = name, kind = kind, modifier = Modifier.size(cover).seamDissolve())
                        NewNameTitleField(
                            value = name,
                            onValueChange = { name = it },
                            placeholder = stringResource(kind.titleRes),
                            style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Medium),
                            onDone = ::create,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.widthIn(max = NewNamePageTitleMax).fillMaxWidth().focusRequester(focus),
                        )
                    }
                }
            }
        }
    }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
}

private val NewNamePageCoverMin = 120.dp
private val NewNamePageCoverMax = 280.dp
private val NewNamePageTitleMax = 480.dp
