package com.gpo.yoin.shared.albumlink

import com.gpo.yoin.shared.sync.SyncFormat
import com.gpo.yoin.shared.sync.SyncKinds
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * The `album_link` sync record ([SyncKinds.ALBUM_LINK]): one per pair, per account (state file, last writer
 * wins, never deleted — an unlink is the pair's [AlbumLinkState.Removed] row, a "not the same" its
 * [AlbumLinkState.Dismissed] row). Key = provider␟albumIdA␟albumIdB (the pair's stored order); payload =
 * `{"provider","albumIdA","albumIdB","state","updatedAt"}`. Android's adapter and iOS's (the shared
 * [com.gpo.yoin.shared.sync.adapters.AlbumLinkSyncAdapter]) write and read exactly this; HarmonyOS carries it
 * opaquely until it adopts it.
 */
object AlbumLinkSync {
    const val KIND = SyncKinds.ALBUM_LINK
    const val KIND_VERSION = 1

    fun key(edge: AlbumLinkEdge): String = SyncFormat.compositeKey(edge.provider, edge.albumIdA, edge.albumIdB)

    /** (provider, albumIdA, albumIdB) of a key, or null when it isn't three parts in stored order. */
    fun keyParts(key: String): Triple<String, String, String>? {
        val parts = key.split(SyncFormat.KEY_SEPARATOR)
        if (parts.size != 3 || parts.any(String::isEmpty) || parts[1] >= parts[2]) return null
        return Triple(parts[0], parts[1], parts[2])
    }

    fun payload(edge: AlbumLinkEdge): JsonObject = JsonObject(
        linkedMapOf(
            "provider" to JsonPrimitive(edge.provider),
            "albumIdA" to JsonPrimitive(edge.albumIdA),
            "albumIdB" to JsonPrimitive(edge.albumIdB),
            "state" to JsonPrimitive(edge.state.wire),
            "updatedAt" to JsonPrimitive(edge.updatedAt),
        ),
    )

    /**
     * The pair [payload] holds, or null when a field is missing, malformed or out of order, or the state is one
     * this build doesn't know (a newer client's: skipped, never guessed).
     */
    fun parse(payload: JsonObject): AlbumLinkEdge? {
        fun string(name: String): String? =
            (payload[name] as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf(String::isNotEmpty)
        val provider = string("provider") ?: return null
        val a = string("albumIdA") ?: return null
        val b = string("albumIdB") ?: return null
        if (a >= b) return null
        val state = AlbumLinkState.fromWire(string("state")) ?: return null
        val updatedAt = (payload["updatedAt"] as? JsonPrimitive)
            ?.takeIf { it !is JsonNull && !it.isString }
            ?.content
            ?.toLongOrNull()
            ?: return null
        return AlbumLinkEdge(provider, a, b, state, updatedAt)
    }
}
