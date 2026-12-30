@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.ui.library

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import com.gpo.yoin.AppContainer
import com.gpo.yoin.data.openin.OpenInAction
import com.gpo.yoin.data.openin.OpenInPrompt
import com.gpo.yoin.data.openin.OpenInWay
import com.gpo.yoin.ui.openin.OpenInCard
import com.gpo.yoin.ui.openin.rememberOpenInCardInbox

/**
 * The Open in Yoin card over the search surface, for the link typed into it when search can neither open it nor find it
 * by its words. It is there for as long as [query] is what it answers ([OpenInPrompt.pastedQuery]); other words take it
 * away.
 *
 * [onAccept] runs once a choice is made; `opens` is whether it opens a page in Yoin, which search is left for.
 * [onClose] runs once it is closed, or its Inbox receipt has had its time: the field is emptied with it.
 */
@Composable
internal fun librarySearchLinkCard(
    container: AppContainer,
    query: String,
    onAccept: (opens: Boolean) -> Unit,
    onClose: () -> Unit,
): @Composable (Modifier) -> Unit {
    val openIn = container.openInCoordinator
    LaunchedEffect(openIn, query) {
        val pasted = openIn.prompt.value?.pastedQuery
        if (pasted != null && pasted != query) openIn.dismiss()
    }
    return { modifier ->
        val prompt by openIn.prompt.collectAsState()
        val activeSource by container.profileManager.activeSource.collectAsState()
        val shown = prompt?.takeIf { it.pastedQuery == query }
        OpenInCard(
            prompt = shown,
            onAccept = {
                openIn.accept()
                onAccept(shown?.action == OpenInAction.Open && shown.way != OpenInWay.SharedPlaylist)
            },
            onAcceptProfile = { profileId ->
                openIn.acceptProfile(profileId)
                onAccept(shown?.accounts?.firstOrNull { it.profileId == profileId }?.directOpen == true)
            },
            onDismiss = {
                openIn.dismiss()
                if (shown != null) onClose()
            },
            currentProvider = activeSource?.id,
            modifier = modifier,
            inbox = rememberOpenInCardInbox(container.openInInbox),
        )
    }
}
