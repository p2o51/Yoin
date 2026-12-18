package com.gpo.yoin.desktop.pages

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.offline.sizeLabel
import com.gpo.yoin.desktop.res.Res
import com.gpo.yoin.desktop.res.settings_sing_cache
import com.gpo.yoin.desktop.res.settings_sing_cache_clear
import com.gpo.yoin.desktop.res.settings_sing_cache_cleared
import com.gpo.yoin.desktop.shell.YoinOutlinedButton
import com.gpo.yoin.desktop.shell.handCursor
import com.gpo.yoin.symbols.YoinSymbols
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

object SingSettingsTags {
    const val CACHE = "settings.sing.cache"
    const val CLEAR = "settings.sing.cache.clear"
}

/**
 * Settings › Playback › Sing cache (the Mac): the separated vocals kept on this Mac (LRU, 1 GB at most) and Clear. Not
 * shown where there's no Sing (Windows).
 */
@Composable
fun SingCacheSetting(app: YoinApp) {
    val sing = app.sing ?: return
    var bytes by remember { mutableLongStateOf(-1L) }
    var cleared by remember { mutableIntStateOf(0) }
    // Read again when Sing turns on or off (a song kept) and after Clear.
    LaunchedEffect(sing.enabled, sing.mode, cleared) {
        bytes = withContext(Dispatchers.IO) { sing.cacheBytes() }
    }
    com.gpo.yoin.desktop.shell.SettingsRow(
        stringResource(Res.string.settings_sing_cache), Modifier.testTag(SingSettingsTags.CACHE), icon = YoinSymbols.Mic,
        summary = if (bytes >= 0) sizeLabel(bytes) else null,
    ) {
        YoinOutlinedButton(
            onClick = {
                app.launch {
                    withContext(Dispatchers.IO) { sing.clearCache() }
                    cleared++
                    app.showSnack(getString(Res.string.settings_sing_cache_cleared))
                }
            },
            enabled = bytes > 0,
            modifier = Modifier.handCursor().testTag(SingSettingsTags.CLEAR),
        ) { Text(stringResource(Res.string.settings_sing_cache_clear)) }
    }
}
