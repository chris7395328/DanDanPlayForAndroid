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
        val mb = 1024L * 1024L
        val cfg32Default = ExoPlaybackConfig.forArchitecture(is64Bit = false)
        assertEquals(20_000, cfg32Default.minBufferMs)
        assertEquals(45_000, cfg32Default.maxBufferMs)
        assertEquals(1_500, cfg32Default.bufferForPlaybackMs)
        assertEquals(3_500, cfg32Default.bufferForPlaybackAfterRebufferMs)
        assertEquals((48L * mb).toInt(), cfg32Default.targetBufferBytes)
        assertEquals(24, cfg32Default.assCacheSizeMb)
        assertEquals(4_000, cfg32Default.assGlyphSize)
        assertEquals(1280 * 720, cfg32Default.assMaxRenderPixels)
        assertEquals((40L * mb).toInt(), cfg32Default.maxSingleFontBytes)
        assertEquals(96L * mb, cfg32Default.maxTotalFontBytes)

        val cfg32SmallHeap = ExoPlaybackConfig.forArchitecture(is64Bit = false, maxHeapBytes = 128L * mb)
        assertEquals((36L * mb).toInt(), cfg32SmallHeap.targetBufferBytes)
        assertEquals(96L * mb, cfg32SmallHeap.maxTotalFontBytes)

        val cfg32MidHeap = ExoPlaybackConfig.forArchitecture(is64Bit = false, maxHeapBytes = 256L * mb)
        assertEquals((64L * mb).toInt(), cfg32MidHeap.targetBufferBytes)
        assertEquals(96L * mb, cfg32MidHeap.maxTotalFontBytes)

        val cfg32LargeHeap = ExoPlaybackConfig.forArchitecture(is64Bit = false, maxHeapBytes = 512L * mb)
        assertEquals((64L * mb).toInt(), cfg32LargeHeap.targetBufferBytes)
        assertEquals(128L * mb, cfg32LargeHeap.maxTotalFontBytes)

        val cfg64Default = ExoPlaybackConfig.forArchitecture(is64Bit = true)
        assertEquals(20_000, cfg64Default.minBufferMs)
        assertEquals(45_000, cfg64Default.maxBufferMs)
        assertEquals(1_500, cfg64Default.bufferForPlaybackMs)
        assertEquals(3_500, cfg64Default.bufferForPlaybackAfterRebufferMs)
        assertEquals((96L * mb).toInt(), cfg64Default.targetBufferBytes)
        assertEquals(64, cfg64Default.assCacheSizeMb)
        assertEquals(8_000, cfg64Default.assGlyphSize)
        assertEquals(1920 * 1080, cfg64Default.assMaxRenderPixels)
        assertEquals((64L * mb).toInt(), cfg64Default.maxSingleFontBytes)
        assertEquals(256L * mb, cfg64Default.maxTotalFontBytes)

        val cfg64SmallHeap = ExoPlaybackConfig.forArchitecture(is64Bit = true, maxHeapBytes = 128L * mb)
        assertEquals((64L * mb).toInt(), cfg64SmallHeap.targetBufferBytes)

        val cfg64MidHeap = ExoPlaybackConfig.forArchitecture(is64Bit = true, maxHeapBytes = 256L * mb)
        assertEquals((64L * mb).toInt(), cfg64MidHeap.targetBufferBytes)

        val cfg64LargeHeap = ExoPlaybackConfig.forArchitecture(is64Bit = true, maxHeapBytes = 512L * mb)
        assertEquals((128L * mb).toInt(), cfg64LargeHeap.targetBufferBytes)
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

        org.junit.Assert.assertFalse(budget.canFitSingle(0))
        org.junit.Assert.assertFalse(budget.tryConsume(0))
        org.junit.Assert.assertFalse(budget.tryConsume(-10))
        org.junit.Assert.assertFalse(budget.tryConsume(101))
        org.junit.Assert.assertTrue(budget.canFitSingle(90))
        org.junit.Assert.assertTrue(budget.tryConsume(90))
        org.junit.Assert.assertFalse(budget.canFitSingle(70))
        org.junit.Assert.assertFalse(budget.tryConsume(70))
        org.junit.Assert.assertTrue(budget.tryConsume(60))
        org.junit.Assert.assertFalse(budget.tryConsume(1))
    }

    @Test
    fun assFontAttachmentMatcherHandlesStandardMixedCaseAndExtensions() {
        val standardMimes = listOf(
            "font/ttf",
            "application/x-truetype-font",
            "application/vnd.ms-opentype",
            "font/collection",
            "application/x-font-truetype",
            "application/x-font-otf",
            "application/font-opentype"
        )
        for (mime in standardMimes) {
            org.junit.Assert.assertTrue("Expected font match for $mime", AssFontAttachmentMatcher.isFontAttachment("font_bin", mime))
        }

        org.junit.Assert.assertTrue(
            AssFontAttachmentMatcher.isFontAttachment(
                fileName = "subfont",
                mimeType = "Application/X-TrueType-Font; charset=binary"
            )
        )
        org.junit.Assert.assertTrue(AssFontAttachmentMatcher.isFontAttachment("Noto.ttf", "application/octet-stream"))
        org.junit.Assert.assertTrue(AssFontAttachmentMatcher.isFontAttachment("Mincho.otf", null))
        org.junit.Assert.assertTrue(AssFontAttachmentMatcher.isFontAttachment("Meiryo.TTC", "application/octet-stream"))
        org.junit.Assert.assertTrue(AssFontAttachmentMatcher.isFontAttachment("web.woff2", null))

        org.junit.Assert.assertFalse(AssFontAttachmentMatcher.isFontAttachment("cover.jpg", "image/jpeg"))
        org.junit.Assert.assertFalse(AssFontAttachmentMatcher.isFontAttachment("fake.ttf", "image/png"))
        org.junit.Assert.assertFalse(AssFontAttachmentMatcher.isFontAttachment("readme.txt", "text/plain"))
        org.junit.Assert.assertFalse(AssFontAttachmentMatcher.isFontAttachment("image.png", "application/octet-stream"))
        org.junit.Assert.assertFalse(AssFontAttachmentMatcher.isFontAttachment("notes.txt", "application/octet-stream"))
        org.junit.Assert.assertTrue(AssFontAttachmentMatcher.isDefinitelyNonFontMime("IMAGE/JPEG; quality=90"))
        org.junit.Assert.assertFalse(AssFontAttachmentMatcher.isDefinitelyNonFontMime("application/octet-stream"))
    }

    @Test
    fun assFontConfigHelperEscapesPathsAndAddsCjkAliases() {
        val xml = AssFontConfigHelper.buildFontsConfigXml("/data/user/0/a&b<c>\"d'e/cache")
        org.junit.Assert.assertTrue(xml.contains("<cachedir>/data/user/0/a&amp;b&lt;c&gt;&quot;d&apos;e/cache</cachedir>"))
        org.junit.Assert.assertTrue(xml.contains("<dir>/system/fonts</dir>"))
        org.junit.Assert.assertTrue(xml.contains("<family>MS PGothic</family>"))
        org.junit.Assert.assertTrue(xml.contains("<family>Noto Sans CJK JP</family>"))
        org.junit.Assert.assertTrue(xml.contains("<family>Noto Serif CJK JP</family>"))
    }

    @Test
    fun exoVideoDisplaySizeHelperAppliesSampleAspectRatioSafely() {
        assertEquals(1920 to 1080, ExoVideoDisplaySizeHelper.computeDisplaySize(1920, 1080, 1f))
        assertEquals(853 to 480, ExoVideoDisplaySizeHelper.computeDisplaySize(720, 480, 1.185f))
        assertEquals(1920 to 1080, ExoVideoDisplaySizeHelper.computeDisplaySize(1920, 810, 0.75f))
        assertEquals(0 to 0, ExoVideoDisplaySizeHelper.computeDisplaySize(0, 0, 1.5f))
        assertEquals(1280 to 720, ExoVideoDisplaySizeHelper.computeDisplaySize(1280, 720, Float.NaN))
        assertEquals(1280 to 720, ExoVideoDisplaySizeHelper.computeDisplaySize(1280, 720, -1f))
    }

    @Test
    fun matroskaExtractorDeclaresExpectedReflectionFields() {
        val clazz = androidx.media3.extractor.mkv.MatroskaExtractor::class.java
        org.junit.Assert.assertNotNull(clazz.getDeclaredField("extractorOutput"))
        org.junit.Assert.assertNotNull(clazz.getDeclaredField("subtitleSample"))
        org.junit.Assert.assertNotNull(clazz.getDeclaredField("seekEntryId"))
        org.junit.Assert.assertNotNull(clazz.getDeclaredField("seekEntryPosition"))
        org.junit.Assert.assertNotNull(clazz.getDeclaredField("sentSeekMap"))
        org.junit.Assert.assertNotNull(clazz.getDeclaredField("haveOutputSample"))
    }
}
