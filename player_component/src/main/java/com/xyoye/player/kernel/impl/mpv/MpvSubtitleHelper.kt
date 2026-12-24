package com.xyoye.player.kernel.impl.mpv

import android.content.Context
import android.system.Os
import com.xyoye.common_component.utils.PathHelper
import com.xyoye.player.utils.VideoLog
import org.mozilla.universalchardet.UniversalDetector
import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.security.MessageDigest
import java.util.Locale
import kotlin.math.roundToInt

data class MpvFontConfigPaths(
    val configDir: File,
    val fontsConf: File,
    val fontCacheDir: File,
    val customFontsDir: File
)

/**
 * Helper utilities for MPV subtitle rendering, Fontconfig setup, charset conversion,
 * and mapping DanDanPlay subtitle settings to MPV options.
 */
object MpvSubtitleHelper {
    private const val TAG = "MpvSubtitleHelper"

    private val BINARY_SUBTITLE_EXTENSIONS = setOf("sup", "idx", "sub")

    private val UTF8_BOM = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())
    private val UTF16_LE_BOM = byteArrayOf(0xFF.toByte(), 0xFE.toByte())
    private val UTF16_BE_BOM = byteArrayOf(0xFE.toByte(), 0xFF.toByte())

    /**
     * Generates a writable Fontconfig configuration with Android system font paths,
     * custom fonts directory, and CJK/Windows ASS font fallbacks, then exports
     * FONTCONFIG_FILE and FONTCONFIG_PATH before mpv.init().
     */
    fun prepareFontConfig(context: Context): MpvFontConfigPaths {
        val configDir = File(context.filesDir, "mpv").apply { mkdirs() }
        val fontCacheDir = File(context.cacheDir, "fontconfig").apply { mkdirs() }
        val customFontsDir = resolveCustomFontsDir(context)
        val fontsConf = File(configDir, "fonts.conf")

        val confContent = buildFontsConfXml(
            customFontsDir = customFontsDir.absolutePath,
            fontCacheDir = fontCacheDir.absolutePath
        )

        try {
            if (!fontsConf.exists() || fontsConf.readText(Charsets.UTF_8) != confContent) {
                fontsConf.writeText(confContent, Charsets.UTF_8)
            }
            Os.setenv("FONTCONFIG_FILE", fontsConf.absolutePath, true)
            Os.setenv("FONTCONFIG_PATH", configDir.absolutePath, true)
        } catch (e: Exception) {
            VideoLog.e("$TAG--prepareFontConfig failed: ${e.message}")
        }

        return MpvFontConfigPaths(
            configDir = configDir,
            fontsConf = fontsConf,
            fontCacheDir = fontCacheDir,
            customFontsDir = customFontsDir
        )
    }

    private fun resolveCustomFontsDir(context: Context): File {
        return try {
            val externalDir = File(PathHelper.getCachePath(), "fonts")
            if (externalDir.exists() || externalDir.mkdirs()) {
                externalDir
            } else {
                File(context.filesDir, "mpv/fonts").apply { mkdirs() }
            }
        } catch (_: Exception) {
            File(context.filesDir, "mpv/fonts").apply { mkdirs() }
        }
    }

    internal fun buildFontsConfXml(customFontsDir: String, fontCacheDir: String): String {
        val escapedCustomDir = escapeXml(customFontsDir)
        val escapedCacheDir = escapeXml(fontCacheDir)
        return """<?xml version="1.0"?>
<!DOCTYPE fontconfig SYSTEM "fonts.dtd">
<fontconfig>
    <dir>/system/fonts</dir>
    <dir>/product/fonts</dir>
    <dir>/system_ext/fonts</dir>
    <dir>$escapedCustomDir</dir>
    <cachedir>$escapedCacheDir</cachedir>

    <alias>
        <family>Microsoft YaHei</family>
        <prefer>
            <family>Noto Sans CJK SC</family>
            <family>Noto Sans SC</family>
            <family>Droid Sans Fallback</family>
            <family>sans-serif</family>
        </prefer>
    </alias>
    <alias>
        <family>SimHei</family>
        <prefer>
            <family>Noto Sans CJK SC</family>
            <family>Noto Sans SC</family>
            <family>Droid Sans Fallback</family>
            <family>sans-serif</family>
        </prefer>
    </alias>
    <alias>
        <family>SimSun</family>
        <prefer>
            <family>Noto Serif CJK SC</family>
            <family>Noto Sans CJK SC</family>
            <family>Noto Sans SC</family>
            <family>Droid Sans Fallback</family>
            <family>serif</family>
        </prefer>
    </alias>
    <alias>
        <family>PingFang SC</family>
        <prefer>
            <family>Noto Sans CJK SC</family>
            <family>Noto Sans SC</family>
            <family>Droid Sans Fallback</family>
            <family>sans-serif</family>
        </prefer>
    </alias>
    <alias>
        <family>Hiragino Sans GB</family>
        <prefer>
            <family>Noto Sans CJK SC</family>
            <family>Noto Sans SC</family>
            <family>Droid Sans Fallback</family>
            <family>sans-serif</family>
        </prefer>
    </alias>
    <alias>
        <family>Source Han Sans</family>
        <prefer>
            <family>Noto Sans CJK SC</family>
            <family>Noto Sans SC</family>
            <family>Droid Sans Fallback</family>
            <family>sans-serif</family>
        </prefer>
    </alias>
    <alias>
        <family>Source Han Sans SC</family>
        <prefer>
            <family>Noto Sans CJK SC</family>
            <family>Noto Sans SC</family>
            <family>Droid Sans Fallback</family>
            <family>sans-serif</family>
        </prefer>
    </alias>
    <alias>
        <family>Noto Sans CJK SC</family>
        <prefer>
            <family>Noto Sans CJK SC</family>
            <family>Noto Sans SC</family>
            <family>Droid Sans Fallback</family>
            <family>sans-serif</family>
        </prefer>
    </alias>
    <alias>
        <family>sans-serif</family>
        <prefer>
            <family>Roboto</family>
            <family>Noto Sans CJK SC</family>
            <family>Noto Sans SC</family>
            <family>Droid Sans Fallback</family>
        </prefer>
    </alias>
    <alias>
        <family>serif</family>
        <prefer>
            <family>Noto Serif</family>
            <family>Noto Serif CJK SC</family>
            <family>Noto Sans CJK SC</family>
            <family>Droid Sans Fallback</family>
        </prefer>
    </alias>
    <alias>
        <family>monospace</family>
        <prefer>
            <family>Droid Sans Mono</family>
            <family>Noto Sans CJK SC</family>
            <family>Droid Sans Fallback</family>
        </prefer>
    </alias>
</fontconfig>
"""
    }

    private fun escapeXml(value: String): String {
        return value
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&apos;")
    }

    /**
     * libmpv 1.1.0 is built with -Diconv=disabled, so external non-UTF-8 text subtitles
     * (GBK/GB18030/Big5/Shift-JIS/UTF-16) must be transcoded to UTF-8 before sub-add.
     */
    fun ensureUtf8SubtitleFile(context: Context, subtitlePath: String): String {
        return ensureUtf8SubtitleFile(
            cacheDir = File(context.cacheDir, "mpv_subtitles"),
            subtitlePath = subtitlePath
        )
    }

    internal fun ensureUtf8SubtitleFile(cacheDir: File, subtitlePath: String): String {
        if (subtitlePath.isEmpty()) {
            return subtitlePath
        }
        val lower = subtitlePath.lowercase(Locale.ROOT)
        if (lower.startsWith("http://") || lower.startsWith("https://") || lower.startsWith("content://")) {
            return subtitlePath
        }

        val sourceFile = File(subtitlePath)
        if (!sourceFile.exists() || !sourceFile.isFile) {
            return subtitlePath
        }

        val extension = sourceFile.extension.lowercase(Locale.ROOT)
        if (extension in BINARY_SUBTITLE_EXTENSIONS) {
            return subtitlePath
        }

        return try {
            val bytes = sourceFile.readBytes()
            if (bytes.isEmpty()) {
                return subtitlePath
            }

            if (hasPrefix(bytes, UTF8_BOM) || isValidUtf8(bytes)) {
                return subtitlePath
            }

            val (detectedCharset, offset) = detectNonUtf8Charset(bytes)
            val decoded = if (offset > 0) {
                String(bytes, offset, bytes.size - offset, detectedCharset)
            } else {
                String(bytes, detectedCharset)
            }
            val utf8Bytes = decoded.toByteArray(Charsets.UTF_8)

            if (!cacheDir.exists()) {
                cacheDir.mkdirs()
            }
            val fileHash = sha1Hex(bytes)
            val targetName = if (extension.isNotEmpty()) "$fileHash.$extension" else fileHash
            val outputFile = File(cacheDir, targetName)
            if (!outputFile.exists() || outputFile.length() != utf8Bytes.size.toLong()) {
                outputFile.writeBytes(utf8Bytes)
            }
            outputFile.absolutePath
        } catch (e: Exception) {
            VideoLog.e("$TAG--ensureUtf8SubtitleFile failed for $subtitlePath: ${e.message}")
            subtitlePath
        }
    }

    private val TRUSTED_SUBTITLE_CHARSETS = setOf(
        "GB18030", "GBK", "GB2312", "HZ-GB-2312",
        "BIG5", "BIG5-HKSCS",
        "SHIFT_JIS", "EUC-JP", "ISO-2022-JP",
        "EUC-KR", "ISO-2022-KR",
        "UTF-16LE", "UTF-16BE", "UTF-32LE", "UTF-32BE"
    )

    private fun detectNonUtf8Charset(bytes: ByteArray): Pair<Charset, Int> {
        if (hasPrefix(bytes, UTF16_LE_BOM)) {
            return Charsets.UTF_16LE to UTF16_LE_BOM.size
        }
        if (hasPrefix(bytes, UTF16_BE_BOM)) {
            return Charsets.UTF_16BE to UTF16_BE_BOM.size
        }

        val detector = UniversalDetector(null)
        detector.handleData(bytes, 0, bytes.size)
        detector.dataEnd()
        val detectedName = detector.detectedCharset?.uppercase(Locale.ROOT)
        detector.reset()

        if (!detectedName.isNullOrBlank() && detectedName in TRUSTED_SUBTITLE_CHARSETS) {
            try {
                return Charset.forName(detectedName) to 0
            } catch (_: Exception) {
                // Fall through to GB18030 check below
            }
        }

        // juniversalchardet often misclassifies short GBK/GB18030 subtitle files as single-byte
        // encodings (e.g. TIS-620). Match DanDanPlay's FormatASS/FormatSRT fallback to GB18030/GBK.
        val gb18030 = Charset.forName("GB18030")
        if (canDecodeStrictly(bytes, gb18030)) {
            return gb18030 to 0
        }

        if (!detectedName.isNullOrBlank()) {
            try {
                return Charset.forName(detectedName) to 0
            } catch (_: Exception) {
                // Fall back to GB18030 below
            }
        }
        return gb18030 to 0
    }

    private fun canDecodeStrictly(bytes: ByteArray, charset: Charset): Boolean {
        return try {
            val decoder = charset.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
            decoder.decode(ByteBuffer.wrap(bytes))
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun isValidUtf8(bytes: ByteArray): Boolean {
        return try {
            val decoder = Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
            decoder.decode(ByteBuffer.wrap(bytes))
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun hasPrefix(bytes: ByteArray, prefix: ByteArray): Boolean {
        if (bytes.size < prefix.size) {
            return false
        }
        for (i in prefix.indices) {
            if (bytes[i] != prefix[i]) {
                return false
            }
        }
        return true
    }

    private fun sha1Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-1").digest(bytes)
        val sb = StringBuilder(digest.size * 2)
        for (b in digest) {
            sb.append(String.format(Locale.ROOT, "%02x", b))
        }
        return sb.toString()
    }

    /**
     * Converts Android ARGB color integer to MPV #AARRGGBB hex format.
     */
    fun toMpvColor(colorInt: Int): String {
        return String.format(Locale.ROOT, "#%08X", colorInt)
    }

    /**
     * Maps DanDanPlay textSize percentage (default 50%) to MPV sub-scale (default 1.0).
     */
    fun toMpvSubScale(textSizePercent: Int): Double {
        return (textSizePercent / 50.0).coerceIn(0.2, 2.5)
    }

    /**
     * Maps DanDanPlay textSize percentage (default 50%) to MPV sub-font-size for plain text subtitles.
     */
    fun toMpvFontSize(textSizePercent: Int): Int {
        return ((textSizePercent / 50.0) * 55.0).roundToInt().coerceIn(16, 110)
    }

    /**
     * Maps DanDanPlay strokeWidth percentage (default 50%) to MPV sub-border-size.
     */
    fun toMpvBorderSize(strokeWidthPercent: Int): Double {
        return ((strokeWidthPercent / 50.0) * 3.0).coerceIn(0.0, 8.0)
    }

    /**
     * Converts DanDanPlay subtitle offset (ms, positive = earlier / 提前) to
     * MPV sub-delay (seconds, positive = later / 延迟).
     */
    fun toMpvSubDelaySeconds(offsetMs: Long): Double {
        val seconds = -(offsetMs / 1000.0)
        // Avoid returning negative zero (-0.0)
        return if (seconds == 0.0) 0.0 else seconds
    }
}
