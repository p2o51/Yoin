package com.gpo.yoin.desktop.sync

import com.gpo.yoin.desktop.data.LocalStore
import com.gpo.yoin.desktop.data.SongAboutRecord
import com.gpo.yoin.shared.sync.ApplyOutcome
import com.gpo.yoin.shared.sync.DomainRow
import com.gpo.yoin.shared.sync.SkipReason
import com.gpo.yoin.shared.sync.SyncAdapter
import com.gpo.yoin.shared.sync.SyncFormat
import com.gpo.yoin.shared.sync.adapters.SongAboutRow
import com.gpo.yoin.shared.sync.adapters.SongAboutSyncAdapter
import com.gpo.yoin.shared.sync.adapters.SyncDomain
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Songs' About from the phone (`song_about`), kept on the desktop to show under a song's About and to share as an image,
 * read only (the [MacAlbumAboutSyncAdapter] pattern).
 *
 * Each call goes through :shared's [SongAboutSyncAdapter] over a view of the store in the record's own language
 * ([LanguageDomain]), so the records are Android's field for field. Android applies only records in its AI language and
 * the desktop has no AI language, so every language is kept as written ([com.gpo.yoin.desktop.data.forSong] shows one).
 * The listener's own rows travel under "*" and are kept the same way. Rows are re-read exactly as applied, so the
 * desktop never writes a new version of the phone's text; deletes don't propagate (as on Android).
 */
class MacSongAboutSyncAdapter(
    private val store: LocalStore,
    private val base: SyncDomain,
) : SyncAdapter by SongAboutSyncAdapter(base) {
    private fun shared(language: String) = SongAboutSyncAdapter(LanguageDomain(language))

    /**
     * Every row, each under the language it was filed with. A listener's own row (`*`) is read back through a domain
     * in some AI language (its stamp is `*` whatever the language), so only the AI languages are walked for those.
     */
    override suspend fun readAll(localProfileId: String?): List<DomainRow> {
        val languages = store.data.value.songAbouts.map { it.language }.filter { it != ANY }.distinct()
        val walk = languages.ifEmpty { listOf(FALLBACK) }
        return walk.flatMapIndexed { i, language ->
            // The own rows show in every language's view: read them through the first one only.
            shared(language).readAll(localProfileId).let { rows -> if (i == 0) rows else rows.filterNot { it.key.startsWith(ANY + SyncFormat.KEY_SEPARATOR) } }
        }.distinctBy { it.key }
    }

    override suspend fun apply(
        localProfileId: String?,
        key: String,
        payload: JsonObject,
        versionTs: Long,
        expectedLocalHash: String?,
    ): ApplyOutcome {
        val language = (payload[LANGUAGE] as? JsonPrimitive)?.takeIf { it.isString }?.content
            ?: return ApplyOutcome.Skipped(SkipReason.UNSUPPORTED, null)
        // An own row is stamped "*": any AI language's view applies it (it files it under "*").
        val view = if (language == ANY) FALLBACK else language
        return shared(view).apply(localProfileId, key, payload, versionTs, expectedLocalHash)
    }

    override suspend fun delete(localProfileId: String?, key: String, expectedLocalHash: String?): ApplyOutcome =
        ApplyOutcome.Skipped(SkipReason.POLICY, expectedLocalHash)

    /** The store as a device reading [language] sees it (the shared adapter's domain); own rows ride along under "*". */
    private inner class LanguageDomain(private val language: String) : SyncDomain by base {
        override fun aboutLanguage(): String = language

        private fun visible(r: SongAboutRecord) = r.language == language || r.language == ANY

        override fun songAbouts(): List<SongAboutRow> = store.data.value.songAbouts.filter(::visible).map { it.toRow() }

        override fun songAbout(titleKey: String, artistKey: String, albumKey: String, kind: String, entryKey: String): SongAboutRow? {
            val filed = if (kind == KIND_OWN) ANY else language
            return store.data.value.songAbouts.firstOrNull { it.id == listOf(filed, titleKey, artistKey, albumKey, kind, entryKey) }?.toRow()
        }

        override fun putSongAbout(row: SongAboutRow): Boolean {
            val record = SongAboutRecord(
                if (row.kind == KIND_OWN) ANY else language,
                row.titleKey, row.artistKey, row.albumKey, row.titleDisplay, row.artistDisplay, row.albumDisplay,
                row.kind, row.entryKey, row.promptText, row.titleText, row.answerText, row.createdAt, row.updatedAt,
            )
            store.update { d -> d.copy(songAbouts = d.songAbouts.filterNot { it.id == record.id } + record) }
            return true
        }

        override fun songAboutEntryCount(): Int = store.data.value.songAbouts.size
    }

    private fun SongAboutRecord.toRow() = SongAboutRow(
        titleKey, artistKey, albumKey, titleDisplay, artistDisplay, albumDisplay, kind, entryKey, promptText, titleText, answerText,
        createdAt, updatedAt,
    )

    private companion object {
        const val LANGUAGE = "targetLanguage"
        const val KIND_OWN = "own"
        const val ANY = "*"

        /** The view own rows are read and applied through when no AI row is kept yet (any language reads them alike). */
        const val FALLBACK = "en"
    }
}
