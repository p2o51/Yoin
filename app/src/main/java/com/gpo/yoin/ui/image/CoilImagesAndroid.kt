package com.gpo.yoin.ui.image

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import coil3.compose.AsyncImage
import coil3.decode.DataSource
import coil3.request.ImageRequest
import coil3.request.crossfade

/** [CoilImages.Picture]'s request: one built the same way ahead of time leaves the decoded cover in its memory cache. */
internal fun artworkRequest(context: Context, model: String, requestSize: Int?): ImageRequest =
    ImageRequest.Builder(context).data(model).crossfade(false).apply {
        if (requestSize != null) {
            size(requestSize, requestSize)
            memoryCacheKey("$model#$requestSize")
        }
    }.build()

/** Android's pictures: Coil, through the app's one loader (YoinApplication). */
internal object CoilImages : YoinImages {
    @Composable
    override fun Picture(
        url: String,
        contentDescription: String?,
        modifier: Modifier,
        contentScale: ContentScale,
        filterQuality: FilterQuality,
        sizePx: Int?,
        onLoaded: ((LoadedPicture) -> Unit)?,
        onError: ((Throwable) -> Unit)?,
    ) {
        val context = LocalContext.current
        val request = remember(context, url, sizePx) { artworkRequest(context, url, sizePx) }
        AsyncImage(
            model = request,
            contentDescription = contentDescription,
            contentScale = contentScale,
            filterQuality = filterQuality,
            onSuccess = onLoaded?.let { report ->
                { report(LoadedPicture(it.painter, fromMemory = it.result.dataSource == DataSource.MEMORY_CACHE)) }
            },
            onError = onError?.let { report -> { report(it.result.throwable) } },
            modifier = modifier,
        )
    }
}
