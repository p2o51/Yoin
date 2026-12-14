package com.gpo.yoin.desktop.data

import com.gpo.yoin.desktop.sync.NoteKeys
import com.gpo.yoin.shared.albumabout.AlbumAboutContent
import com.gpo.yoin.shared.albumabout.AlbumAboutRow
import com.gpo.yoin.shared.albumabout.AlbumCreditItem
import com.gpo.yoin.shared.albumabout.YoinAlbumAbout

/**
 * What the album scrapbook's About shows on the Mac (Mac 0.8 WP6): the phone's synced About rows for the album
 * ([AlbumAboutRecord], read only) as :shared reads them ([YoinAlbumAbout.content]), and the credits line's items —
 * the service's own labels first, then the AI's credits ([YoinAlbumAbout.creditItems]). The service's own notes
 * (Apple Music's editorial notes, [serviceNotes]) stand before the AI's paragraph, as on Android (YOI-34); the Mac
 * writes no AI About itself (no AI provider on the Mac).
 *
 * Android keeps one AI language at a time; the Mac keeps every language it was sent. It shows the language of the
 * album's newest row (the one the phone wrote last, so a language switch on the phone is followed).
 */
data class AlbumAboutView(
    val content: AlbumAboutContent,
    val credits: List<AlbumCreditItem>,
    /** The language the rows shown were written in; null when the phone wrote nothing for this album. */
    val language: String?,
    /** The service's own notes on the album (Apple Music's editorial notes), shown instead of the AI's paragraph. */
    val serviceNotes: String? = null,
) {
    /** The paragraph the card shows: the service's notes first, else the AI's (Android `AlbumScrapbook`). */
    val blurb: String? get() = serviceNotes ?: content.blurb

    /** The paragraph is the service's own (no ✦: it isn't generated; the card names the service). */
    val fromService: Boolean get() = serviceNotes != null

    /** What the scrapbook shows of it, in Android's order (`AlbumScrapbook` › `AlbumAbout` piece). */
    val form: Form
        get() = when {
            blurb != null -> Form.CARD
            content.asks.isNotEmpty() -> Form.ASK
            content.generated -> Form.EMPTY
            else -> Form.NONE
        }

    /**
     * [CARD]: the paragraph (with the questions when opened); [ASK]: no paragraph, the newest question as its card;
     * [EMPTY]: asked and nothing came back (Android's dashed ✦ circle); [NONE]: the phone never asked (no piece).
     */
    enum class Form { CARD, ASK, EMPTY, NONE }

    companion object {
        /**
         * The About of the album with item key [albumKey] (`subsonic:album:<id>`, …) from [records], with the service's
         * [labels] and [releaseDate] for the credits line, and the service's [serviceNotes].
         */
        fun of(
            records: List<AlbumAboutRecord>,
            albumKey: String,
            labels: List<String>,
            releaseDate: String?,
            serviceNotes: String? = null,
        ): AlbumAboutView {
            val ref = NoteKeys.parseAlbum(albumKey)
            val mine = if (ref == null) emptyList() else records.filter { it.provider == ref.provider && it.albumId == ref.id }
            val language = mine.maxByOrNull { it.updatedAt }?.language
            val rows = mine.filter { it.language == language }.map {
                AlbumAboutRow(it.kind, it.entryKey, it.promptText, it.titleText, it.answerText, it.createdAt)
            }
            val content = YoinAlbumAbout.content(rows)
            val credits = YoinAlbumAbout.creditItems(labels, releaseDate, null, content.credits)
            return AlbumAboutView(content, credits, language, serviceNotes?.trim()?.takeIf(String::isNotEmpty))
        }
    }
}
