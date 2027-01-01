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
        assertEquals(48, cfg32Default.assCacheSizeMb)
        assertEquals(6_000, cfg32Default.assGlyphSize)
        assertEquals(0, cfg32Default.assMaxRenderPixels)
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
        assertEquals(96, cfg64Default.assCacheSizeMb)
        assertEquals(10_000, cfg64Default.assGlyphSize)
        assertEquals(0, cfg64Default.assMaxRenderPixels)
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
    fun assFontAttachmentMatcherDetectsFontMagicHeaders() {
        org.junit.Assert.assertTrue(AssFontAttachmentMatcher.hasFontMagicHeader(byteArrayOf(0x00, 0x01, 0x00, 0x00)))
        org.junit.Assert.assertTrue(AssFontAttachmentMatcher.hasFontMagicHeader("true".toByteArray(Charsets.US_ASCII)))
        org.junit.Assert.assertTrue(AssFontAttachmentMatcher.hasFontMagicHeader("OTTO".toByteArray(Charsets.US_ASCII)))
        org.junit.Assert.assertTrue(AssFontAttachmentMatcher.hasFontMagicHeader("ttcf".toByteArray(Charsets.US_ASCII)))
        org.junit.Assert.assertTrue(AssFontAttachmentMatcher.hasFontMagicHeader("wOFF".toByteArray(Charsets.US_ASCII)))
        org.junit.Assert.assertTrue(AssFontAttachmentMatcher.hasFontMagicHeader("wOF2".toByteArray(Charsets.US_ASCII)))
        org.junit.Assert.assertTrue(AssFontAttachmentMatcher.hasFontMagicHeader(byteArrayOf(0x80.toByte(), 0x01, 0x10, 0x00)))

        // Reject non-font headers and too-short slices
        org.junit.Assert.assertFalse(AssFontAttachmentMatcher.hasFontMagicHeader(byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte())))
        org.junit.Assert.assertFalse(AssFontAttachmentMatcher.hasFontMagicHeader(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte())))
        org.junit.Assert.assertFalse(AssFontAttachmentMatcher.hasFontMagicHeader("text".toByteArray(Charsets.US_ASCII)))
        org.junit.Assert.assertFalse(AssFontAttachmentMatcher.hasFontMagicHeader(byteArrayOf(0x00), 1))
        org.junit.Assert.assertFalse(AssFontAttachmentMatcher.hasFontMagicHeader(ByteArray(0), 0))
    }

    @Test
    fun eofAttachmentsSeekPlannerHandlesBeforeCuesAfterCuesSecondarySeekHeadAndEof() {
        val pos = androidx.media3.extractor.PositionHolder()
        val fileLen = 1_000_000L

        // 1. Attachments right BEFORE Cues (currentPosition is at end of Cues > attachmentsPos)
        val beforeCues = EofAttachmentsSeekPlanner()
        beforeCues.onSeekEntry(EofAttachmentsSeekPlanner.ID_ATTACHMENTS, 900_000L, 40L)
        pos.position = 5_000L // Cluster 1 return offset
        val r1 = beforeCues.maybeIntercept(
            inputLength = fileLen,
            currentPosition = 980_000L,
            result = androidx.media3.extractor.Extractor.RESULT_SEEK,
            seekPosition = pos,
            sentSeekMap = true,
            clusterStartedWithoutCues = false,
            canIntercept = true
        )
        assertEquals(androidx.media3.extractor.Extractor.RESULT_SEEK, r1)
        assertEquals(900_000L, pos.position)
        org.junit.Assert.assertTrue(beforeCues.onAttachmentsEnd())
        val r1Back = beforeCues.maybeIntercept(fileLen, 950_000L, androidx.media3.extractor.Extractor.RESULT_CONTINUE, pos, true, false, true)
        assertEquals(androidx.media3.extractor.Extractor.RESULT_SEEK, r1Back)
        assertEquals(5_000L, pos.position)

        // 2. Attachments AFTER Cues
        val afterCues = EofAttachmentsSeekPlanner()
        afterCues.onSeekEntry(EofAttachmentsSeekPlanner.ID_ATTACHMENTS, 990_000L, 40L)
        pos.position = 4_000L
        val r2 = afterCues.maybeIntercept(fileLen, 950_000L, androidx.media3.extractor.Extractor.RESULT_SEEK, pos, true, false, true)
        assertEquals(androidx.media3.extractor.Extractor.RESULT_SEEK, r2)
        assertEquals(990_000L, pos.position)

        // 3. Secondary SeekHead at EOF pointing to Attachments (two-hop seek)
        val twoHop = EofAttachmentsSeekPlanner()
        twoHop.onSeekEntry(EofAttachmentsSeekPlanner.ID_SEEK_HEAD, 995_000L, 40L)
        // Ignore backwards/self SeekHead reference
        twoHop.onSeekEntry(EofAttachmentsSeekPlanner.ID_SEEK_HEAD, 30L, 40L)
        assertEquals(995_000L, twoHop.secondarySeekHeadPosition)
        pos.position = 6_000L
        val hop1 = twoHop.maybeIntercept(fileLen, 980_000L, androidx.media3.extractor.Extractor.RESULT_SEEK, pos, true, false, true)
        assertEquals(androidx.media3.extractor.Extractor.RESULT_SEEK, hop1)
        assertEquals(995_000L, pos.position)
        // Secondary SeekHead reveals Attachments at 910_000L and ignores self-ref
        twoHop.onSeekEntry(EofAttachmentsSeekPlanner.ID_SEEK_HEAD, 40L, 995_000L)
        twoHop.onSeekEntry(EofAttachmentsSeekPlanner.ID_ATTACHMENTS, 910_000L, 995_000L)
        org.junit.Assert.assertTrue(twoHop.onSecondarySeekHeadEnd(fileLen))
        val hop2 = twoHop.maybeIntercept(fileLen, 996_000L, androidx.media3.extractor.Extractor.RESULT_CONTINUE, pos, true, false, true)
        assertEquals(androidx.media3.extractor.Extractor.RESULT_SEEK, hop2)
        assertEquals(910_000L, pos.position)
        org.junit.Assert.assertTrue(twoHop.onAttachmentsEnd())
        val hop3 = twoHop.maybeIntercept(fileLen, 940_000L, androidx.media3.extractor.Extractor.RESULT_CONTINUE, pos, true, false, true)
        assertEquals(androidx.media3.extractor.Extractor.RESULT_SEEK, hop3)
        assertEquals(6_000L, pos.position)

        // 4. Secondary SeekHead at EOF with NO Attachments cleanly returns to Cluster 1
        val noAttach = EofAttachmentsSeekPlanner()
        noAttach.onSeekEntry(EofAttachmentsSeekPlanner.ID_SEEK_HEAD, 995_000L, 40L)
        pos.position = 7_000L
        assertEquals(androidx.media3.extractor.Extractor.RESULT_SEEK, noAttach.maybeIntercept(fileLen, 980_000L, androidx.media3.extractor.Extractor.RESULT_SEEK, pos, true, false, true))
        org.junit.Assert.assertTrue(noAttach.onSecondarySeekHeadEnd(fileLen))
        assertEquals(androidx.media3.extractor.Extractor.RESULT_SEEK, noAttach.maybeIntercept(fileLen, 996_000L, androidx.media3.extractor.Extractor.RESULT_CONTINUE, pos, true, false, true))
        assertEquals(7_000L, pos.position)

        // 5. RESULT_END_OF_INPUT during EOF Attachments seek flushes pending attachment and returns to Cluster 1
        val eofDuring = EofAttachmentsSeekPlanner()
        eofDuring.onSeekEntry(EofAttachmentsSeekPlanner.ID_ATTACHMENTS, 990_000L, 40L)
        pos.position = 8_000L
        assertEquals(androidx.media3.extractor.Extractor.RESULT_SEEK, eofDuring.maybeIntercept(fileLen, 950_000L, androidx.media3.extractor.Extractor.RESULT_SEEK, pos, true, false, true))
        var flushed = false
        val eofRecover = eofDuring.maybeIntercept(
            inputLength = fileLen,
            currentPosition = fileLen,
            result = androidx.media3.extractor.Extractor.RESULT_END_OF_INPUT,
            seekPosition = pos,
            sentSeekMap = true,
            clusterStartedWithoutCues = false,
            canIntercept = true,
            onEofDuringAttachments = { flushed = true }
        )
        org.junit.Assert.assertTrue(flushed)
        assertEquals(androidx.media3.extractor.Extractor.RESULT_SEEK, eofRecover)
        assertEquals(8_000L, pos.position)

        // 6. No-Cues MKV with Attachments at EOF
        val noCues = EofAttachmentsSeekPlanner()
        noCues.onSeekEntry(EofAttachmentsSeekPlanner.ID_ATTACHMENTS, 800_000L, 40L)
        org.junit.Assert.assertTrue(noCues.hasEofTargetAfter(5_000L))
        val rNoCues = noCues.maybeIntercept(
            inputLength = fileLen,
            currentPosition = 5_000L,
            result = androidx.media3.extractor.Extractor.RESULT_CONTINUE,
            seekPosition = pos,
            sentSeekMap = true,
            clusterStartedWithoutCues = true,
            canIntercept = true
        )
        assertEquals(androidx.media3.extractor.Extractor.RESULT_SEEK, rNoCues)
        assertEquals(800_000L, pos.position)
        org.junit.Assert.assertTrue(noCues.onAttachmentsEnd())
        assertEquals(androidx.media3.extractor.Extractor.RESULT_SEEK, noCues.maybeIntercept(fileLen, 850_000L, androidx.media3.extractor.Extractor.RESULT_CONTINUE, pos, true, false, true))
        assertEquals(5_000L, pos.position)
    }

    @Test
    fun assFrameBoundsCalculatorClipsRectsChecksThresholdsAndConvertsColors() {
        val rects = listOf(
            com.xyoye.player.controller.subtitle.AssTexRect(-10, 20, 50, 40),
            com.xyoye.player.controller.subtitle.AssTexRect(100, 50, 0, 10),
            com.xyoye.player.controller.subtitle.AssTexRect(1900, 1060, 50, 40)
        )
        val bounds = com.xyoye.player.controller.subtitle.AssFrameBoundsCalculator.computeClippedBounds(rects, 1920, 1080)
        org.junit.Assert.assertNotNull(bounds)
        assertEquals(0, bounds!!.left)
        assertEquals(20, bounds.top)
        assertEquals(1920, bounds.right)
        assertEquals(1080, bounds.bottom)
        assertEquals(1920 * 1060L, bounds.area)

        org.junit.Assert.assertNull(
            com.xyoye.player.controller.subtitle.AssFrameBoundsCalculator.computeClippedBounds(emptyList(), 1920, 1080)
        )
        org.junit.Assert.assertNull(
            com.xyoye.player.controller.subtitle.AssFrameBoundsCalculator.computeClippedBounds(
                listOf(com.xyoye.player.controller.subtitle.AssTexRect(2000, 1200, 20, 20)),
                1920,
                1080
            )
        )

        val compact = com.xyoye.player.controller.subtitle.AssPixelBounds(0, 0, 800, 200)
        val huge = com.xyoye.player.controller.subtitle.AssPixelBounds(0, 0, 3840, 2160)
        org.junit.Assert.assertFalse(com.xyoye.player.controller.subtitle.AssFrameBoundsCalculator.shouldComposite(15, compact))
        org.junit.Assert.assertTrue(com.xyoye.player.controller.subtitle.AssFrameBoundsCalculator.shouldComposite(16, compact))
        org.junit.Assert.assertFalse(com.xyoye.player.controller.subtitle.AssFrameBoundsCalculator.shouldComposite(40, huge))
        org.junit.Assert.assertFalse(com.xyoye.player.controller.subtitle.AssFrameBoundsCalculator.shouldComposite(40, null))

        // libass RRGGBBAA (inverted alpha) -> Android AARRGGBB
        assertEquals(0xFFFFFFFF.toInt(), com.xyoye.player.controller.subtitle.AssFrameBoundsCalculator.assColorToArgb(0xFFFFFF00.toInt()))
        assertEquals(0x00FF0000, com.xyoye.player.controller.subtitle.AssFrameBoundsCalculator.assColorToArgb(0xFF0000FF.toInt()))
        assertEquals(0x80112233.toInt(), com.xyoye.player.controller.subtitle.AssFrameBoundsCalculator.assColorToArgb(0x1122337F))
    }

    @Test
    fun assFontConfigHelperEscapesPathsOmitsDoctypeAndSeparatesCjkAliases() {
        val xml = AssFontConfigHelper.buildFontsConfigXml(
            cacheDirPath = "/data/user/0/a&b<c>\"d'e/cache",
            fontDirs = listOf("/system/fonts", "/sdcard/custom&fonts")
        )
        org.junit.Assert.assertFalse(xml.contains("<!DOCTYPE"))
        org.junit.Assert.assertTrue(xml.contains("<cachedir>/data/user/0/a&amp;b&lt;c&gt;&quot;d&apos;e/cache</cachedir>"))
        org.junit.Assert.assertTrue(xml.contains("<dir>/system/fonts</dir>"))
        org.junit.Assert.assertTrue(xml.contains("<dir>/sdcard/custom&amp;fonts</dir>"))

        val msPgothicBlock = xml.substringAfter("<family>MS PGothic</family>").substringBefore("</alias>")
        org.junit.Assert.assertTrue(msPgothicBlock.indexOf("Noto Sans CJK JP") < msPgothicBlock.indexOf("Noto Sans CJK SC"))

        val yaheiBlock = xml.substringAfter("<family>Microsoft YaHei</family>").substringBefore("</alias>")
        org.junit.Assert.assertTrue(yaheiBlock.indexOf("Noto Sans CJK SC") < yaheiBlock.indexOf("Noto Sans CJK JP"))
    }

    @Test
    fun exoDebugInfoFormatterLabelsHardwareSoftwareAndTenBitAvc() {
        org.junit.Assert.assertTrue(ExoDebugInfoFormatter.isSoftwareDecoder("c2.android.avc.decoder"))
        org.junit.Assert.assertTrue(ExoDebugInfoFormatter.isSoftwareDecoder("OMX.google.h264.decoder"))
        org.junit.Assert.assertTrue(ExoDebugInfoFormatter.isSoftwareDecoder("ffmpeg_audio"))
        org.junit.Assert.assertFalse(ExoDebugInfoFormatter.isSoftwareDecoder("OMX.MTK.VIDEO.DECODER.AVC"))

        assertEquals("AVC 10b", ExoDebugInfoFormatter.formatCodecLabel("video/avc", "avc1.6E0028", 8))
        assertEquals("AVC 10b", ExoDebugInfoFormatter.formatCodecLabel("video/avc", "avc1.640028", 10))
        assertEquals("AVC", ExoDebugInfoFormatter.formatCodecLabel("video/avc", "avc1.640028", 8))
        assertEquals("HEVC 10b", ExoDebugInfoFormatter.formatCodecLabel("video/hevc", "hvc1.2.4.L150", 10))

        val formatted = ExoDebugInfoFormatter.format(
            codecLabel = "AVC 10b",
            videoDecoderName = "c2.android.avc.decoder",
            videoWidth = 1920,
            videoHeight = 1080,
            droppedFrames = 12L,
            audioDecoderName = "OMX.google.aac.decoder",
            bufferAheadMs = 15_400L,
            assWidth = 1920,
            assHeight = 1080,
            fontCount = 7
        )
        assertEquals(
            "EXO | V:AVC 10b [android.avc.decoder SW] 1920x1080 drop:12 | A:[google.aac.decoder] | Buf:15.4s | ASS:1920x1080 f:7",
            formatted
        )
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

    @Test
    fun exoCodecCapabilityHelperDetectsHi10pFiltersDecodersAndChecksSevereDrops() {
        org.junit.Assert.assertTrue(
            ExoCodecCapabilityHelper.isUnsupportedTenBitAvcProfile("video/avc", "avc1.6E0028", 8)
        )
        org.junit.Assert.assertTrue(
            ExoCodecCapabilityHelper.isUnsupportedTenBitAvcProfile("video/avc", "avc1.7A0028", 8)
        )
        org.junit.Assert.assertTrue(
            ExoCodecCapabilityHelper.isUnsupportedTenBitAvcProfile("video/avc", "avc1.F40033", 8)
        )
        org.junit.Assert.assertTrue(
            ExoCodecCapabilityHelper.isUnsupportedTenBitAvcProfile("video/avc", "avc3.110.40", 8)
        )
        org.junit.Assert.assertTrue(
            ExoCodecCapabilityHelper.isUnsupportedTenBitAvcProfile("video/avc", "avc1.640033", 10)
        )
        org.junit.Assert.assertFalse(
            ExoCodecCapabilityHelper.isUnsupportedTenBitAvcProfile("video/avc", "avc1.640033", 8)
        )
        org.junit.Assert.assertFalse(
            ExoCodecCapabilityHelper.isUnsupportedTenBitAvcProfile("video/hevc", "hvc1.2.4.L150", 10)
        )

        assertEquals(
            listOf("c2.android.avc.decoder"),
            ExoCodecCapabilityHelper.filterDecoderNames(
                listOf("OMX.MTK.VIDEO.DECODER.AVC", "c2.android.avc.decoder"),
                setOf("omx.mtk.video.decoder.avc")
            )
        )
        assertEquals(
            listOf("OMX.MTK.VIDEO.DECODER.AVC"),
            ExoCodecCapabilityHelper.filterDecoderNames(
                listOf("OMX.MTK.VIDEO.DECODER.AVC"),
                setOf("omx.mtk.video.decoder.avc")
            )
        )

        org.junit.Assert.assertTrue(
            ExoCodecCapabilityHelper.shouldFallbackOnSevereFrameDrops(
                isHardwareDecoder = true,
                formatSupportedByCodec = false,
                renderedFrames = 10L,
                droppedFrames = 50L
            )
        )
        org.junit.Assert.assertFalse(
            ExoCodecCapabilityHelper.shouldFallbackOnSevereFrameDrops(
                isHardwareDecoder = true,
                formatSupportedByCodec = true,
                renderedFrames = 10L,
                droppedFrames = 50L
            )
        )
        org.junit.Assert.assertFalse(
            ExoCodecCapabilityHelper.shouldFallbackOnSevereFrameDrops(
                isHardwareDecoder = false,
                formatSupportedByCodec = false,
                renderedFrames = 10L,
                droppedFrames = 50L
            )
        )
        org.junit.Assert.assertFalse(
            ExoCodecCapabilityHelper.shouldFallbackOnSevereFrameDrops(
                isHardwareDecoder = true,
                formatSupportedByCodec = false,
                renderedFrames = 40L,
                droppedFrames = 50L
            )
        )
    }

    @Test
    fun exoDebugInfoFormatterFormatsStatesCodecsFpsAndDiagnostics() {
        assertEquals("PREP", ExoDebugInfoFormatter.formatStateLabel(Player.STATE_BUFFERING, true, true, false))
        assertEquals("BUF", ExoDebugInfoFormatter.formatStateLabel(Player.STATE_BUFFERING, false, false, false))
        assertEquals("PLAY", ExoDebugInfoFormatter.formatStateLabel(Player.STATE_READY, false, true, false))
        assertEquals("PAUSE", ExoDebugInfoFormatter.formatStateLabel(Player.STATE_READY, false, false, false))
        assertEquals("ERR", ExoDebugInfoFormatter.formatStateLabel(Player.STATE_IDLE, false, false, true))
        assertEquals("END", ExoDebugInfoFormatter.formatStateLabel(Player.STATE_ENDED, false, false, false))

        val formatted = ExoDebugInfoFormatter.format(
            codecLabel = "AVC",
            videoDecoderName = "OMX.MTK.VIDEO.DECODER.AVC",
            videoWidth = 1920,
            videoHeight = 1080,
            droppedFrames = 3L,
            audioDecoderName = "c2.android.aac.decoder",
            bufferAheadMs = 12_300L,
            assWidth = 3840,
            assHeight = 2160,
            fontCount = 4,
            playbackStateLabel = "PLAY",
            rawVideoCodecs = "avc1.640033",
            videoFrameRate = 23.976f,
            diagnosticNote = "硬解超时->已切软解"
        )
        assertEquals(
            "EXO [PLAY] | V:AVC(avc1.640033) [MTK.VIDEO.DECODER.AVC HW] 1920x1080@24 drop:3 | A:[android.aac.decoder] | Buf:12.3s | ASS:3840x2160 f:4\n诊断: 硬解超时->已切软解",
            formatted
        )
    }

    @Test
    fun eofAttachmentsSeekPlannerRecoversOnUnexpectedLevel1Element() {
        val planner = EofAttachmentsSeekPlanner()
        val pos = androidx.media3.extractor.PositionHolder()
        val fileLen = 1_000_000L

        planner.onSeekEntry(EofAttachmentsSeekPlanner.ID_ATTACHMENTS, 900_000L, 48L)
        pos.position = 4_096L
        assertEquals(
            androidx.media3.extractor.Extractor.RESULT_SEEK,
            planner.maybeIntercept(fileLen, 850_000L, androidx.media3.extractor.Extractor.RESULT_SEEK, pos, true, false, true)
        )
        assertEquals(900_000L, pos.position)
        org.junit.Assert.assertTrue(planner.seekingToAttachments)

        // Simulating overwritten offset hitting Cluster/Tags/Chapters/Cues unexpectedly.
        org.junit.Assert.assertTrue(planner.onUnexpectedLevel1Element())
        org.junit.Assert.assertFalse(planner.seekingToAttachments)
        org.junit.Assert.assertFalse(planner.seekingToSecondarySeekHead)
        assertEquals(
            androidx.media3.extractor.Extractor.RESULT_SEEK,
            planner.maybeIntercept(fileLen, 900_064L, androidx.media3.extractor.Extractor.RESULT_CONTINUE, pos, true, false, true)
        )
        assertEquals(4_096L, pos.position)
        org.junit.Assert.assertFalse(planner.onUnexpectedLevel1Element())
    }

    @Test
    fun exoStartupDiagnosticsTracksLiveHttpRange200AndStartupBreakdown() {
        var nowMs = 1_000L
        val diagnostics = ExoStartupDiagnostics(clockMs = { nowMs })

        val unsafeClass = Class.forName("sun.misc.Unsafe")
        val unsafe = unsafeClass.getDeclaredField("theUnsafe").apply {
            isAccessible = true
        }.get(null)
        val allocateInstance = unsafeClass.getMethod("allocateInstance", Class::class.java)
        val objectFieldOffset = unsafeClass.getMethod("objectFieldOffset", java.lang.reflect.Field::class.java)
        val putLong = unsafeClass.getMethod(
            "putLong",
            Any::class.java,
            Long::class.javaPrimitiveType,
            Long::class.javaPrimitiveType
        )
        val dataSpecClass = androidx.media3.datasource.DataSpec::class.java
        val positionFieldOffset = objectFieldOffset.invoke(
            unsafe,
            dataSpecClass.getDeclaredField("position")
        ) as Long
        fun makeDataSpec(position: Long): androidx.media3.datasource.DataSpec {
            val spec = allocateInstance.invoke(unsafe, dataSpecClass) as androidx.media3.datasource.DataSpec
            putLong.invoke(unsafe, spec, positionFieldOffset, position)
            return spec
        }

        val fakeHttp200Source = java.lang.reflect.Proxy.newProxyInstance(
            androidx.media3.datasource.HttpDataSource::class.java.classLoader,
            arrayOf(androidx.media3.datasource.HttpDataSource::class.java)
        ) { _, method, _ ->
            when (method.name) {
                "getResponseCode" -> 200
                "getResponseHeaders" -> mapOf("Accept-Ranges" to listOf("bytes"))
                else -> null
            }
        } as androidx.media3.datasource.HttpDataSource

        diagnostics.onPrepareStart(externalSubCount = 0)
        org.junit.Assert.assertTrue(diagnostics.shouldAllowEofAttachmentSeek())

        val spec = makeDataSpec(position = 500L * 1024L)
        diagnostics.onTransferInitializing(fakeHttp200Source, spec, isNetwork = true)
        nowMs = 2_500L
        val waitingLine = diagnostics.formatLiveOrStartupDiagnostic(
            isPreparing = true,
            playbackState = Player.STATE_BUFFERING
        )
        org.junit.Assert.assertNotNull(waitingLine)
        org.junit.Assert.assertTrue(waitingLine!!.contains("等待HTTP 1.5s"))

        diagnostics.onTransferStart(fakeHttp200Source, spec, isNetwork = true)
        org.junit.Assert.assertFalse(diagnostics.shouldAllowEofAttachmentSeek())
        diagnostics.onBytesTransferred(fakeHttp200Source, spec, isNetwork = true, bytesTransferred = 128 * 1024)
        diagnostics.onLoadError(java.io.IOException("timeout"))

        val range200Line = diagnostics.formatLiveOrStartupDiagnostic(
            isPreparing = true,
            playbackState = Player.STATE_BUFFERING
        )
        org.junit.Assert.assertNotNull(range200Line)
        org.junit.Assert.assertTrue(range200Line!!.contains("HTTP200忽略Range"))
        org.junit.Assert.assertTrue(range200Line.contains("错:1"))

        diagnostics.onTransferEnd(fakeHttp200Source, spec, isNetwork = true)
        nowMs = 3_000L
        diagnostics.onTracksReady("srt(1/2)", seekable = true)
        nowMs = 6_500L
        diagnostics.onStateReady()
        nowMs = 7_000L
        diagnostics.onFirstFrameRendered()

        val persisted = diagnostics.formatLiveOrStartupDiagnostic(
            isPreparing = false,
            playbackState = Player.STATE_READY
        )
        org.junit.Assert.assertNotNull(persisted)
        org.junit.Assert.assertTrue(persisted!!.contains("起播6.0s(解析:2.0s 缓冲:3.5s 首帧:0.5s)"))
        org.junit.Assert.assertTrue(persisted.contains("HTTP200跳:"))

        // Fast, clean startup should not persist a diagnostic line after playback begins.
        nowMs = 10_000L
        diagnostics.onPrepareStart(externalSubCount = 0)
        nowMs = 10_400L
        diagnostics.onTracksReady("none(0)", seekable = true)
        nowMs = 10_900L
        diagnostics.onStateReady()
        nowMs = 11_100L
        diagnostics.onFirstFrameRendered()
        assertNull(
            diagnostics.formatLiveOrStartupDiagnostic(
                isPreparing = false,
                playbackState = Player.STATE_READY
            )
        )
    }

    @Test
    fun exoDebugInfoFormatterShowsSubtitleSummaryWhenAssInactive() {
        val subInactive = ExoDebugInfoFormatter.format(
            codecLabel = "AVC",
            videoDecoderName = "MS.AVC.Decoder",
            videoWidth = 1920,
            videoHeight = 1080,
            droppedFrames = 0L,
            audioDecoderName = "google.aac.decoder",
            bufferAheadMs = 5_000L,
            assWidth = 0,
            assHeight = 0,
            fontCount = 0,
            playbackStateLabel = "PLAY",
            subtitleTrackSummary = "srt(1/2)"
        )
        org.junit.Assert.assertTrue(subInactive.contains("Sub:srt(1/2) f:0"))

        val assActive = ExoDebugInfoFormatter.format(
            codecLabel = "AVC",
            videoDecoderName = "MS.AVC.Decoder",
            videoWidth = 1920,
            videoHeight = 1080,
            droppedFrames = 0L,
            audioDecoderName = "google.aac.decoder",
            bufferAheadMs = 5_000L,
            assWidth = 1920,
            assHeight = 1080,
            fontCount = 3,
            playbackStateLabel = "PLAY",
            subtitleTrackSummary = "ssa(1/1)"
        )
        org.junit.Assert.assertTrue(assActive.contains("ASS:1920x1080 f:3"))
    }

    @Test
    fun nonBlockingAssMatroskaExtractorReflectionTargetsExist() {
        org.junit.Assert.assertNotNull(NonBlockingAssMatroskaExtractor.readerField)
        org.junit.Assert.assertNotNull(NonBlockingAssMatroskaExtractor.ebmlMasterStackField)
    }

    @Test
    fun eofAttachmentsSeekPlannerSkipsSeekWhenInterceptDisabled() {
        val planner = EofAttachmentsSeekPlanner()
        val pos = androidx.media3.extractor.PositionHolder()
        planner.onSeekEntry(EofAttachmentsSeekPlanner.ID_ATTACHMENTS, 900_000L, 48L)
        pos.position = 4_096L
        assertEquals(
            androidx.media3.extractor.Extractor.RESULT_CONTINUE,
            planner.maybeIntercept(
                inputLength = 1_000_000L,
                currentPosition = 2_048L,
                result = androidx.media3.extractor.Extractor.RESULT_CONTINUE,
                seekPosition = pos,
                sentSeekMap = true,
                clusterStartedWithoutCues = true,
                canIntercept = false
            )
        )
        assertEquals(4_096L, pos.position)
        org.junit.Assert.assertFalse(planner.attemptedMetadataSeek)
        org.junit.Assert.assertFalse(planner.seekingToAttachments)
    }
}
