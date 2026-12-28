package com.gpo.yoin.shared.data.plex

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.toKString
import kotlinx.coroutines.test.runTest
import platform.posix.getenv
import kotlin.test.Test
import kotlin.time.Duration.Companion.minutes

/**
 * Does nothing unless the YOIN_PLEX_SMOKE_* variables reach the simulator process (export them with SIMCTL_CHILD_ in
 * front; see [PlexLiveSmoke]). NSURLSession (Darwin) engine.
 */
class PlexLiveSmokeTest {
    @OptIn(ExperimentalForeignApi::class)
    @Test
    fun should_talkToLiveServer_when_smokeVariablesSet() = runTest(timeout = 5.minutes) {
        PlexLiveSmoke.run { getenv(it)?.toKString() }.forEach { println("[smoke/ios] $it") }
    }
}
