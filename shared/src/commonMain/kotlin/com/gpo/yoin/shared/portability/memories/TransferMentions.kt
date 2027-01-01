package com.gpo.yoin.shared.portability.memories

import com.gpo.yoin.shared.notes.MentionAccounts
import com.gpo.yoin.shared.notes.MentionKind
import com.gpo.yoin.shared.notes.NoteMarkup
import com.gpo.yoin.shared.notes.NoteMention

/** A song, album or artist named in a note: what its mention knows of it is enough to look for it. */
data class MentionedItem(
    val kind: MentionKind,
    val ref: SourceRef,
    val title: String,
    val artist: String?,
    val album: String?,
)

/**
 * The links in copied notes ([[…]] mentions), owner YOI-248: a mention of something that has a counterpart on the
 * target points there; any other stays the source account's, and still opens there. Backlinks are read from the
 * mentions, so both directions follow.
 *
 * [sourceKey] is the source account's key as every device knows it (what a mention's `acc` names), null when not
 * known. [tracks] / [albums] / [artists]: the counterparts found so far.
 */
class TransferMentions(
    private val source: TransferAccount,
    private val target: TransferAccount,
    private val sourceKey: String?,
    private val tracks: (SourceRef) -> TargetRef?,
    private val albums: (SourceRef) -> TargetRef?,
    private val artists: (SourceRef) -> TargetRef?,
) {
    /** [text] with its mentions of the source account's items moved (see the class); everything else as written. */
    fun rewrite(text: String): String {
        if (!NoteMarkup.hasMentions(text)) return text
        return NoteMarkup.rewriteMentions(text) { mention -> moved(mention) }
    }

    private fun moved(mention: NoteMention): NoteMention? {
        if (!ofSource(mention, source, sourceKey)) return null
        val ref = SourceRef(mention.provider, mention.id)
        if (TransferRules.compatible(source, target, ref)) {
            // The same id there. One server, two users: the id is the target's too, so it stops naming the source.
            val names = mention.account != null && !MentionAccounts.idIsGlobal(mention.provider, mention.id)
            return if (names) mention.copy(account = null) else null
        }
        val to = when (mention.kind) {
            MentionKind.Track -> tracks(ref)
            MentionKind.Album -> albums(ref)
            MentionKind.Artist -> artists(ref)
        }
        if (to != null) return mention.copy(provider = to.provider, id = to.id, account = null)
        // Still the source's. An id that means something only there has to say so, or the target reads it as its own.
        val unnamed = mention.account == null && sourceKey != null && !MentionAccounts.idIsGlobal(mention.provider, mention.id)
        return if (unnamed) mention.copy(account = sourceKey) else null
    }

    companion object {
        /** Whether [mention] names an item of [source]: its service, and no other account of it. */
        fun ofSource(mention: NoteMention, source: TransferAccount, sourceKey: String?): Boolean =
            mention.provider == source.provider &&
                (
                    mention.account == null || mention.account == sourceKey ||
                        MentionAccounts.idIsGlobal(mention.provider, mention.id)
                    )

        /** What the texts of [items] mention and that needs a counterpart, each once, in reading order. */
        fun toMatch(items: MemoryItems, source: TransferAccount, target: TransferAccount, sourceKey: String?): List<MentionedItem> {
            val out = LinkedHashMap<Pair<MentionKind, SourceRef>, MentionedItem>()
            fun read(text: String) {
                NoteMarkup.mentions(text).forEach { mention ->
                    if (!ofSource(mention, source, sourceKey)) return@forEach
                    val ref = SourceRef(mention.provider, mention.id)
                    if (TransferRules.compatible(source, target, ref)) return@forEach
                    out.getOrPut(mention.kind to ref) { MentionedItem(mention.kind, ref, mention.title, mention.artist, mention.album) }
                }
            }
            items.songNotes.forEach { read(it.content) }
            items.albumNotes.forEach { read(it.content) }
            items.albumReviews.forEach { read(it.review) }
            return out.values.toList()
        }
    }
}
