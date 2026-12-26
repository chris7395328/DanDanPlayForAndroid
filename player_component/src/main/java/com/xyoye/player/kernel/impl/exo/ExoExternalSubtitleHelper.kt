package com.xyoye.player.kernel.impl.exo

import android.content.Context
import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import org.mozilla.universalchardet.UniversalDetector
import java.io.File
import java.nio.charset.Charset
import java.util.Locale

/**
 * Builds Media3 [MediaItem.SubtitleConfiguration] entries for external subtitles,
 * transcoding non-UTF-8 local files (e.g. GBK/GB18030/UTF-16) to UTF-8 so libass
 * and Media3 subtitle parsers render Chinese text without mojibake.
 */
@UnstableApi
object ExoExternalSubtitleHelper {

    private const val CACHE_DIR_NAME = "exo_subs"
    private const val MAX_SAMPLE_BYTES = 128 * 1024

    fun inferMimeType(pathOrUrl: String): String? {
        val clean = pathOrUrl.substringBefore('?').substringBefore('#').lowercase(Locale.ROOT)
        return when {
            clean.endsWith(".ass") || clean.endsWith(".ssa") -> MimeTypes.TEXT_SSA
            clean.endsWith(".srt") -> MimeTypes.APPLICATION_SUBRIP
            clean.endsWith(".vtt") -> MimeTypes.TEXT_VTT
            clean.endsWith(".ttml") || clean.endsWith(".xml") -> MimeTypes.APPLICATION_TTML
            else -> null
        }
    }

    fun buildConfiguration(
        context: Context,
        pathOrUrl: String,
        id: String,
        label: String? = null,
        selectedByDefault: Boolean = true
    ): MediaItem.SubtitleConfiguration? {
        val mimeType = inferMimeType(pathOrUrl) ?: return null
        val uri = resolveSubtitleUri(context, pathOrUrl)
        val displayLabel = label?.takeIf { it.isNotBlank() }
            ?: pathOrUrl.substringBefore('?').substringAfterLast('/').ifBlank { "External Subtitle" }
        return MediaItem.SubtitleConfiguration.Builder(uri)
            .setMimeType(mimeType)
            .setId(id)
            .setLabel(displayLabel)
            .setLanguage("zh")
            .apply {
                if (selectedByDefault) {
                    setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
                }
            }
            .build()
    }

    private fun resolveSubtitleUri(context: Context, pathOrUrl: String): Uri {
        val parsed = Uri.parse(pathOrUrl)
        val scheme = parsed.scheme?.lowercase(Locale.ROOT)
        if (scheme == "http" || scheme == "https" || scheme == "content") {
            return parsed
        }
        val file = if (scheme == "file") {
            parsed.path?.let { File(it) } ?: return parsed
        } else {
            File(pathOrUrl)
        }
        if (!file.exists() || !file.isFile) {
            return if (scheme == "file") parsed else Uri.fromFile(file)
        }
        val utf8File = ensureUtf8LocalCopy(context, file)
        return Uri.fromFile(utf8File)
    }

    private fun ensureUtf8LocalCopy(context: Context, source: File): File {
        val charset = detectCharset(source) ?: return source
        if (charset.name().equals("UTF-8", ignoreCase = true)) {
            return source
        }
        return runCatching {
            val cacheDir = File(context.cacheDir, CACHE_DIR_NAME).apply { mkdirs() }
            val ext = source.extension.ifEmpty { "sub" }
            val key = "${source.absolutePath}|${source.lastModified()}|${source.length()}".hashCode()
                .toUInt().toString(16)
            val target = File(cacheDir, "sub_$key.$ext")
            if (target.exists() && target.length() > 0L) {
                return target
            }
            val decoded = source.readBytes().toString(charset)
            target.writeText(decoded, Charsets.UTF_8)
            target
        }.getOrDefault(source)
    }

    private fun detectCharset(file: File): Charset? {
        return runCatching {
            val sample = file.inputStream().use { input ->
                val buffer = ByteArray(minOf(file.length().coerceAtLeast(0L), MAX_SAMPLE_BYTES.toLong()).toInt())
                val read = if (buffer.isNotEmpty()) input.read(buffer) else 0
                if (read > 0) buffer.copyOf(read) else ByteArray(0)
            }
            if (sample.isEmpty()) return null

            // Check BOMs first.
            if (sample.size >= 3 &&
                sample[0] == 0xEF.toByte() &&
                sample[1] == 0xBB.toByte() &&
                sample[2] == 0xBF.toByte()
            ) {
                return Charsets.UTF_8
            }
            if (sample.size >= 2) {
                if (sample[0] == 0xFF.toByte() && sample[1] == 0xFE.toByte()) {
                    return Charsets.UTF_16LE
                }
                if (sample[0] == 0xFE.toByte() && sample[1] == 0xFF.toByte()) {
                    return Charsets.UTF_16BE
                }
            }

            val detector = UniversalDetector(null)
            detector.handleData(sample, 0, sample.size)
            detector.dataEnd()
            val detected = detector.detectedCharset
            detector.reset()
            if (detected.isNullOrBlank()) {
                null
            } else {
                Charset.forName(detected)
            }
        }.getOrNull()
    }
}
