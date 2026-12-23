package com.gpo.yoin.shared.search

import com.gpo.yoin.shared.data.model.MediaRef
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * What All shows for real answers: the rows Apple's public iTunes Search API gave for about forty queries in the US,
 * TW and JP stores (December 2026, names only, in its order), laid out by [layoutSearchPage]. The names are asserted
 * for the queries people reported; the rest pins every query's best match and section order, so a change of rule shows
 * what it moves. Every row the service gave is there, in its order. HarmonyOS's port reads the same file.
 *
 * File: shared/src/commonTest/resources/golden/search-storefront.json. Rewrite its "expected" after an intentional
 * change: `YOIN_WRITE_SEARCH_GOLDEN=1 ./gradlew :shared:testAndroidHostTest --tests '*SearchStorefrontTest*'`.
 */
class SearchStorefrontTest {

    private class Answer(val query: String, val store: String, val rows: SearchServiceRows, val page: SearchPageLayout) {
        val best: String?
            get() = page.best?.let { best ->
                when (best.kind) {
                    SearchTileKind.Song -> rows.songs[best.index].let { "song: ${it.title} / ${it.artist}" }
                    SearchTileKind.Album -> rows.albums[best.index].let { "album: ${it.name} / ${it.artist}" }
                    SearchTileKind.Artist -> "artist: ${rows.artists[best.index].name}"
                    else -> null
                }
            }

        fun section(section: SearchSection) = page.sections.singleOrNull { it.section == section }

        /** The first five songs All shows, by their place in the service's answer. */
        val firstSongs: List<Int>
            get() = section(SearchSection.Songs)?.allRows.orEmpty().flatMap { it.tiles }.take(5).map { it.index }

        fun expected(): JsonObject = JsonObject(
            linkedMapOf(
                "best" to JsonPrimitive(best),
                "sections" to JsonArray(page.sections.map { JsonPrimitive(it.section.name) }),
            ),
        )
    }

    private val file: File = run {
        val root = generateSequence(File("").absoluteFile) { it.parentFile }
            .first { File(it, "shared").isDirectory && File(it, "settings.gradle.kts").isFile }
        File(root, "shared/src/commonTest/resources/golden/search-storefront.json")
    }
    private val json = Json.parseToJsonElement(file.readText()).jsonObject

    private fun rowsOf(entry: JsonObject): SearchServiceRows {
        fun names(key: String): List<List<String?>> =
            entry.getValue(key).jsonArray.map { row -> row.jsonArray.map { it.jsonPrimitive.contentOrNull } }
        return SearchServiceRows(
            songs = names("songs").mapIndexed { i, (title, artist, album) -> SearchSongRow(MediaRef("itunes", "s$i"), title, artist, album) },
            albums = names("albums").mapIndexed { i, (name, artist) -> SearchAlbumRow(MediaRef("itunes", "a$i"), name.orEmpty(), artist) },
            artists = names("artists").mapIndexed { i, (name) -> SearchArtistRow(MediaRef("itunes", "r$i"), name.orEmpty()) },
        )
    }

    private fun layout(query: String, rows: SearchServiceRows) =
        layoutSearchPage(SearchQuery(query), rows, MemorySearchMatches.Empty, emptyMap(), activeProfileId = null)

    private val answers = json.getValue("queries").jsonArray.map { it.jsonObject }.map { entry ->
        val query = entry.getValue("query").jsonPrimitive.content
        val rows = rowsOf(entry)
        Answer(query, entry.getValue("store").jsonPrimitive.content, rows, layout(query, rows))
    }

    private fun answer(query: String, store: String) = answers.single { it.query == query && it.store == store }

    @Test
    fun should_layOutEveryStoredAnswerAsPinned() {
        report()
        if (System.getenv("YOIN_WRITE_SEARCH_GOLDEN") == "1") write()
        val pinned = Json.parseToJsonElement(file.readText()).jsonObject.getValue("queries").jsonArray
        answers.zip(pinned).forEach { (answer, entry) ->
            assertEquals(entry.jsonObject["expected"], answer.expected(), "${answer.query} (${answer.store})")
        }
    }

    @Test
    fun should_leadWithTheOriginal_when_onlyPunctuationOrScriptDiffers() {
        assertEquals("song: Don't Stop Me Now / Queen", answer("dont stop me now", "US").best)
        assertEquals("song: Don't Stop Me Now / Queen", answer("don’t stop me now", "US").best)
        assertEquals("song: Don't Start Now / Dua Lipa", answer("don't start now", "US").best)
        assertEquals("song: 告白氣球 / 周杰倫", answer("告白气球", "TW").best)
    }

    @Test
    fun should_leadWithTheArtist_when_theNameIsTyped() {
        listOf(
            Triple("周杰伦", "JP", "artist: 周杰倫"),
            Triple("周杰伦", "TW", "artist: 周杰倫"),
            Triple("Taylor Swift", "JP", "artist: Taylor Swift"),
            Triple("Taylor Swift", "US", "artist: Taylor Swift"),
            Triple("ＹＯＡＳＯＢＩ", "JP", "artist: YOASOBI"),
            Triple("beyonce", "US", "artist: Beyoncé"),
            Triple("beatles", "US", "artist: The Beatles"),
            // Songs and albums are called this too; the service puts the band's own first.
            Triple("queen", "US", "artist: Queen"),
            Triple("kiss", "US", "artist: Kiss"),
            Triple("america", "US", "artist: America"),
            Triple("weezer", "US", "artist: Weezer"),
            Triple("black sabbath", "US", "artist: Black Sabbath"),
        ).forEach { (query, store, best) ->
            assertEquals(best, answer(query, store).best, "$query ($store)")
        }
    }

    @Test
    fun should_leadWithTheSong_when_anArtistOnlySharesItsName() {
        listOf(
            Triple("hello", "US", "song: Hello / Adele"),
            Triple("stay", "US", "song: Stay (feat. Mikky Ekko) / Rihanna"),
            Triple("晴天", "TW", "song: 晴天 / 周杰倫"),
            Triple("夜に駆ける", "JP", "song: 夜に駆ける / YOASOBI"),
            Triple("lemon", "JP", "song: Lemon / 米津玄師"),
        ).forEach { (query, store, best) ->
            val answer = answer(query, store)
            assertTrue(answer.rows.artists.any { SearchQuery(query).scoreOf(it).strength == MatchStrength.Exact }, query)
            assertEquals(best, answer.best, "$query ($store)")
        }
    }

    @Test
    fun should_keepEveryRowInTheServicesOrder_when_layingOutAnyAnswer() {
        answers.forEach { answer ->
            val counts = mapOf(
                SearchSection.Songs to answer.rows.songs.size,
                SearchSection.Albums to answer.rows.albums.size,
                SearchSection.Artists to answer.rows.artists.size,
            ).filterValues { it > 0 }
            assertEquals(counts, answer.page.sections.associate { it.section to it.tiles.size }.toSortedMap().toMap(), answer.query)
            answer.page.sections.forEach { section ->
                val at = "${answer.query} ${section.section}"
                assertEquals(section.tiles.indices.toList(), section.tiles.map { it.index }, at)
                // All shows the first of them; the rest are counted, and wait under the section's chip.
                val shown = section.allRows.flatMap { it.tiles }
                assertEquals(section.tiles.take(shown.size), shown, at)
                assertEquals(minOf(section.tiles.size, 3 * SEARCH_ALL_MAX_ROWS), shown.size, at)
                assertEquals(section.tiles.size - shown.size, section.more, at)
            }
        }
    }

    @Test
    fun should_showTheServicesAnswer_when_theQueryIsATypoAnotherNameOrAMeaning() {
        listOf(
            Triple("tylor swift", "US", "Patient Zero" to "Taylor Swift"),
            Triple("bohemain rapsody", "US", "Bohemian Rhapsody" to "Queen"),
            Triple("jay chou", "TW", "擱淺" to "周杰倫"),
            Triple("zhou jielun", "TW", "楓" to "周杰倫"),
        ).forEach { (query, store, first) ->
            val answer = answer(query, store)
            val typed = SearchQuery(query)
            assertTrue(answer.rows.songs.none { typed.holds(it.title, it.artist, it.album) }, "$query: no song's names have the words")
            assertEquals(first, answer.rows.songs.first().let { it.title to it.artist })
            assertEquals(null, answer.best, query)
            assertEquals(listOf(SearchSection.Songs, SearchSection.Albums, SearchSection.Artists), answer.page.sections.map { it.section }, query)
            assertEquals(listOf(0, 1, 2, 3, 4), answer.firstSongs, query)
        }
        // A meaning: an artist happens to be called this, the songs are what the service made of it.
        assertEquals(listOf(0, 1, 2, 3, 4), answer("songs to cry to", "US").firstSongs)
    }

    private fun write() {
        val entries = json.getValue("queries").jsonArray.map { it.jsonObject }
        fun encode(value: JsonElement) = Json.encodeToString(JsonElement.serializer(), value)
        file.writeText(
            buildString {
                append("{\n  \"about\": ").append(encode(json.getValue("about"))).append(",\n  \"queries\": [\n")
                entries.forEachIndexed { i, entry ->
                    append("    {\"query\": ").append(encode(entry.getValue("query")))
                    append(", \"store\": ").append(encode(entry.getValue("store"))).append(",\n")
                    append("      \"expected\": ").append(encode(answers[i].expected())).append(",\n")
                    listOf("songs", "albums", "artists").forEachIndexed { k, key ->
                        append("      \"").append(key).append("\": [")
                        val rows = entry.getValue(key).jsonArray
                        rows.forEachIndexed { n, row -> append(if (n == 0) "\n" else ",\n").append("        ").append(encode(row)) }
                        append(if (rows.isEmpty()) "]" else "\n      ]").append(if (k < 2) ",\n" else "\n")
                    }
                    append(if (i < entries.lastIndex) "    },\n" else "    }\n")
                }
                append("  ]\n}\n")
            },
        )
    }

    /** With YOIN_SEARCH_REPORT=<path>: the answers as JSON lines, and the time a page takes, to compare two rules. */
    private fun report() {
        val path = System.getenv("YOIN_SEARCH_REPORT") ?: return
        val out = StringBuilder()
        answers.forEach { a ->
            out.append(
                JsonObject(
                    linkedMapOf("query" to JsonPrimitive(a.query), "store" to JsonPrimitive(a.store)) + a.expected() +
                        ("total" to JsonPrimitive(a.rows.songs.size)) +
                        ("scores" to JsonArray(a.page.sections.map { JsonPrimitive("${it.section} ${it.score.tier} ${it.score.strength}") })) +
                        ("songs" to JsonArray(a.firstSongs.map { i -> a.rows.songs[i].let { JsonPrimitive("${it.title} / ${it.artist}") } })),
                ),
            ).append('\n')
        }
        // 300 rows of mixed scripts: about what three services' worth of a page is.
        val all = answers.flatMap { it.rows.songs }.distinctBy { listOf(it.title, it.artist, it.album) }.shuffled(java.util.Random(7))
        val page = SearchServiceRows(
            songs = all.take(200),
            albums = answers.flatMap { it.rows.albums }.take(60),
            artists = answers.flatMap { it.rows.artists }.take(40),
        )
        val queries = listOf("love", "dont stop me now", "blinding lights weeknd", "周杰伦", "七里香 周杰倫", "周杰伦七里香", "アイドル yoasobi")
        repeat(300) { queries.forEach { layout(it, page) } }
        queries.forEach { q ->
            val times = List(200) { System.nanoTime().let { t -> layout(q, page); System.nanoTime() - t } }.sorted()
            out.append("{\"timing\":\"$q\",\"rows\":300,\"medianUs\":${times[100] / 1000},\"p95Us\":${times[190] / 1000}}\n")
        }
        val cold = System.nanoTime().let { t -> layout("晴天 live", page); System.nanoTime() - t }
        out.append("{\"timing\":\"cold-ish\",\"us\":${cold / 1000}}\n")
        File(path).writeText(out.toString())
    }
}
