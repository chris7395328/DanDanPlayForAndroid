package com.xyoye.player.kernel.impl.mpv

import android.graphics.Color
import com.xyoye.data_component.enums.TrackType
import com.xyoye.data_component.enums.VideoScreenScale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.charset.Charset

class MpvSubtitleHelperTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun subtitleOffsetSignIsInvertedForMpv() {
        // DanDanPlay: positive = earlier (提前); MPV sub-delay: positive = later (延迟)
        assertEquals(-0.5, MpvSubtitleHelper.toMpvSubDelaySeconds(500L), 0.0001)
        assertEquals(1.0, MpvSubtitleHelper.toMpvSubDelaySeconds(-1000L), 0.0001)
        assertEquals(0.0, MpvSubtitleHelper.toMpvSubDelaySeconds(0L), 0.0)
        // Confirm not -0.0
        assertEquals(0L, java.lang.Double.doubleToRawLongBits(MpvSubtitleHelper.toMpvSubDelaySeconds(0L)))
    }

    @Test
    fun styleConversionsMapDefaultsCorrectly() {
        assertEquals("#FFFFFFFF", MpvSubtitleHelper.toMpvColor(Color.WHITE))
        assertEquals("#FF000000", MpvSubtitleHelper.toMpvColor(Color.BLACK))
        assertEquals("#80112233", MpvSubtitleHelper.toMpvColor(0x80112233.toInt()))

        assertEquals(1.0, MpvSubtitleHelper.toMpvSubScale(50), 0.0001)
        assertEquals(0.2, MpvSubtitleHelper.toMpvSubScale(0), 0.0001)
        assertEquals(2.5, MpvSubtitleHelper.toMpvSubScale(200), 0.0001)

        assertEquals(55, MpvSubtitleHelper.toMpvFontSize(50))
        assertEquals(16, MpvSubtitleHelper.toMpvFontSize(0))
        assertEquals(110, MpvSubtitleHelper.toMpvFontSize(200))

        assertEquals(3.0, MpvSubtitleHelper.toMpvBorderSize(50), 0.0001)
        assertEquals(0.0, MpvSubtitleHelper.toMpvBorderSize(0), 0.0001)
        assertEquals(8.0, MpvSubtitleHelper.toMpvBorderSize(200), 0.0001)
    }

    @Test
    fun ensureUtf8SubtitleFileTranscodesNonUtf8AndSkipsUtf8OrBinary() {
        val cacheDir = tempFolder.newFolder("mpv_sub_cache")
        val assContent = "[Script Info]\r\nTitle: 测试\r\nDialogue: 0,0:00:01.00,0:00:05.00,Default,,0,0,0,,{\\pos(100,200)}你好世界\r\n"

        // UTF-8 file should be returned unchanged
        val utf8File = tempFolder.newFile("utf8.ass")
        utf8File.writeBytes(assContent.toByteArray(Charsets.UTF_8))
        assertEquals(
            utf8File.absolutePath,
            MpvSubtitleHelper.ensureUtf8SubtitleFile(cacheDir, utf8File.absolutePath)
        )

        // GB18030/GBK file should be transcoded to UTF-8 preserving ASS tags & text
        val gbkFile = tempFolder.newFile("gbk.ass")
        gbkFile.writeBytes(assContent.toByteArray(Charset.forName("GB18030")))
        val transcodedGbk = MpvSubtitleHelper.ensureUtf8SubtitleFile(cacheDir, gbkFile.absolutePath)
        assertNotEquals(gbkFile.absolutePath, transcodedGbk)
        assertEquals(assContent, File(transcodedGbk).readText(Charsets.UTF_8))

        // UTF-16LE with BOM should be transcoded to UTF-8
        val utf16File = tempFolder.newFile("utf16.ass")
        val bom = byteArrayOf(0xFF.toByte(), 0xFE.toByte())
        utf16File.writeBytes(bom + assContent.toByteArray(Charsets.UTF_16LE))
        val transcodedUtf16 = MpvSubtitleHelper.ensureUtf8SubtitleFile(cacheDir, utf16File.absolutePath)
        assertNotEquals(utf16File.absolutePath, transcodedUtf16)
        assertEquals(assContent, File(transcodedUtf16).readText(Charsets.UTF_8))

        // Binary .sup subtitle should be returned unchanged
        val supFile = tempFolder.newFile("bluray.sup")
        supFile.writeBytes(byteArrayOf(0x50, 0x47, 0xFF.toByte(), 0xFE.toByte(), 0x80.toByte()))
        assertEquals(
            supFile.absolutePath,
            MpvSubtitleHelper.ensureUtf8SubtitleFile(cacheDir, supFile.absolutePath)
        )
    }

    @Test
    fun formatHttpHeadersSplitsUserAgentAndReturnsCleanFieldList() {
        val emptyHeaders = MpvOptionHelper.formatHttpHeaders(emptyMap())
        assertNull(emptyHeaders.userAgent)
        assertTrue(emptyHeaders.headerFields.isEmpty())

        val headers = linkedMapOf(
            "User-Agent" to "DanDanPlay/4.1.7\r\n",
            "Authorization" to "Basic abc123==\r\n",
            "Cookie" to "a=1, b=2; c=3"
        )
        val result = MpvOptionHelper.formatHttpHeaders(headers)
        assertEquals("DanDanPlay/4.1.7", result.userAgent)
        assertEquals(
            listOf(
                "Authorization: Basic abc123==",
                "Cookie: a=1, b=2; c=3"
            ),
            result.headerFields
        )
    }

    @Test
    fun resolveScaleOptionsCoversAllModes() {
        val defaultCfg = MpvOptionHelper.resolveScaleOptions(VideoScreenScale.SCREEN_SCALE_DEFAULT)
        assertEquals("-1", defaultCfg.aspectOverride)
        assertEquals(0.0, defaultCfg.panscan, 0.0)
        assertEquals("yes", defaultCfg.keepAspect)
        assertEquals("no", defaultCfg.videoUnscaled)

        assertEquals("16:9", MpvOptionHelper.resolveScaleOptions(VideoScreenScale.SCREEN_SCALE_16_9).aspectOverride)
        assertEquals("4:3", MpvOptionHelper.resolveScaleOptions(VideoScreenScale.SCREEN_SCALE_4_3).aspectOverride)
        assertEquals("no", MpvOptionHelper.resolveScaleOptions(VideoScreenScale.SCREEN_SCALE_MATCH_PARENT).keepAspect)
        assertEquals("yes", MpvOptionHelper.resolveScaleOptions(VideoScreenScale.SCREEN_SCALE_ORIGINAL).videoUnscaled)
        assertEquals(1.0, MpvOptionHelper.resolveScaleOptions(VideoScreenScale.SCREEN_SCALE_CENTER_CROP).panscan, 0.0)
    }

    @Test
    fun trackParserFormatsEmbeddedAndExternalTracks() {
        val rawTracks = listOf(
            MpvRawTrack(id = 1, type = "video", codec = "hevc"),
            MpvRawTrack(
                id = 1,
                type = "audio",
                title = "日语",
                lang = "jpn",
                codec = "flac",
                selected = true,
                isDefault = true
            ),
            MpvRawTrack(
                id = 2,
                type = "sub",
                title = "简体中文",
                lang = "chi",
                codec = "ass",
                selected = true
            ),
            MpvRawTrack(
                id = 3,
                type = "sub",
                title = "episode01.sc.ass",
                codec = "ass",
                external = true,
                externalFilename = "/data/cache/mpv_subtitles/abcdef123456.ass"
            ),
            MpvRawTrack(
                id = 4,
                type = "sub",
                codec = "hdmv_pgs_subtitle"
            )
        )

        val beans = MpvTrackParser.toTrackBeans(rawTracks)
        assertEquals(4, beans.size)
        assertEquals(TrackType.AUDIO, beans[0].type)
        assertEquals("日语 (jpn) (默认) [FLAC]", beans[0].name)
        assertTrue(beans[0].selected)

        assertEquals("简体中文 (chi) [ASS]", beans[1].name)
        assertEquals("外挂: episode01.sc.ass [ASS]", beans[2].name)
        assertEquals("字幕 #4 [PGS]", beans[3].name)
    }

    @Test
    fun resolveHwDecAndCacheLimitsForBitness() {
        assertEquals(
            "mediacodec,mediacodec-copy",
            MpvOptionHelper.resolveHwDec(com.xyoye.data_component.enums.MpvHwDec.AUTO_COPY, is64Bit = true)
        )
        assertEquals(
            "mediacodec-copy",
            MpvOptionHelper.resolveHwDec(com.xyoye.data_component.enums.MpvHwDec.AUTO_COPY, is64Bit = false)
        )
        assertEquals(
            "mediacodec,mediacodec-copy",
            MpvOptionHelper.resolveHwDec(com.xyoye.data_component.enums.MpvHwDec.MEDIACODEC, is64Bit = true)
        )
        assertEquals(
            "mediacodec,mediacodec-copy",
            MpvOptionHelper.resolveHwDec(com.xyoye.data_component.enums.MpvHwDec.MEDIACODEC, is64Bit = false)
        )
        assertEquals(
            "mediacodec-copy",
            MpvOptionHelper.resolveHwDec(com.xyoye.data_component.enums.MpvHwDec.MEDIACODEC_COPY, is64Bit = true)
        )
        assertEquals(
            "mediacodec-copy",
            MpvOptionHelper.resolveHwDec(com.xyoye.data_component.enums.MpvHwDec.MEDIACODEC_COPY, is64Bit = false)
        )
        assertEquals(
            "no",
            MpvOptionHelper.resolveHwDec(com.xyoye.data_component.enums.MpvHwDec.SOFTWARE, is64Bit = true)
        )
        assertEquals(
            "no",
            MpvOptionHelper.resolveHwDec(com.xyoye.data_component.enums.MpvHwDec.SOFTWARE, is64Bit = false)
        )

        assertEquals("64MiB" to "32MiB", MpvOptionHelper.resolveDemuxerCacheLimits(is64Bit = true))
        assertEquals("24MiB" to "12MiB", MpvOptionHelper.resolveDemuxerCacheLimits(is64Bit = false))
    }
}
