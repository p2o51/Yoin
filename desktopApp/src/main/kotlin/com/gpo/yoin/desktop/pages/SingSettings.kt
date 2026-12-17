package com.gpo.yoin.desktop.pages

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.offline.sizeLabel
import com.gpo.yoin.desktop.res.Res
import com.gpo.yoin.desktop.res.settings_sing_cache
import com.gpo.yoin.desktop.res.settings_sing_cache_clear
import com.gpo.yoin.desktop.res.settings_sing_cache_cleared
import com.gpo.yoin.desktop.res.settings_sing_cache_note
import com.gpo.yoin.desktop.shell.YoinOutlinedButton
import com.gpo.yoin.desktop.shell.handCursor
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
    Column(Modifier.testTag(SingSettingsTags.CACHE), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(Res.string.settings_sing_cache), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
            if (bytes >= 0) {
                Text(sizeLabel(bytes), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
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
        Text(
            stringResource(Res.string.settings_sing_cache_note), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.widthIn(max = 560.dp).padding(bottom = 2.dp),
        )
    }
}
