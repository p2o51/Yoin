package com.gpo.yoin.data.recognition.shazam

import android.content.Context
import com.gpo.yoin.data.recognition.AudioFileRecognizer
import com.gpo.yoin.data.recognition.SongRecognizer

/**
 * The stand-in built when Apple's ShazamKit AAR isn't in app/libs (app/build.gradle.kts, `shazamKitAar`): no
 * recognizer, so the Inbox never offers 听歌识曲. The real one is src/shazamkit/; see app/libs/README-shazamkit.md.
 */
object ShazamKitRecognizers {
    const val COMPILED: Boolean = false

    @Suppress("UNUSED_PARAMETER")
    fun create(context: Context, developerToken: suspend () -> String): SongRecognizer? = null

    @Suppress("UNUSED_PARAMETER")
    fun createFile(context: Context, developerToken: suspend () -> String): AudioFileRecognizer? = null
}
