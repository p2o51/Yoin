package com.gpo.yoin.shared.albumlink

import com.gpo.yoin.shared.release.AlbumCopy
import com.gpo.yoin.shared.release.ContentRating
import com.gpo.yoin.shared.release.ReleaseType
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.int
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long

/**
 * The golden vectors of album links (shared/src/commonTest/resources/golden/album-link.json). Each vector is its
 * inputs followed by what [AlbumLinks] / [AlbumLinkSync] answer for them ([outputs]); the file is written by
 * `AlbumLinkGoldenTest` (androidHostTest) from [inputs], and [replay] reads every vector back and answers it again,
 * on the JVM and on the iOS simulator (through [ALBUM_LINK_GOLDEN], the file as a Kotlin string). A port
 * (HarmonyOS's Dart, iOS's Swift if it ever stops calling YoinShared) does what [outputs] does, section by section.
 */
internal object AlbumLinkGolden {

    const val FILE = "shared/src/commonTest/resources/golden/album-link.json"

    val sections: List<String> = listOf(
        "groups", "linkedTo", "canonical", "decided", "unlink", "distinctByGroup", "countDistinct", "match",
        "suggest", "pickerRows", "mapTracks", "syncCodec",
    )

    const val ABOUT = "Golden vectors for album links (com.gpo.yoin.shared.albumlink, owner 2026-11-29: a smart " +
        "hint first, then manual linking). Pairs are stored in order (albumIdA < albumIdB, plain string order) with " +
        "a state (linked / removed / dismissed); a group is the albums connected by linked pairs, members sorted " +
        "by (provider, albumId), its canonical album the first. decided = same group or the pair has any row. " +
        "match: LikelySame (AlbumDuplicates.likelySameRelease) > SameName (same normalized name and artist) > " +
        "SameSongs (same artist, >= 2 and >= 80% of the recorded songs' names on this album) > Other. suggest " +
        "skips the album itself, its group, decided pairs, candidates without records and Other; picker rows skip " +
        "the album and its group and filter by every query word in name + artist. Both rank by match, then " +
        "records (more first), then normalized name, then ref. mapTracks pairs by normalized name in order of " +
        "appearance, then by (disc, number) when both lists are the same length; one to one. syncCodec is the " +
        "album_link record. Generated from :shared Kotlin by AlbumLinkGoldenTest (androidHostTest); do not edit."

    // ── inputs ──────────────────────────────────────────────────────────────────────────────────────────

    private const val SP = "spotify"

    private fun e(a: String, b: String, state: String = "linked", at: Long = 1L, provider: String = SP) =
        obj(
            "provider" to JsonPrimitive(provider),
            "albumIdA" to JsonPrimitive(a),
            "albumIdB" to JsonPrimitive(b),
            "state" to JsonPrimitive(state),
            "updatedAt" to JsonPrimitive(at),
        )

    private fun ref(id: String, provider: String = SP) =
        obj("provider" to JsonPrimitive(provider), "albumId" to JsonPrimitive(id))

    private fun edges(vararg edges: JsonObject) = JsonArray(edges.toList())

    private fun copy(
        name: String,
        artist: String? = "Artist",
        date: String? = "2020-05-01",
        tracks: Int? = 10,
        length: Int? = 2400,
        rating: String? = null,
        kind: String? = "Album",
    ) = obj(
        "name" to JsonPrimitive(name),
        "artist" to str(artist),
        "releaseDate" to str(date),
        "trackCount" to int(tracks),
        "durationSec" to int(length),
        "rating" to str(rating),
        "kind" to str(kind),
    )

    private fun candidate(id: String, copy: JsonObject, titles: List<String> = emptyList(), records: Int = 3) = obj(
        "ref" to ref(id),
        "copy" to copy,
        "trackTitles" to strings(titles),
        "records" to JsonPrimitive(records),
    )

    private fun track(id: String, title: String, number: Int? = null, disc: Int? = null) = obj(
        "id" to JsonPrimitive(id),
        "title" to JsonPrimitive(title),
        "number" to int(number),
        "disc" to int(disc),
    )

    private val titles10 = listOf("One", "Two", "Three", "Four", "Five", "Six", "Seven", "Eight", "Nine", "Ten")

    val inputs: Map<String, List<JsonObject>> = mapOf(
        "groups" to listOf(
            obj("edges" to edges()),
            obj("edges" to edges(e("a", "b"))),
            obj("edges" to edges(e("a", "b"), e("b", "c"))),
            obj("edges" to edges(e("c", "d"), e("a", "b"))),
            obj("edges" to edges(e("a", "b", "removed"), e("b", "c"))),
            obj("edges" to edges(e("a", "b", "dismissed"))),
            obj("edges" to edges(e("x", "y"), e("a", "b", provider = "subsonic"))),
            obj("edges" to edges(e("a", "c"), e("b", "d"), e("c", "d"))),
        ),
        "linkedTo" to listOf(
            obj("edges" to edges(e("a", "b"), e("b", "c")), "album" to ref("a")),
            obj("edges" to edges(e("a", "b"), e("b", "c")), "album" to ref("b")),
            obj("edges" to edges(e("a", "b", "removed")), "album" to ref("a")),
            obj("edges" to edges(), "album" to ref("z")),
        ),
        "canonical" to listOf(
            obj("edges" to edges(e("m", "z")), "album" to ref("z")),
            obj("edges" to edges(e("m", "z"), e("b", "m")), "album" to ref("z")),
            obj("edges" to edges(e("m", "z")), "album" to ref("q")),
            obj("edges" to edges(e("m", "z", "dismissed")), "album" to ref("z")),
        ),
        "decided" to listOf(
            obj("edges" to edges(), "x" to ref("a"), "y" to ref("b")),
            obj("edges" to edges(e("a", "b")), "x" to ref("b"), "y" to ref("a")),
            obj("edges" to edges(e("a", "b", "dismissed")), "x" to ref("a"), "y" to ref("b")),
            obj("edges" to edges(e("a", "b", "removed")), "x" to ref("a"), "y" to ref("b")),
            obj("edges" to edges(e("a", "b"), e("b", "c")), "x" to ref("a"), "y" to ref("c")),
            obj("edges" to edges(e("a", "b")), "x" to ref("a"), "y" to ref("c")),
            obj("edges" to edges(), "x" to ref("a"), "y" to ref("a")),
        ),
        "unlink" to listOf(
            obj("edges" to edges(e("a", "b")), "album" to ref("a"), "at" to JsonPrimitive(50L)),
            obj("edges" to edges(e("a", "b"), e("b", "c"), e("a", "c")), "album" to ref("a"), "at" to JsonPrimitive(60L)),
            obj("edges" to edges(e("a", "b", "dismissed"), e("a", "c", "removed")), "album" to ref("a"), "at" to JsonPrimitive(70L)),
            obj("edges" to edges(e("b", "c")), "album" to ref("a"), "at" to JsonPrimitive(80L)),
        ),
        "distinctByGroup" to listOf(
            obj("edges" to edges(e("a", "b")), "refs" to JsonArray(listOf(ref("b"), ref("c"), ref("a"), ref("d")))),
            obj("edges" to edges(), "refs" to JsonArray(listOf(ref("b"), ref("a")))),
            obj("edges" to edges(e("a", "b", "removed")), "refs" to JsonArray(listOf(ref("a"), ref("b")))),
        ),
        "countDistinct" to listOf(
            obj("edges" to edges(e("a", "b")), "refs" to JsonArray(listOf(ref("a"), ref("b"), ref("c")))),
            obj("edges" to edges(e("a", "b"), e("b", "c")), "refs" to JsonArray(listOf(ref("a"), ref("b"), ref("c")))),
            obj("edges" to edges(), "refs" to JsonArray(listOf(ref("a"), ref("b"), ref("a")))),
        ),
        "match" to listOf(
            obj("current" to copy("Lover"), "currentTitles" to strings(titles10), "candidate" to candidate("x", copy("Lover"))),
            obj("current" to copy("Lover"), "currentTitles" to strings(titles10), "candidate" to candidate("x", copy("LOVER ", date = "2020"))),
            obj("current" to copy("Lover"), "currentTitles" to strings(titles10), "candidate" to candidate("x", copy("Lover", tracks = 12))),
            obj("current" to copy("Lover"), "currentTitles" to strings(titles10), "candidate" to candidate("x", copy("Lover", artist = "Someone"))),
            obj("current" to copy("Lover"), "currentTitles" to strings(titles10), "candidate" to candidate("x", copy("Lover", artist = null, tracks = 12))),
            obj("current" to copy("Lover"), "currentTitles" to strings(titles10), "candidate" to candidate("x", copy("Lover (Deluxe)", tracks = 14), listOf("One", "Two", "Three"))),
            obj("current" to copy("Lover"), "currentTitles" to strings(titles10), "candidate" to candidate("x", copy("Lover (Deluxe)", tracks = 14), listOf("One", "Bonus"))),
            obj("current" to copy("Lover"), "currentTitles" to strings(titles10), "candidate" to candidate("x", copy("Lover (Deluxe)", tracks = 14), listOf("One"))),
            obj("current" to copy("Lover"), "currentTitles" to strings(titles10), "candidate" to candidate("x", copy("Lover", rating = "Clean"))),
            obj("current" to copy("Lover", rating = "Explicit"), "currentTitles" to strings(titles10), "candidate" to candidate("x", copy("Lover", rating = "Clean"))),
            obj("current" to copy("Fearless"), "currentTitles" to strings(titles10), "candidate" to candidate("x", copy("Fearless (Taylor's Version)", date = "2021-04-09", tracks = 26))),
            obj("current" to copy("Abbey Road"), "currentTitles" to strings(titles10), "candidate" to candidate("x", copy("Abbey Road (Remastered 2009)", date = "2009-09-09"))),
            obj("current" to copy("", artist = "Artist"), "currentTitles" to strings(titles10), "candidate" to candidate("x", copy("", artist = "Artist"))),
        ),
        "suggest" to listOf(
            obj(
                "current" to ref("cur"),
                "currentCopy" to copy("Lover"),
                "currentTitles" to strings(titles10),
                "candidates" to JsonArray(
                    listOf(
                        candidate("b", copy("Lover", tracks = 12), records = 9),
                        candidate("a", copy("Lover"), records = 1),
                        candidate("c", copy("Midnights"), records = 20),
                    ),
                ),
                "edges" to edges(),
            ),
            obj(
                "current" to ref("cur"),
                "currentCopy" to copy("Lover"),
                "currentTitles" to strings(titles10),
                "candidates" to JsonArray(listOf(candidate("a", copy("Lover")), candidate("b", copy("Lover", tracks = 12)))),
                "edges" to edges(e("a", "cur", "dismissed")),
            ),
            obj(
                "current" to ref("cur"),
                "currentCopy" to copy("Lover"),
                "currentTitles" to strings(titles10),
                "candidates" to JsonArray(listOf(candidate("a", copy("Lover")))),
                "edges" to edges(e("a", "cur")),
            ),
            obj(
                "current" to ref("cur"),
                "currentCopy" to copy("Lover"),
                "currentTitles" to strings(titles10),
                "candidates" to JsonArray(listOf(candidate("a", copy("Lover"), records = 0), candidate("cur", copy("Lover")))),
                "edges" to edges(),
            ),
            obj(
                "current" to ref("cur"),
                "currentCopy" to copy("Lover"),
                "currentTitles" to strings(titles10),
                "candidates" to JsonArray(
                    listOf(
                        candidate("b", copy("Lover", tracks = 11)),
                        candidate("a", copy("Lover", tracks = 11)),
                    ),
                ),
                "edges" to edges(),
            ),
            obj(
                "current" to ref("cur"),
                "currentCopy" to copy("Lover"),
                "currentTitles" to strings(titles10),
                "candidates" to JsonArray(listOf(candidate("d", copy("Lover (Deluxe)", tracks = 14), listOf("One", "Two")))),
                "edges" to edges(e("a", "b", "removed")),
            ),
        ),
        "pickerRows" to listOf(
            obj(
                "current" to ref("cur"),
                "currentCopy" to copy("Lover"),
                "currentTitles" to strings(titles10),
                "candidates" to JsonArray(
                    listOf(
                        candidate("m", copy("Midnights"), records = 30),
                        candidate("a", copy("Lover"), records = 2),
                        candidate("s", copy("Lover (Deluxe)", tracks = 14), listOf("One", "Two"), records = 1),
                        candidate("n", copy("Lover", tracks = 12), records = 5),
                        candidate("z", copy("1989"), records = 0),
                    ),
                ),
                "edges" to edges(),
                "query" to JsonPrimitive(""),
            ),
            obj(
                "current" to ref("cur"),
                "currentCopy" to copy("Lover"),
                "currentTitles" to strings(titles10),
                "candidates" to JsonArray(
                    listOf(
                        candidate("m", copy("Midnights"), records = 30),
                        candidate("a", copy("Lover"), records = 2),
                        candidate("r", copy("Red", artist = "Lover Band"), records = 4),
                    ),
                ),
                "edges" to edges(e("a", "cur")),
                "query" to JsonPrimitive(" LOVER "),
            ),
            obj(
                "current" to ref("cur"),
                "currentCopy" to copy("Lover"),
                "currentTitles" to strings(titles10),
                "candidates" to JsonArray(
                    listOf(
                        candidate("m", copy("Midnights"), records = 30),
                        candidate("r", copy("Red", artist = "Lover Band"), records = 4),
                    ),
                ),
                "edges" to edges(),
                "query" to JsonPrimitive("band red"),
            ),
        ),
        "mapTracks" to listOf(
            obj(
                "current" to JsonArray(listOf(track("c1", "One", 1), track("c2", "Two", 2), track("c3", "Three", 3))),
                "other" to JsonArray(listOf(track("o3", "THREE", 3), track("o1", "One", 1), track("o9", "Bonus", 4))),
            ),
            obj(
                "current" to JsonArray(listOf(track("c1", "Intro", 1), track("c2", "Song", 2), track("c3", "Intro", 3))),
                "other" to JsonArray(listOf(track("o1", "Intro", 1), track("o2", "Song", 2), track("o3", "Intro", 3))),
            ),
            obj(
                "current" to JsonArray(listOf(track("c1", "One", 1), track("c2", "Two", 2))),
                "other" to JsonArray(listOf(track("o1", "One - Remastered", 1), track("o2", "Two", 2))),
            ),
            obj(
                "current" to JsonArray(listOf(track("c1", "One", 1), track("c2", "Two", 2))),
                "other" to JsonArray(listOf(track("o1", "Uno", 1), track("o2", "Dos", 2), track("o3", "Tres", 3))),
            ),
            obj(
                "current" to JsonArray(listOf(track("c1", "A", 1, 1), track("c2", "B", 1, 2))),
                "other" to JsonArray(listOf(track("o1", "X", 1, 2), track("o2", "Y", 1, 1))),
            ),
        ),
        "syncCodec" to listOf(
            obj("edge" to e("a", "b", "linked", 1_764_400_000_000L)),
            obj("edge" to e("1abc", "9xyz", "removed", 5L, provider = "applemusic")),
            obj("edge" to e("a", "b", "dismissed", 7L)),
            obj("payload" to obj("provider" to JsonPrimitive(SP), "albumIdA" to JsonPrimitive("b"), "albumIdB" to JsonPrimitive("a"), "state" to JsonPrimitive("linked"), "updatedAt" to JsonPrimitive(1))),
            obj("payload" to obj("provider" to JsonPrimitive(SP), "albumIdA" to JsonPrimitive("a"), "albumIdB" to JsonPrimitive("b"), "state" to JsonPrimitive("merged"), "updatedAt" to JsonPrimitive(1))),
            obj("payload" to obj("provider" to JsonPrimitive(SP), "albumIdA" to JsonPrimitive("a"), "albumIdB" to JsonPrimitive("b"), "state" to JsonPrimitive("linked"), "updatedAt" to JsonPrimitive("1"))),
            obj("payload" to obj("provider" to JsonPrimitive(SP), "albumIdA" to JsonPrimitive("a"), "albumIdB" to JsonPrimitive("b"), "state" to JsonPrimitive("linked"), "updatedAt" to JsonPrimitive(3), "extra" to JsonPrimitive(true))),
        ),
    )

    // ── outputs ─────────────────────────────────────────────────────────────────────────────────────────

    /** What [AlbumLinks] answers for one vector's inputs (the vector's own output fields are ignored). */
    fun outputs(section: String, v: JsonObject): JsonObject {
        val l = AlbumLinks
        return when (section) {
            "groups" -> obj("groups" to JsonArray(l.groups(v.edges()).map { refs(it) }))
            "linkedTo" -> obj("linked" to refs(l.linkedTo(v.edges(), v.ref("album"))))
            "canonical" -> obj("canonical" to refJson(l.canonical(v.edges(), v.ref("album"))))
            "decided" -> obj("decided" to JsonPrimitive(l.decided(v.edges(), v.ref("x"), v.ref("y"))))
            "unlink" -> obj("writes" to JsonArray(l.unlink(v.edges(), v.ref("album"), v.getValue("at").jsonPrimitive.long).map(::edgeJson)))
            "distinctByGroup" -> obj("kept" to refs(l.distinctByGroup(v.refs("refs"), v.edges()) { it }))
            "countDistinct" -> obj("count" to JsonPrimitive(l.countDistinct(v.refs("refs"), v.edges())))
            "match" -> obj(
                "match" to JsonPrimitive(
                    l.match(copyOf(v.getValue("current").jsonObject), v.strings("currentTitles"), candidateOf(v.getValue("candidate").jsonObject)).name,
                ),
            )
            "suggest" -> {
                val pick = l.suggest(
                    current = v.ref("current"),
                    currentCopy = copyOf(v.getValue("currentCopy").jsonObject),
                    currentTitles = v.strings("currentTitles"),
                    candidates = v.getValue("candidates").jsonArray.map { candidateOf(it.jsonObject) },
                    edges = v.edges(),
                )
                obj(
                    "suggestion" to (pick?.let { refJson(it.candidate.ref) } ?: JsonNull),
                    "suggestionMatch" to str(pick?.match?.name),
                )
            }
            "pickerRows" -> obj(
                "rows" to JsonArray(
                    l.pickerRows(
                        current = v.ref("current"),
                        currentCopy = copyOf(v.getValue("currentCopy").jsonObject),
                        currentTitles = v.strings("currentTitles"),
                        candidates = v.getValue("candidates").jsonArray.map { candidateOf(it.jsonObject) },
                        edges = v.edges(),
                        query = v.getValue("query").jsonPrimitive.content,
                    ).map { obj("albumId" to JsonPrimitive(it.candidate.ref.albumId), "match" to JsonPrimitive(it.match.name)) },
                ),
            )
            "mapTracks" -> {
                val map = l.mapTracks(v.tracks("current"), v.tracks("other"))
                obj("map" to JsonObject(map.entries.sortedBy { it.key }.associate { it.key to JsonPrimitive(it.value) }))
            }
            "syncCodec" -> {
                val edge = (v["edge"] as? JsonObject)?.let(::edgeOf)
                if (edge != null) {
                    val payload = AlbumLinkSync.payload(edge)
                    val parsed = AlbumLinkSync.parse(payload)
                    val key = AlbumLinkSync.key(edge)
                    obj(
                        "key" to strings(key.split('\u001F')),
                        "payload" to payload,
                        "roundTrips" to JsonPrimitive(parsed == edge),
                        "keyParts" to (AlbumLinkSync.keyParts(key)?.let { strings(it.toList()) } ?: JsonNull),
                    )
                } else {
                    obj("parsed" to (AlbumLinkSync.parse(v.getValue("payload").jsonObject)?.let(::edgeJson) ?: JsonNull))
                }
            }
            else -> error("unknown section $section")
        }
    }

    fun constants(): JsonObject = obj(
        "states" to strings(AlbumLinkState.entries.map { it.wire }),
        "matches" to strings(AlbumLinkMatch.entries.map { it.name }),
        "sameSongsMin" to JsonPrimitive(AlbumLinks.SAME_SONGS_MIN),
        "sameSongsShare" to JsonPrimitive(AlbumLinks.SAME_SONGS_SHARE),
        "kind" to JsonPrimitive(AlbumLinkSync.KIND),
        "kindVersion" to JsonPrimitive(AlbumLinkSync.KIND_VERSION),
    )

    fun render(): String = buildString {
        append("{\n")
        append("  \"about\": ").append(encode(JsonPrimitive(ABOUT))).append(",\n")
        append("  \"constants\": ").append(encode(constants()))
        sections.forEach { section ->
            val inputs = inputs.getValue(section)
            append(",\n  \"").append(section).append("\": [\n")
            inputs.forEachIndexed { i, input ->
                append("    ").append(encode(JsonObject(input + outputs(section, input))))
                append(if (i == inputs.lastIndex) "\n" else ",\n")
            }
            append("  ]")
        }
        append("\n}\n")
    }

    /** Every vector of [text] answered again; one line per vector whose answer differs. */
    fun replay(text: String): List<String> {
        val root = Json.parseToJsonElement(text).jsonObject
        val mismatches = mutableListOf<String>()
        if (root.getValue("constants") != constants()) mismatches += "constants differ"
        sections.forEach { section ->
            val vectors = root[section]?.jsonArray ?: return@forEach run { mismatches += "missing section $section" }
            vectors.forEachIndexed { i, element ->
                val vector = element.jsonObject
                outputs(section, vector).forEach { (key, actual) ->
                    if (vector[key] != actual) mismatches += "$section[$i] $key: expected ${vector[key]} but was $actual"
                }
            }
        }
        return mismatches
    }

    // ── json helpers ────────────────────────────────────────────────────────────────────────────────────

    private fun edgeOf(o: JsonObject) = AlbumLinkEdge(
        provider = o.getValue("provider").jsonPrimitive.content,
        albumIdA = o.getValue("albumIdA").jsonPrimitive.content,
        albumIdB = o.getValue("albumIdB").jsonPrimitive.content,
        state = AlbumLinkState.fromWire(o.getValue("state").jsonPrimitive.content)!!,
        updatedAt = o.getValue("updatedAt").jsonPrimitive.long,
    )

    private fun edgeJson(edge: AlbumLinkEdge) = e(edge.albumIdA, edge.albumIdB, edge.state.wire, edge.updatedAt, edge.provider)

    private fun refOf(o: JsonObject) = AlbumRef(o.getValue("provider").jsonPrimitive.content, o.getValue("albumId").jsonPrimitive.content)

    private fun refJson(r: AlbumRef) = ref(r.albumId, r.provider)

    private fun refs(list: List<AlbumRef>) = JsonArray(list.map(::refJson))

    private fun copyOf(o: JsonObject) = AlbumCopy(
        name = o.getValue("name").jsonPrimitive.content,
        artist = o.string("artist"),
        releaseDate = o.string("releaseDate"),
        trackCount = o.intOrNull("trackCount"),
        durationSec = o.intOrNull("durationSec"),
        rating = o.string("rating")?.let(ContentRating::valueOf),
        kind = o.string("kind")?.let(ReleaseType::valueOf),
    )

    private fun candidateOf(o: JsonObject) = AlbumLinkCandidate(
        ref = refOf(o.getValue("ref").jsonObject),
        copy = copyOf(o.getValue("copy").jsonObject),
        trackTitles = o.strings("trackTitles"),
        records = o.getValue("records").jsonPrimitive.int,
    )

    private fun JsonObject.edges(): List<AlbumLinkEdge> = getValue("edges").jsonArray.map { edgeOf(it.jsonObject) }

    private fun JsonObject.ref(key: String): AlbumRef = refOf(getValue(key).jsonObject)

    private fun JsonObject.refs(key: String): List<AlbumRef> = getValue(key).jsonArray.map { refOf(it.jsonObject) }

    private fun JsonObject.tracks(key: String): List<AlbumLinkTrack> = getValue(key).jsonArray.map {
        val t = it.jsonObject
        AlbumLinkTrack(t.getValue("id").jsonPrimitive.content, t.getValue("title").jsonPrimitive.content, t.intOrNull("number"), t.intOrNull("disc"))
    }

    private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content

    private fun JsonObject.strings(key: String): List<String> = (this[key] as? JsonArray)?.map { it.jsonPrimitive.content }.orEmpty()

    private fun JsonObject.intOrNull(key: String): Int? = (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.intOrNull

    private fun str(value: String?): JsonElement = if (value == null) JsonNull else JsonPrimitive(value)

    private fun int(value: Int?): JsonElement = if (value == null) JsonNull else JsonPrimitive(value)

    private fun strings(values: List<String>): JsonArray = JsonArray(values.map(::JsonPrimitive))

    private fun obj(vararg entries: Pair<String, JsonElement>): JsonObject = JsonObject(linkedMapOf(*entries))

    fun encode(e: JsonElement): String = Json.encodeToString(JsonElement.serializer(), e)
}
