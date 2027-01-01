package com.xyoye.player.kernel.impl.exo

import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.mediacodec.MediaCodecUtil
import java.util.Locale

/**
 * Helpers for detecting unsupported H.264 10-bit (Hi10P) profiles, filtering excluded
 * hardware decoders for runtime fallback, and deciding when severe frame drops warrant software decoding.
 */
@UnstableApi
object ExoCodecCapabilityHelper {

    private const val MIN_DROPPED_FRAMES_FOR_FALLBACK = 45L
    private const val FALLBACK_DROP_TO_RENDER_RATIO = 2L

    private val TEN_BIT_AVC_PREFIXES = listOf(
        "avc1.6e",
        "avc1.7a",
        "avc1.f4",
        "avc3.6e",
        "avc3.7a",
        "avc3.f4"
    )

    private val TEN_BIT_AVC_DECIMAL_PROFILES = setOf("110", "122", "244")

    fun isUnsupportedTenBitAvcProfile(
        sampleMimeType: String?,
        codecs: String?,
        lumaBitdepth: Int
    ): Boolean {
        val mime = sampleMimeType?.lowercase(Locale.US).orEmpty()
        val codecLower = codecs?.trim()?.lowercase(Locale.US).orEmpty()
        val isAvc = mime == MimeTypes.VIDEO_H264 ||
            codecLower.startsWith("avc1.") ||
            codecLower.startsWith("avc3.")
        if (!isAvc) {
            return false
        }
        if (lumaBitdepth > 8) {
            return true
        }
        if (TEN_BIT_AVC_PREFIXES.any { codecLower.startsWith(it) }) {
            return true
        }
        val parts = codecLower.split('.')
        if (parts.size >= 3 && (parts[0] == "avc1" || parts[0] == "avc3")) {
            return parts[1] in TEN_BIT_AVC_DECIMAL_PROFILES
        }
        return false
    }

    fun filterVideoDecoders(
        decoders: List<MediaCodecInfo>,
        excludedNamesLower: Set<String>
    ): List<MediaCodecInfo> {
        if (excludedNamesLower.isEmpty() || decoders.isEmpty()) {
            return decoders
        }
        val filtered = decoders.filterNot { it.name.lowercase(Locale.US) in excludedNamesLower }
        return filtered.ifEmpty { decoders }
    }

    fun filterDecoderNames(
        decoderNames: List<String>,
        excludedNamesLower: Set<String>
    ): List<String> {
        if (excludedNamesLower.isEmpty() || decoderNames.isEmpty()) {
            return decoderNames
        }
        val filtered = decoderNames.filterNot { it.lowercase(Locale.US) in excludedNamesLower }
        return filtered.ifEmpty { decoderNames }
    }

    fun isSoftwareCodec(info: MediaCodecInfo): Boolean {
        return info.softwareOnly || ExoDebugInfoFormatter.isSoftwareDecoder(info.name)
    }

    fun hasSoftwareDecoderCandidate(
        decoders: List<MediaCodecInfo>,
        excludedNamesLower: Set<String>
    ): Boolean {
        return decoders.any { info ->
            isSoftwareCodec(info) && info.name.lowercase(Locale.US) !in excludedNamesLower
        }
    }

    fun hasSoftwareDecoderCandidate(
        mimeType: String?,
        excludedNamesLower: Set<String>
    ): Boolean {
        if (mimeType.isNullOrBlank()) return false
        return runCatching {
            val decoders = MediaCodecSelector.DEFAULT.getDecoderInfos(mimeType, false, false)
            hasSoftwareDecoderCandidate(decoders, excludedNamesLower)
        }.getOrDefault(false)
    }

    fun getHardwareDecoderNames(mimeType: String?): List<String> {
        if (mimeType.isNullOrBlank()) return emptyList()
        return runCatching {
            MediaCodecSelector.DEFAULT.getDecoderInfos(mimeType, false, false)
                .filterNot { isSoftwareCodec(it) }
                .map { it.name }
        }.getOrDefault(emptyList())
    }

    fun hasAnyFunctionallySupportingDecoder(format: Format): Boolean {
        return runCatching {
            MediaCodecUtil.getDecoderInfosSoftMatch(MediaCodecSelector.DEFAULT, format, false, false)
                .any { it.isFormatFunctionallySupported(format) }
        }.getOrDefault(false)
    }

    fun isFormatSupportedByCodec(format: Format, decoderName: String?): Boolean {
        if (decoderName.isNullOrBlank()) return true
        return runCatching {
            val decoders = MediaCodecUtil.getDecoderInfosSoftMatch(
                MediaCodecSelector.DEFAULT,
                format,
                false,
                false
            )
            val match = decoders.firstOrNull { it.name.equals(decoderName, ignoreCase = true) }
            match?.isFormatSupported(format) ?: true
        }.getOrDefault(true)
    }

    fun shouldFallbackOnSevereFrameDrops(
        isHardwareDecoder: Boolean,
        formatSupportedByCodec: Boolean,
        renderedFrames: Long,
        droppedFrames: Long
    ): Boolean {
        return isHardwareDecoder &&
            !formatSupportedByCodec &&
            droppedFrames >= MIN_DROPPED_FRAMES_FOR_FALLBACK &&
            droppedFrames > renderedFrames * FALLBACK_DROP_TO_RENDER_RATIO
    }
}
