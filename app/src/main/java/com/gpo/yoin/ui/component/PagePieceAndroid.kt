package com.gpo.yoin.ui.component

import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.gpo.yoin.ui.detail.findActivityOrNull

/** Called where a detail window is started: [intent]'s page takes the piece on offer. */
internal fun PagePieces.stamp(intent: Intent) {
    take()?.let { intent.putExtra(EXTRA_PIECE, it) }
}

/** The piece the page of [intent] grew out of; null for none (or a page made again after the app was gone). */
internal fun PagePieces.of(intent: Intent?): PagePiece? = intent?.getStringExtra(EXTRA_PIECE)?.let(::get)

/** The piece this window's page grew out of. */
@Composable
internal fun rememberWindowPiece(): PagePiece? {
    val context = LocalContext.current
    return remember { PagePieces.of(context.findActivityOrNull()?.intent) }
}

private const val EXTRA_PIECE = "pagePiece"
