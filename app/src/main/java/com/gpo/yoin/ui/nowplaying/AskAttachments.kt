package com.gpo.yoin.ui.nowplaying

import com.gpo.yoin.data.local.SongNote
import com.gpo.yoin.data.remote.AskContext
import com.gpo.yoin.data.remote.AskLyricLine
import com.gpo.yoin.data.remote.AskLyrics
import com.gpo.yoin.data.remote.AskNote

/** What the Ask card's @ button can attach to a question (YOI-94). */
enum class AskAttachment { Lyrics, Notes }

/**
 * What this song has to attach: lyrics only when it has some (a song without lyrics never offers them),
 * notes only when the listener wrote any.
 */
internal fun askAttachable(lyrics: List<LyricLine>, notes: List<SongNote>): Set<AskAttachment> = buildSet {
    if (lyrics.any { it.text.isNotBlank() }) add(AskAttachment.Lyrics)
    if (notes.any { it.content.isNotBlank() }) add(AskAttachment.Notes)
}

/** The [AskContext] for [attached], read when the question is sent (so the lyrics mark the line playing then). */
internal fun askContextOf(
    attached: Set<AskAttachment>,
    lyrics: List<LyricLine>,
    notes: List<SongNote>,
    positionMs: Long,
): AskContext = AskContext(
    lyrics = if (AskAttachment.Lyrics in attached && lyrics.isNotEmpty()) {
        AskLyrics(
            lines = lyrics.map { AskLyricLine(startMs = it.startMs, text = it.text) },
            positionMs = positionMs,
        )
    } else {
        null
    },
    notes = if (AskAttachment.Notes in attached) {
        notes.map { AskNote(text = it.content, positionMs = it.positionMs, updatedAt = it.updatedAt) }
    } else {
        emptyList()
    },
)
