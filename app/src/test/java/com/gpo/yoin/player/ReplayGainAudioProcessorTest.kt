package com.gpo.yoin.player

import android.media.MediaFormat
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.Timeline
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.mediacodec.MediaCodecUtil
import com.gpo.yoin.data.model.ReplayGain
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.MediaCodecInfoBuilder
import org.robolectric.shadows.ShadowMediaCodecList

@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
class ReplayGainAudioProcessorTest {

    private class SingleItemTimeline(
        private val item: MediaItem,
        private val uid: Any,
    ) : Timeline() {
        override fun getWindowCount(): Int = 1
        override fun getPeriodCount(): Int = 1
        override fun getWindow(windowIndex: Int, window: Window, defaultPositionProjectionUs: Long): Window =
            window.set(
                uid,
                item,
                null,
                C.TIME_UNSET,
                C.TIME_UNSET,
                C.TIME_UNSET,
                true,
                false,
                null,
                0L,
                C.TIME_UNSET,
                0,
                0,
                0L,
            )

        override fun getPeriod(periodIndex: Int, period: Period, setIds: Boolean): Period =
            period.set(uid, uid, 0, C.TIME_UNSET, 0L)

        override fun getIndexOfPeriod(uid: Any): Int = if (uid == this.uid) 0 else C.INDEX_UNSET
        override fun getUidOfPeriod(periodIndex: Int): Any = uid
    }

    @Before
    fun setUp() {
        ShadowMediaCodecList.reset()
        MediaCodecUtil.clearDecoderInfoCache()
    }

    @After
    fun tearDown() {
        ShadowMediaCodecList.reset()
        MediaCodecUtil.clearDecoderInfoCache()
    }

    private fun pcm16Buffer(vararg samples: Short): ByteBuffer =
        ByteBuffer.allocateDirect(samples.size * 2).order(ByteOrder.nativeOrder()).apply {
            samples.forEach(::putShort)
            flip()
        }

    private fun pcmFloatBuffer(vararg samples: Float): ByteBuffer =
        ByteBuffer.allocateDirect(samples.size * 4).order(ByteOrder.nativeOrder()).apply {
            samples.forEach(::putFloat)
            flip()
        }

    private fun flushForTrack(
        processor: ReplayGainAudioProcessor,
        mediaId: String,
    ) {
        val item = MediaItem.Builder().setMediaId(mediaId).build()
        val uid = "uid-$mediaId"
        val metadata = AudioProcessor.StreamMetadata.Builder()
            .setTimeline(SingleItemTimeline(item, uid))
            .setPeriodUid(uid)
            .setPositionOffsetUs(0L)
            .build()
        processor.flush(metadata)
    }

    @Test
    fun should_acceptPcm16AndPcmFloatAndRejectUnsupportedEncodings_when_configuring() {
        val processor = ReplayGainAudioProcessor(
            settings = { ReplayGainSettings(ReplayGainMode.Track, preampDb = 0f) },
            gainFor = { null },
        )

        val pcm16 = AudioProcessor.AudioFormat(44_100, 2, C.ENCODING_PCM_16BIT)
        assertEquals(pcm16, processor.configure(pcm16))
        assertTrue(processor.isActive)

        val pcmFloat = AudioProcessor.AudioFormat(48_000, 2, C.ENCODING_PCM_FLOAT)
        assertEquals(pcmFloat, processor.configure(pcmFloat))
        assertTrue(processor.isActive)

        val unsupported = AudioProcessor.AudioFormat(48_000, 2, C.ENCODING_PCM_24BIT)
        assertEquals(AudioProcessor.AudioFormat.NOT_SET, processor.configure(unsupported))
        assertFalse(processor.isActive)
    }

    @Test
    fun should_scaleAndClampPcm16SamplesAndBypassAtUnity_when_processingBuffers() {
        var currentSettings = ReplayGainSettings(ReplayGainMode.Track, preampDb = 0f)
        val gains = mapOf(
            // -6.0206 dB is linear 0.5
            "half" to ReplayGain(trackGainDb = -6.0206f),
            // +6.0206 dB is linear 2.0 (triggers Short clamping near full scale)
            "boost" to ReplayGain(trackGainDb = 6.0206f),
        )
        val processor = ReplayGainAudioProcessor(
            settings = { currentSettings },
            gainFor = { gains[it.mediaId] },
        )
        processor.configure(AudioProcessor.AudioFormat(44_100, 1, C.ENCODING_PCM_16BIT))

        // 1. Half-gain scaling.
        flushForTrack(processor, "half")
        processor.queueInput(pcm16Buffer(10_000, -10_000, 0))
        val outHalf = processor.output.order(ByteOrder.nativeOrder())
        assertEquals(5_000.toShort(), outHalf.short)
        assertEquals((-5_000).toShort(), outHalf.short)
        assertEquals(0.toShort(), outHalf.short)

        // 2. Boost clamping to [Short.MIN_VALUE, Short.MAX_VALUE].
        flushForTrack(processor, "boost")
        processor.queueInput(pcm16Buffer(20_000, -20_000, 1_000))
        val outBoost = processor.output.order(ByteOrder.nativeOrder())
        assertEquals(Short.MAX_VALUE, outBoost.short)
        assertEquals(Short.MIN_VALUE, outBoost.short)
        assertEquals(2_000.toShort(), outBoost.short)

        // 3. Switching mode to Off mid-track takes effect immediately on the next buffer (unity bypass).
        currentSettings = ReplayGainSettings(ReplayGainMode.Off, preampDb = 4f)
        processor.queueInput(pcm16Buffer(12_345, -23_456))
        val outBypass = processor.output.order(ByteOrder.nativeOrder())
        assertEquals(12_345.toShort(), outBypass.short)
        assertEquals((-23_456).toShort(), outBypass.short)

        // 4. Empty input leaves output empty; reset clears state cleanly.
        processor.queueInput(pcm16Buffer())
        assertFalse(processor.output.hasRemaining())
        processor.reset()
        assertFalse(processor.isActive)
    }

    @Test
    fun should_scaleAndClampPcmFloatSamples_when_processingFloatBuffers() {
        val processor = ReplayGainAudioProcessor(
            settings = { ReplayGainSettings(ReplayGainMode.Track, preampDb = 0f) },
            gainFor = { ReplayGain(trackGainDb = 6.0206f) }, // ×2.0
        )
        processor.configure(AudioProcessor.AudioFormat(48_000, 1, C.ENCODING_PCM_FLOAT))
        flushForTrack(processor, "float-track")

        processor.queueInput(pcmFloatBuffer(0.25f, -0.25f, 0.8f, -0.9f))
        val out = processor.output.order(ByteOrder.nativeOrder())

        assertEquals(0.5f, out.float, 1e-3f)
        assertEquals(-0.5f, out.float, 1e-3f)
        assertEquals(1.0f, out.float, 1e-6f)
        assertEquals(-1.0f, out.float, 1e-6f)
    }

    @Test
    fun should_fallBackToEac3DecoderForAtmosJocOnlyWhenJocIsMissing_when_selectingCodecs() {
        // Device exposes only audio/eac3 (e.g. Pixel Tablet c2.dolby.eac3.decoder), not audio/eac3-joc.
        val eac3Caps = MediaCodecInfoBuilder.CodecCapabilitiesBuilder.newBuilder()
            .setMediaFormat(MediaFormat.createAudioFormat(MimeTypes.AUDIO_E_AC3, 48_000, 6))
            .build()
        val eac3Codec = MediaCodecInfoBuilder.newBuilder()
            .setName("c2.dolby.eac3.decoder")
            .setCapabilities(eac3Caps)
            .build()
        ShadowMediaCodecList.addCodec(eac3Codec)
        MediaCodecUtil.clearDecoderInfoCache()

        val fallback = DolbyAtmosCodecSelector.getDecoderInfos(
            mimeType = MimeTypes.AUDIO_E_AC3_JOC,
            requiresSecureDecoder = false,
            requiresTunnelingDecoder = false,
        )
        assertEquals(listOf("c2.dolby.eac3.decoder"), fallback.map { it.name })

        // Non-JOC MIME types without a decoder must NOT fall back to E-AC-3.
        val unrelated = DolbyAtmosCodecSelector.getDecoderInfos(
            mimeType = MimeTypes.AUDIO_AC4,
            requiresSecureDecoder = false,
            requiresTunnelingDecoder = false,
        )
        assertTrue(unrelated.isEmpty())
    }

    @Test
    fun should_preferNativeAtmosJocDecoderWithoutFallingBack_when_jocDecoderIsPresent() {
        val eac3Caps = MediaCodecInfoBuilder.CodecCapabilitiesBuilder.newBuilder()
            .setMediaFormat(MediaFormat.createAudioFormat(MimeTypes.AUDIO_E_AC3, 48_000, 6))
            .build()
        val eac3Codec = MediaCodecInfoBuilder.newBuilder()
            .setName("c2.dolby.eac3.decoder")
            .setCapabilities(eac3Caps)
            .build()
        val jocCaps = MediaCodecInfoBuilder.CodecCapabilitiesBuilder.newBuilder()
            .setMediaFormat(MediaFormat.createAudioFormat(MimeTypes.AUDIO_E_AC3_JOC, 48_000, 6))
            .build()
        val jocCodec = MediaCodecInfoBuilder.newBuilder()
            .setName("c2.dolby.joc.decoder")
            .setCapabilities(jocCaps)
            .build()
        ShadowMediaCodecList.addCodec(eac3Codec)
        ShadowMediaCodecList.addCodec(jocCodec)
        MediaCodecUtil.clearDecoderInfoCache()

        val nativeJoc = DolbyAtmosCodecSelector.getDecoderInfos(
            mimeType = MimeTypes.AUDIO_E_AC3_JOC,
            requiresSecureDecoder = false,
            requiresTunnelingDecoder = false,
        )
        assertEquals(listOf("c2.dolby.joc.decoder"), nativeJoc.map { it.name })
    }
}
