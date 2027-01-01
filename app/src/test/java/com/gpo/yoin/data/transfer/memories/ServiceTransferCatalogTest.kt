package com.gpo.yoin.data.transfer.memories

import com.gpo.yoin.data.remote.applemusic.AppleMusicApiException
import com.gpo.yoin.data.remote.applemusic.AppleMusicApiFailure
import com.gpo.yoin.data.source.spotify.SpotifyRateLimitException
import com.gpo.yoin.shared.portability.memories.PauseReason
import java.io.IOException
import java.net.UnknownHostException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Which refusals are waited out, and which mean the song isn't there. */
class ServiceTransferCatalogTest {
    private fun reason(error: Throwable) = ServiceTransferCatalog.pauseOf(error)?.reason

    private fun apple(failure: AppleMusicApiFailure) = AppleMusicApiException(failure)

    @Test
    fun should_wait_when_aServiceLimitsOrTheNetworkIsGone() {
        assertEquals(PauseReason.Limited, reason(apple(AppleMusicApiFailure.RateLimited)))
        assertEquals(PauseReason.Offline, reason(apple(AppleMusicApiFailure.Http(503))))
        assertEquals(PauseReason.Offline, reason(UnknownHostException("api.music.apple.com")))
        assertEquals(PauseReason.Offline, reason(IOException("reset")))
        assertEquals(PauseReason.SignedOut, reason(apple(AppleMusicApiFailure.UserAuthorizationRequired)))
    }

    @Test
    fun should_waitAsLongAsSpotifySays() {
        val pause = ServiceTransferCatalog.pauseOf(SpotifyRateLimitException(retryAfterSeconds = 42, endpoint = "search"))
        assertEquals(PauseReason.Limited, pause?.reason)
        assertEquals(42_000L, pause?.retryAfterMs)
    }

    @Test
    fun should_goOn_when_theServiceAnsweredNo() {
        assertNull(reason(apple(AppleMusicApiFailure.Http(404))))
        assertNull(reason(IllegalStateException("odd answer")))
    }
}
