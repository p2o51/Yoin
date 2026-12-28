package com.gpo.yoin.shared.data.plex

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.time.Duration.Companion.minutes

/** Does nothing unless the YOIN_PLEX_SMOKE_* variables are set (see [PlexLiveSmoke]). OkHttp engine. */
class PlexLiveSmokeTest {
    @Test
    fun should_talkToLiveServer_when_smokeVariablesSet() = runTest(timeout = 5.minutes) {
        PlexLiveSmoke.run(System::getenv).forEach { println("[smoke/jvm] $it") }
    }
}
