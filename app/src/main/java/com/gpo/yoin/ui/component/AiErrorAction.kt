package com.gpo.yoin.ui.component

import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import com.gpo.yoin.R
import com.gpo.yoin.data.remote.chatgpt.ChatGptConnection
import com.gpo.yoin.data.remote.chatgpt.ChatGptProblem

/**
 * The button beside an answer that didn't come: Settings for what is the matter with the ChatGPT account, its usage
 * page once the limit is reached, Retry for the rest and for every other service ([problem] null). [retryToo]: where
 * there is room, Retry stays beside the usage page, as only a new request finds out that the limit is over.
 */
@Composable
fun AiErrorAction(
    problem: ChatGptProblem?,
    onRetry: () -> Unit,
    onOpenSettings: () -> Unit,
    enabled: () -> Boolean = { true },
    colors: ButtonColors = ButtonDefaults.textButtonColors(),
    retryToo: Boolean = false,
) {
    val uriHandler = LocalUriHandler.current
    val remedy = problem.remedy
    TextButton(
        onClick = {
            if (enabled()) {
                when (remedy) {
                    ChatGptRemedy.Settings -> onOpenSettings()
                    // No app to open a link with must not take the page down.
                    ChatGptRemedy.ManageUsage -> runCatching { uriHandler.openUri(ChatGptConnection.USAGE_URL) }
                    ChatGptRemedy.Retry -> onRetry()
                }
            }
        },
        modifier = Modifier.handPointer(),
        colors = colors,
    ) {
        Text(
            stringResource(
                when (remedy) {
                    ChatGptRemedy.Settings -> R.string.cmp_song_info_settings
                    ChatGptRemedy.ManageUsage -> R.string.chatgpt_manage_usage
                    ChatGptRemedy.Retry -> R.string.cmp_song_info_retry
                },
            ),
        )
    }
    if (retryToo && remedy == ChatGptRemedy.ManageUsage) {
        TextButton(onClick = { if (enabled()) onRetry() }, modifier = Modifier.handPointer(), colors = colors) {
            Text(stringResource(R.string.cmp_song_info_retry))
        }
    }
}
