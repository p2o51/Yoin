package com.gpo.yoin.ui.component

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import com.gpo.yoin.shared.share.ShareSong
import com.gpo.yoin.shared.tidecode.ShareCodeSource
import kotlinx.coroutines.flow.first

/**
 * The code an open share sheet's image prints for [song]: at once when it is known, else as soon as it is found ([source] looks
 * it up while the image shows the mark). It comes in only while [free]: an image being saved or shared, or just
 * saved, stays the one on show.
 */
@Composable
fun shareTideCode(source: ShareCodeSource?, song: ShareSong, free: () -> Boolean): Long? {
    if (source == null) return null
    val isFree by rememberUpdatedState(free)
    var code by remember(source, song) { mutableStateOf(source.known(song)) }
    LaunchedEffect(source, song) {
        if (code != null) return@LaunchedEffect
        val found = source.codeFor(song) ?: return@LaunchedEffect
        snapshotFlow { isFree() }.first { it }
        code = found
    }
    return code
}
