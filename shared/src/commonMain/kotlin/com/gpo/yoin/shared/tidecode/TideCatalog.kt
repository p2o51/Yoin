package com.gpo.yoin.shared.tidecode

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * Apple Music's public catalogue as the tide codes ask it (YOI-246), without the listener's account. Each app brings its
 * own HTTP client and developer token.
 */
fun interface TideCatalog {
    /**
     * GET `/v1/catalog/<path>?<query>`, [path] and [query] not encoded yet; null where Apple has no such store (400) or
     * item (404). Throws an [kotlinx.io.IOException] (the JVM's own) when it can't be reached or refuses.
     */
    suspend fun read(path: List<String>, query: Map<String, String>): JsonObject?
}

/** The resources of a page's `data`. */
internal fun JsonObject.resources(): List<JsonObject> = (this["data"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>()

internal fun JsonObject.text(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull?.takeIf(String::isNotBlank)

/**
 * A catalogue song to choose from. One that Apple lists but doesn't stream (a page of its own, no `playParams`: not out
 * yet, or held back) isn't one.
 */
internal fun tideCandidate(resource: JsonObject): TideCandidate? {
    val attributes = resource["attributes"] as? JsonObject ?: return null
    if (attributes.text("url") != null && attributes["playParams"] == null) return null
    return TideCandidate(
        number = resource.text("id") ?: return null,
        title = attributes.text("name") ?: return null,
        artist = attributes.text("artistName"),
        album = attributes.text("albumName"),
        durationSec = attributes.text("durationInMillis")?.toIntOrNull()?.div(1000),
        isrc = attributes.text("isrc"),
        released = attributes.text("releaseDate"),
        explicit = attributes.text("contentRating") == "explicit",
    )
}
