package com.gpo.yoin.player.sing

import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.source.Capability
import com.gpo.yoin.data.source.ServiceFeatureCatalog
import com.gpo.yoin.data.source.plex.PlexUrls
import com.gpo.yoin.player.StreamDelivery
import com.gpo.yoin.shared.data.plex.PlexItemId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class SingProviderSelectorTest {
    private val onDevice = object : SingStreamProvider {
        override fun stream(request: SingRequest): Flow<SingStatus> = flowOf(SingStatus.Preparing())
    }
    private val lyra = object : SingStreamProvider {
        override fun stream(request: SingRequest): Flow<SingStatus> = flowOf(SingStatus.Preparing())
    }

    @Test
    fun should_declareSingForSubsonicAndPlex_when_catalogRead() {
        assertTrue(Capability.SING in ServiceFeatureCatalog.subsonic.capabilities)
        assertTrue(Capability.SING in ServiceFeatureCatalog.plex.capabilities)
        assertFalse(Capability.SING in ServiceFeatureCatalog.spotify.capabilities)
        assertFalse(Capability.SING in ServiceFeatureCatalog.appleMusic.capabilities)
        assertFalse(Capability.SING in ServiceFeatureCatalog.local.capabilities)
        assertFalse(SingProviderSelector.supportsSing(null))
    }

    @Test
    fun should_separateOnDevice_when_subsonicAndLyraOffline() {
        val selector = SingProviderSelector(onDevice, lyra) { false }
        assertSame(onDevice, selector.providerFor(MediaId.PROVIDER_SUBSONIC))
    }

    @Test
    fun should_useLyra_when_online() {
        val selector = SingProviderSelector(onDevice, lyra) { true }
        assertSame(lyra, selector.providerFor(MediaId.PROVIDER_SUBSONIC))
    }

    @Test
    fun should_separatePlexOnDevice_when_aLyraServerIsOnlineToo() {
        // Lyra has the Subsonic account's songs, not the Plex server's.
        for (lyraOnline in listOf(true, false)) {
            val selector = SingProviderSelector(onDevice, lyra) { lyraOnline }
            assertSame(onDevice, selector.providerFor(MediaId.PROVIDER_PLEX))
        }
    }

    @Test
    fun should_keepAPlexTrackByHowThePlayerHasTheSong_when_namingIt() {
        fun of(sizeBytes: Long, delivery: StreamDelivery?) = OnDeviceSingStreamProvider.plexDelivery(
            SingRequest(
                MediaId.plex("abc_301"),
                "p",
                PlexUrls.song("p", PlexItemId("abc", "301", null), 912, sizeBytes, 240_000),
            ),
        ) { delivery.takeIf { _ -> it == "abc_301" } }
        val mp3 = StreamDelivery(maxBitRateKbps = 128, format = "mp3")

        assertNull("the player hasn't opened it", of(40_000, null))
        val names = listOf(
            of(40_000, StreamDelivery.Original),
            of(50_000, StreamDelivery.Original),
            of(40_000, mp3),
            of(40_000, mp3.copy(maxBitRateKbps = 320)),
        )
        assertEquals("$names", names.size, names.toSet().size)
        assertEquals("", OnDeviceSingStreamProvider.plexDelivery(SingRequest(MediaId.subsonic("1"), "p")) { null })
    }

    @Test
    fun should_beUnavailable_when_spotifyOrAppleMusic() = runTest {
        val selector = SingProviderSelector(onDevice, lyra) { true }
        for (provider in listOf(MediaId.PROVIDER_SPOTIFY, MediaId.PROVIDER_APPLE_MUSIC, MediaId.PROVIDER_LOCAL)) {
            val p = selector.providerFor(provider)
            assertSame(UnavailableSingStreamProvider, p)
            val request = SingRequest(MediaId(provider, "x"), "p")
            assertEquals(SingStatus.Unavailable(SingUnavailableReason.ProviderUnsupported), p.stream(request).first())
            assertEquals(SingAvailability.Unavailable(SingUnavailableReason.ProviderUnsupported), p.availability())
        }
    }
}
