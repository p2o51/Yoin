package com.gpo.yoin.ui.inbox.image

import com.gpo.yoin.R
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.source.ServiceFeatureCatalog
import com.gpo.yoin.testutil.FakeMusicSource
import com.gpo.yoin.ui.common.UiText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 全部收进歌单 (YOI-97): shown only where Add to playlist is; what's left out said in the sheet. */
class InboxImageAddAllTest {

    @Test
    fun should_hideAddAll_when_theAccountInUseCantAddToPlaylists() {
        val apple = FakeMusicSource(id = MediaId.PROVIDER_APPLE_MUSIC, capabilities = ServiceFeatureCatalog.appleMusic.capabilities)
        val navidrome = FakeMusicSource(capabilities = ServiceFeatureCatalog.subsonic.capabilities)
        val spotify = FakeMusicSource(id = MediaId.PROVIDER_SPOTIFY, capabilities = ServiceFeatureCatalog.spotify.capabilities)

        assertFalse(InboxImageViewModel.canAddAll(hasPicker = true, source = apple))
        assertFalse(InboxImageViewModel.canAddAll(hasPicker = true, source = null))
        assertFalse(InboxImageViewModel.canAddAll(hasPicker = false, source = navidrome))
        assertTrue(InboxImageViewModel.canAddAll(hasPicker = true, source = navidrome))
        assertTrue(InboxImageViewModel.canAddAll(hasPicker = true, source = spotify))
    }

    @Test
    fun should_sayHowManyAreLeftOut_only_when_some_are() {
        assertNull(InboxImageViewModel.leftOutNote(0))
        assertEquals(UiText.Plural(R.plurals.inbox_image_add_all_left_out, 2, listOf(2)), InboxImageViewModel.leftOutNote(2))
    }
}
