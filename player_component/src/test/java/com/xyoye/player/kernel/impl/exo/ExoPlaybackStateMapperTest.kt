package com.xyoye.player.kernel.impl.exo

import androidx.media3.common.Player
import com.xyoye.data_component.enums.PlayState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 *    author: xyoye1997@outlook.com
 *    time  : 2026/10/30
 *    desc  : EXO 播放状态映射测试
 */
class ExoPlaybackStateMapperTest {

    /**
     * 验证首次就绪且实际播放时进入播放状态。
     */
    @Test
    fun readyAndPlayingMapsToPlaying() {
        val mapper = ExoPlaybackStateMapper()

        val playState = mapper.map(Player.STATE_READY, isPlaying = true)

        assertEquals(PlayState.STATE_PLAYING, playState)
    }

    /**
     * 验证暂停状态下重新渲染首帧仍保持暂停。
     */
    @Test
    fun readyAndPausedMapsToPaused() {
        val mapper = ExoPlaybackStateMapper()

        val playState = mapper.map(Player.STATE_READY, isPlaying = false)

        assertEquals(PlayState.STATE_PAUSED, playState)
    }

    /**
     * 验证缓冲期间控制层保持暂停。
     */
    @Test
    fun bufferingMapsToBufferingPaused() {
        val mapper = ExoPlaybackStateMapper()

        val playState = mapper.map(Player.STATE_BUFFERING, isPlaying = false)

        assertEquals(PlayState.STATE_BUFFERING_PAUSED, playState)
    }

    /**
     * 验证缓冲结束并继续播放时进入缓冲恢复状态。
     */
    @Test
    fun playingAfterBufferingMapsToBufferingPlaying() {
        val mapper = ExoPlaybackStateMapper()
        mapper.map(Player.STATE_BUFFERING, isPlaying = false)

        val playState = mapper.map(Player.STATE_READY, isPlaying = true)

        assertEquals(PlayState.STATE_BUFFERING_PLAYING, playState)
    }

    /**
     * 验证缓冲结束但仍暂停时不会错误恢复播放。
     */
    @Test
    fun pausedAfterBufferingMapsToPaused() {
        val mapper = ExoPlaybackStateMapper()
        mapper.map(Player.STATE_BUFFERING, isPlaying = false)

        val playState = mapper.map(Player.STATE_READY, isPlaying = false)

        assertEquals(PlayState.STATE_PAUSED, playState)
    }

    /**
     * 验证 Surface 重绑产生的重复暂停状态不会再次通知控制层。
     */
    @Test
    fun repeatedPausedStateIsIgnored() {
        val mapper = ExoPlaybackStateMapper()
        mapper.map(Player.STATE_READY, isPlaying = false)

        val playState = mapper.map(Player.STATE_READY, isPlaying = false)

        assertNull(playState)
    }

    @Test
    fun exoPlaybackConfigTunesBufferAndAssCacheByArchitecture() {
        val cfg32 = ExoPlaybackConfig.forArchitecture(is64Bit = false)
        assertEquals(20_000, cfg32.minBufferMs)
        assertEquals(45_000, cfg32.maxBufferMs)
        assertEquals(1_500, cfg32.bufferForPlaybackMs)
        assertEquals(3_500, cfg32.bufferForPlaybackAfterRebufferMs)
        assertEquals(36 * 1024 * 1024, cfg32.targetBufferBytes)
        assertEquals(24, cfg32.assCacheSizeMb)
        assertEquals(4_000, cfg32.assGlyphSize)
        assertEquals(1280 * 720, cfg32.assMaxRenderPixels)
        assertEquals(24 * 1024 * 1024, cfg32.maxSingleFontBytes)
        assertEquals(48L * 1024 * 1024, cfg32.maxTotalFontBytes)

        val cfg64 = ExoPlaybackConfig.forArchitecture(is64Bit = true)
        assertEquals(20_000, cfg64.minBufferMs)
        assertEquals(45_000, cfg64.maxBufferMs)
        assertEquals(1_500, cfg64.bufferForPlaybackMs)
        assertEquals(3_500, cfg64.bufferForPlaybackAfterRebufferMs)
        assertEquals(64 * 1024 * 1024, cfg64.targetBufferBytes)
        assertEquals(64, cfg64.assCacheSizeMb)
        assertEquals(8_000, cfg64.assGlyphSize)
        assertEquals(1920 * 1080, cfg64.assMaxRenderPixels)
        assertEquals(48 * 1024 * 1024, cfg64.maxSingleFontBytes)
        assertEquals(128L * 1024 * 1024, cfg64.maxTotalFontBytes)
    }

    @Test
    fun assRenderThrottleGatesInactiveAndHighFrequencyTicks() {
        val throttle = AssRenderThrottle()

        // Inactive ASS track never dispatches
        org.junit.Assert.assertFalse(throttle.shouldDispatch(isAssActive = false, mediaTimeUs = 1_000_000L, offsetUs = 0L))

        // First active frame dispatches immediately
        org.junit.Assert.assertTrue(throttle.shouldDispatch(isAssActive = true, mediaTimeUs = 1_000_000L, offsetUs = 0L))

        // Sub-33ms ticks are throttled
        org.junit.Assert.assertFalse(throttle.shouldDispatch(isAssActive = true, mediaTimeUs = 1_010_000L, offsetUs = 0L))
        org.junit.Assert.assertFalse(throttle.shouldDispatch(isAssActive = true, mediaTimeUs = 1_032_000L, offsetUs = 0L))

        // >= 33ms tick dispatches
        org.junit.Assert.assertTrue(throttle.shouldDispatch(isAssActive = true, mediaTimeUs = 1_033_000L, offsetUs = 0L))

        // Backward seek dispatches immediately
        org.junit.Assert.assertTrue(throttle.shouldDispatch(isAssActive = true, mediaTimeUs = 500_000L, offsetUs = 0L))

        // Forward discontinuity >= 150ms dispatches immediately
        org.junit.Assert.assertTrue(throttle.shouldDispatch(isAssActive = true, mediaTimeUs = 700_000L, offsetUs = 0L))

        // Offset change dispatches immediately even with same mediaTimeUs
        org.junit.Assert.assertTrue(throttle.shouldDispatch(isAssActive = true, mediaTimeUs = 700_000L, offsetUs = 250_000L))

        // Reset triggers immediate dispatch again
        throttle.reset()
        org.junit.Assert.assertTrue(throttle.shouldDispatch(isAssActive = true, mediaTimeUs = 700_000L, offsetUs = 250_000L))
    }

    @Test
    fun assDialoguePacketParserParsesValidAndRejectsMalformed() {
        val rawDot = "12,0:00:05.25,0,Default,,0,0,0,,Hello World".toByteArray(Charsets.UTF_8)
        val parsedDot = AssDialoguePacketParser.parse(rawDot, rawDot.size)
        org.junit.Assert.assertNotNull(parsedDot)
        assertEquals(5_250_000L, parsedDot!!.endTimeUs)
        assertEquals("0,Default,,0,0,0,,Hello World", parsedDot.data.decodeToString())

        val rawColon = "1,01:02:03:04,0,Default,,0,0,0,,Line".toByteArray(Charsets.UTF_8)
        val parsedColon = AssDialoguePacketParser.parse(rawColon, rawColon.size)
        org.junit.Assert.assertNotNull(parsedColon)
        assertEquals(3_723_040_000L, parsedColon!!.endTimeUs)
        assertEquals("0,Default,,0,0,0,,Line", parsedColon.data.decodeToString())

        // Malformed inputs safely return null
        org.junit.Assert.assertNull(AssDialoguePacketParser.parse(ByteArray(0), 0))
        val badTime = "1,not_a_time,0,Default,,0,0,0,,Bad".toByteArray(Charsets.UTF_8)
        org.junit.Assert.assertNull(AssDialoguePacketParser.parse(badTime, badTime.size))
        val missingComma = "1,0:00:05.00".toByteArray(Charsets.UTF_8)
        org.junit.Assert.assertNull(AssDialoguePacketParser.parse(missingComma, missingComma.size))
    }

    @Test
    fun assFontBudgetEnforcesSingleAndTotalLimits() {
        val budget = AssFontBudget(maxSingleBytes = 100, maxTotalBytes = 150L)

        org.junit.Assert.assertFalse(budget.tryConsume(0))
        org.junit.Assert.assertFalse(budget.tryConsume(-10))
        org.junit.Assert.assertFalse(budget.tryConsume(101))
        org.junit.Assert.assertTrue(budget.tryConsume(90))
        org.junit.Assert.assertFalse(budget.tryConsume(70))
        org.junit.Assert.assertTrue(budget.tryConsume(60))
        org.junit.Assert.assertFalse(budget.tryConsume(1))
    }

    @Test
    fun matroskaExtractorDeclaresExpectedReflectionFields() {
        val clazz = androidx.media3.extractor.mkv.MatroskaExtractor::class.java
        org.junit.Assert.assertNotNull(clazz.getDeclaredField("extractorOutput"))
        org.junit.Assert.assertNotNull(clazz.getDeclaredField("subtitleSample"))
    }
}
