package com.gpo.yoin.desktop.sync

import com.gpo.yoin.desktop.data.AlbumAboutRecord
import com.gpo.yoin.desktop.data.LocalStore
import com.gpo.yoin.shared.sync.ApplyOutcome
import com.gpo.yoin.shared.sync.DomainRow
import com.gpo.yoin.shared.sync.SkipReason
import com.gpo.yoin.shared.sync.SyncAdapter
import com.gpo.yoin.shared.sync.adapters.AlbumAboutEntryRow
import com.gpo.yoin.shared.sync.adapters.AlbumAboutSyncAdapter
import com.gpo.yoin.shared.sync.adapters.SyncDomain
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Albums' About from the phone (`album_about`), kept on the Mac to show on the scrapbook (Mac 0.8 WP6), read only.
 *
 * The records are :shared's [AlbumAboutSyncAdapter]'s, field for field: each call goes through that adapter over a
 * view of the store in the record's own language ([LanguageDomain]). Android applies only records in its AI language
 * and the Mac has no AI language, so the Mac keeps every language as written; the scrapbook shows one
 * ([com.gpo.yoin.desktop.data.AlbumAboutView]). Rows are re-read exactly as they were applied, so the Mac never writes
 * a new version of the phone's text; deletes don't propagate (as on Android).
 */
class MacAlbumAboutSyncAdapter(
    private val store: LocalStore,
    private val base: SyncDomain,
) : SyncAdapter by AlbumAboutSyncAdapter(base) {
    private fun shared(language: String) = AlbumAboutSyncAdapter(LanguageDomain(language))

    override suspend fun readAll(localProfileId: String?): List<DomainRow> =
        store.data.value.albumAbouts.map { it.language }.distinct().flatMap { shared(it).readAll(localProfileId) }

    override suspend fun apply(
        localProfileId: String?,
        key: String,
        payload: JsonObject,
        versionTs: Long,
        expectedLocalHash: String?,
    ): ApplyOutcome {
        val language = (payload[LANGUAGE] as? JsonPrimitive)?.takeIf { it.isString }?.content
            ?: return ApplyOutcome.Skipped(SkipReason.UNSUPPORTED, null)
        return shared(language).apply(localProfileId, key, payload, versionTs, expectedLocalHash)
    }

    override suspend fun delete(localProfileId: String?, key: String, expectedLocalHash: String?): ApplyOutcome =
        ApplyOutcome.Skipped(SkipReason.POLICY, expectedLocalHash)

    /** The store as a device reading [language] sees it (the shared adapter's domain). */
    private inner class LanguageDomain(private val language: String) : SyncDomain by base {
        override fun aboutLanguage(): String = language

        override fun albumAbouts(): List<AlbumAboutEntryRow> =
            store.data.value.albumAbouts.filter { it.language == language }.map { it.toRow() }

        override fun albumAbout(provider: String, albumId: String, kind: String, entryKey: String): AlbumAboutEntryRow? =
            store.data.value.albumAbouts.firstOrNull { it.id == listOf(language, provider, albumId, kind, entryKey) }?.toRow()

        override fun putAlbumAbout(row: AlbumAboutEntryRow): Boolean {
            val record = AlbumAboutRecord(
                language, row.provider, row.albumId, row.albumDisplay, row.artistDisplay, row.kind, row.entryKey,
                row.promptText, row.titleText, row.answerText, row.createdAt, row.updatedAt,
            )
            store.update { d -> d.copy(albumAbouts = d.albumAbouts.filterNot { it.id == record.id } + record) }
            return true
        }

        override fun albumAboutEntryCount(): Int = store.data.value.albumAbouts.size
    }

    private fun AlbumAboutRecord.toRow() = AlbumAboutEntryRow(
        provider, albumId, albumDisplay, artistDisplay, kind, entryKey, promptText, titleText, answerText, createdAt, updatedAt,
    )

    private companion object {
        const val LANGUAGE = "targetLanguage"
    }
}
