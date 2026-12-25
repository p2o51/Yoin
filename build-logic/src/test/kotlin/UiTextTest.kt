import com.gpo.yoin.strings.AndroidStrings
import com.gpo.yoin.strings.UiTextSources
import com.gpo.yoin.strings.placeholdersOf
import com.gpo.yoin.strings.readAndroidStrings
import com.gpo.yoin.strings.translationProblems
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class UiTextTest {
    @get:Rule val folder = TemporaryFolder()

    private fun read(body: String): AndroidStrings {
        folder.root.resolve("strings.xml").writeText(
            """<resources xmlns:xliff="urn:oasis:names:tc:xliff:document:1.2">$body</resources>""",
        )
        return readAndroidStrings(folder.root)
    }

    @Test
    fun readsTextsAsAndroidDoes() {
        val texts = read(
            """
            <string name="escapes">Couldn\\'t \\"read\\" it\\n100%% \\u00b7 \\@home</string>
            <string name="spaces">
                Two
                lines 　here
            </string>
            <string name="quoted">"  kept  " and  "'s"</string>
            <string name="markup">By <xliff:g id="name">%1${'$'}s</xliff:g>, <b>bold</b> &amp; more</string>
            """.replace("\\\\", "\\"),
        ).texts
        assertEquals("Couldn't \"read\" it\n100%% \u00b7 @home", texts["escapes"])
        assertEquals("Two lines here", texts["spaces"])
        assertEquals("  kept   and 's", texts["quoted"])
        assertEquals("By %1${'$'}s, bold & more", texts["markup"])
    }

    @Test
    fun namesWhatATranslationLacks() {
        val english = AndroidStrings(
            texts = mapOf("a" to "Hi %1${'$'}s", "b" to "Bye", "c" to "%d of %d"),
            plurals = mapOf("n" to mapOf("one" to "%d song", "other" to "%d songs")),
        )
        assertEquals(emptyList<String>(), translationProblems(english, english))
        val problems = translationProblems(
            english,
            AndroidStrings(texts = mapOf("a" to "Hi", "b" to " ", "x" to "?"), plurals = mapOf("n" to mapOf("one" to "1"))),
        )
        listOf("a: other", "b: empty", "c: no Chinese", "x: no English", "n: no \"other\"").forEach { expected ->
            assertTrue("$expected in $problems", problems.any { it.startsWith(expected) })
        }
    }

    @Test
    fun holdsPluralsToTheirPlaceholders() {
        fun problems(one: String, other: String, zh: String) = translationProblems(
            AndroidStrings(emptyMap(), mapOf("n" to mapOf("one" to one, "other" to other))),
            AndroidStrings(emptyMap(), mapOf("n" to mapOf("other" to zh))),
        )
        val songs = "%1${'$'}d songs"
        assertEquals(emptyList<String>(), problems("1 song", songs, "%1${'$'}d \u9996"))
        assertEquals(1, problems("1 song", songs, "%2${'$'}d \u9996").size)
        assertEquals(1, problems("1 song", songs, "\u9996").size)
        assertEquals(1, problems("%2${'$'}d song", songs, "%1${'$'}d \u9996").size)
    }

    @Test
    fun countsPlaceholders() {
        assertEquals(setOf("1:d", "2:d"), placeholdersOf("%d of %d"))
        assertEquals(placeholdersOf("%1${'$'}s %2${'$'}d"), placeholdersOf("%2${'$'}d %1${'$'}s"))
        assertEquals(emptySet<String>(), placeholdersOf("100%%"))
    }

    @Test
    fun writesKotlinThatKeepsTheText() {
        val strings = AndroidStrings(mapOf("price" to "\"${'$'}5\"\n\\"), emptyMap())
        val jvm = UiTextSources("p", "p.R").jvm(strings, strings)
        assertTrue(jvm, """if (chinese) "\"\${'$'}5\"\n\\" else""" in jvm)
        assertTrue("p.R.string.price" in UiTextSources("p", "p.R").android(strings))
    }
}
