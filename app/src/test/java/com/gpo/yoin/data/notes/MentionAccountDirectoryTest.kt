package com.gpo.yoin.data.notes

import com.gpo.yoin.data.local.Profile
import com.gpo.yoin.shared.notes.MentionAccountRef
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MentionAccountDirectoryTest {

    private var profiles = listOf(
        Profile("home", "subsonic", "Home", "{}"),
        Profile("spotify", "spotify", "51", "{}"),
    )
    private var active: String? = "home"
    private val computed = mutableListOf<String>()

    private val directory = MentionAccountDirectory(
        profiles = { profiles },
        activeProfileId = { active },
        computeKey = { profile ->
            computed += profile.id
            if (profile.provider == "subsonic") "s-${profile.id}-${profile.credentialsJson.length}" else null
        },
    )

    @Test
    fun should_nameEachAccountByItsKey_workingEachOutOnce() = runTest {
        assertNull(directory.knownKeyOf("home"))
        assertEquals(MentionAccount("home", "subsonic", "s-home-2"), directory.current())
        assertEquals(
            listOf(MentionAccountRef("home", "subsonic", "s-home-2"), MentionAccountRef("spotify", "spotify", null)),
            directory.all(),
        )
        assertEquals("s-home-2", directory.keyOf("home"))
        assertEquals("s-home-2", directory.knownKeyOf("home"))
        assertEquals(listOf("home", "spotify"), computed)

        // an account edited (another server) is worked out again
        profiles = listOf(Profile("home", "subsonic", "Home", "{\"s\":1}"), profiles[1])
        assertEquals("s-home-7", directory.keyOf("home"))
        assertEquals(listOf("home", "spotify", "home"), computed)

        active = null
        assertNull(directory.current())
        assertNull(directory.keyOf("gone"))
    }
}
