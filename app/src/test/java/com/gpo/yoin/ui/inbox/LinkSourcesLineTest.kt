package com.gpo.yoin.ui.inbox

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.gpo.yoin.R
import com.gpo.yoin.shared.openin.YoinMusicLinkService
import com.gpo.yoin.ui.openin.serviceNameRes
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The "+" sheet's sources line (YOI-63): the big four named first, the rest counted, from the parser's services. */
@RunWith(RobolectricTestRunner::class)
class LinkSourcesLineTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()

    private fun text(enabled: List<YoinMusicLinkService>): String {
        val line = linkSourcesLine(enabled)
        val names = line.named.joinToString(context.getString(R.string.inbox_sheet_paste_sources_separator)) {
            context.getString(serviceNameRes(it))
        }
        return if (line.more == 0) {
            context.getString(R.string.inbox_sheet_paste_sources, names)
        } else {
            context.resources.getQuantityString(R.plurals.inbox_sheet_paste_sources_more, line.more, names, line.more, line.total)
        }
    }

    @Test
    fun should_nameTheBigFourFirst_and_countTheRest() {
        val line = linkSourcesLine(YoinMusicLinkService.entries)
        assertEquals(
            listOf(YoinMusicLinkService.Spotify, YoinMusicLinkService.AppleMusic, YoinMusicLinkService.QQMusic, YoinMusicLinkService.NetEaseMusic),
            line.named,
        )
        assertEquals(YoinMusicLinkService.entries.size - 4, line.more)
        assertEquals(YoinMusicLinkService.entries.size, line.total)
    }

    @Test
    fun should_fillFromTheRest_and_countNothing_when_fewAreOn() {
        val line = linkSourcesLine(listOf(YoinMusicLinkService.Deezer, YoinMusicLinkService.Spotify, YoinMusicLinkService.Tidal))
        assertEquals(listOf(YoinMusicLinkService.Spotify, YoinMusicLinkService.Tidal, YoinMusicLinkService.Deezer), line.named)
        assertEquals(0, line.more)
    }

    @Config(qualifiers = "en-rUS")
    @Test
    fun should_readAsTheOwnerWroteIt_inEnglish() {
        assertEquals(
            "Works with links from Spotify, Apple Music, QQ Music, NetEase Cloud Music and 5 more",
            text(YoinMusicLinkService.entries),
        )
        assertEquals("Works with links from Spotify, TIDAL", text(listOf(YoinMusicLinkService.Spotify, YoinMusicLinkService.Tidal)))
    }

    @Config(qualifiers = "zh-rCN")
    @Test
    fun should_readAsTheOwnerWroteIt_inChinese() {
        assertEquals("支持 Spotify、Apple Music、QQ 音乐、网易云音乐等 9 个平台的链接", text(YoinMusicLinkService.entries))
    }
}
