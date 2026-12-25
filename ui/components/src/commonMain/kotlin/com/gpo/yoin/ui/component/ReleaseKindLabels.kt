package com.gpo.yoin.ui.component

import androidx.compose.runtime.Composable
import com.gpo.yoin.shared.release.ReleaseType
import com.gpo.yoin.shared.release.YoinReleaseMarks
import com.gpo.yoin.ui.text.UiText
import com.gpo.yoin.ui.text.uiText

/** A release's kind as a word ("Album", "EP", "Single", "Compilation"); null when unknown. */
@Composable
fun releaseKindLabel(type: ReleaseType?): String? = when (type) {
    ReleaseType.Album -> uiText(UiText.release_kind_album)
    ReleaseType.EP -> uiText(UiText.release_kind_ep)
    ReleaseType.Single -> uiText(UiText.release_kind_single)
    ReleaseType.Compilation -> uiText(UiText.release_kind_compilation)
    null -> null
}

/** The kind worth a tag on a cover: an EP or a single (an album is the default; a compilation says so in Library's filter). */
@Composable
fun coverKindTag(type: ReleaseType?): String? =
    if (YoinReleaseMarks.showsKindTag(type)) releaseKindLabel(type) else null

/**
 * [name] without Apple Music's " - EP" / " - Single" when the cover already says so ([coverKindTag]),
 * so the kind isn't said twice; [name] unchanged otherwise.
 */
fun nameWithoutKindSuffix(name: String, type: ReleaseType?): String =
    YoinReleaseMarks.nameWithoutKindSuffix(name, type)
