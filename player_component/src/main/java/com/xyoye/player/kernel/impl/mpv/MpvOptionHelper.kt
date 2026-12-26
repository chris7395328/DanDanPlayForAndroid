package com.xyoye.player.kernel.impl.mpv

import com.xyoye.data_component.enums.MpvHwDec
import com.xyoye.data_component.enums.VideoScreenScale

data class MpvScaleConfig(
    val aspectOverride: String,
    val panscan: Double,
    val keepAspect: String,
    val videoUnscaled: String
)

data class MpvHttpHeaders(
    val userAgent: String?,
    val headerFields: List<String>
)

/**
 * Helper utilities for formatting MPV HTTP options and mapping screen scale enums.
 */
object MpvOptionHelper {

    /**
     * Splits HTTP headers into (userAgent, headerFields).
     *
     * Returned header entries are plain `"Key: Value"` strings with CR/LF stripped,
     * intended to be appended via mpv's `change-list http-header-fields append <entry>`
     * command (which treats each element verbatim without comma splitting or `%len%` quoting).
     */
    fun formatHttpHeaders(headers: Map<String, String>?): MpvHttpHeaders {
        if (headers.isNullOrEmpty()) {
            return MpvHttpHeaders(userAgent = null, headerFields = emptyList())
        }

        var userAgent: String? = null
        val formattedFields = mutableListOf<String>()

        for ((rawKey, rawValue) in headers) {
            val key = sanitizeHeaderPart(rawKey).trim()
            if (key.isEmpty()) {
                continue
            }
            val value = sanitizeHeaderPart(rawValue).trim()
            if (key.equals("User-Agent", ignoreCase = true)) {
                userAgent = value
            } else {
                formattedFields.add("$key: $value")
            }
        }

        return MpvHttpHeaders(userAgent = userAgent, headerFields = formattedFields)
    }

    private fun sanitizeHeaderPart(value: String): String {
        return value.replace("\r", "").replace("\n", "")
    }

    /**
     * Maps DanDanPlay VideoScreenScale enum to MPV video geometry properties.
     */
    fun resolveScaleOptions(scale: VideoScreenScale): MpvScaleConfig {
        return when (scale) {
            VideoScreenScale.SCREEN_SCALE_DEFAULT -> MpvScaleConfig(
                aspectOverride = "-1",
                panscan = 0.0,
                keepAspect = "yes",
                videoUnscaled = "no"
            )

            VideoScreenScale.SCREEN_SCALE_16_9 -> MpvScaleConfig(
                aspectOverride = "16:9",
                panscan = 0.0,
                keepAspect = "yes",
                videoUnscaled = "no"
            )

            VideoScreenScale.SCREEN_SCALE_4_3 -> MpvScaleConfig(
                aspectOverride = "4:3",
                panscan = 0.0,
                keepAspect = "yes",
                videoUnscaled = "no"
            )

            VideoScreenScale.SCREEN_SCALE_MATCH_PARENT -> MpvScaleConfig(
                aspectOverride = "-1",
                panscan = 0.0,
                keepAspect = "no",
                videoUnscaled = "no"
            )

            VideoScreenScale.SCREEN_SCALE_ORIGINAL -> MpvScaleConfig(
                aspectOverride = "-1",
                panscan = 0.0,
                keepAspect = "yes",
                videoUnscaled = "yes"
            )

            VideoScreenScale.SCREEN_SCALE_CENTER_CROP -> MpvScaleConfig(
                aspectOverride = "-1",
                panscan = 1.0,
                keepAspect = "yes",
                videoUnscaled = "no"
            )
        }
    }

    /**
     * Resolves the mpv `hwdec` value for the selected mode and process bitness.
     *
     * On 32-bit Android TVs (armeabi-v7a), AUTO_COPY defaults to `mediacodec-copy`
     * to avoid low-buffer MediaCodec zero-copy deadlocks. Explicit MEDIACODEC still
     * tries zero-copy while keeping `mediacodec-copy` as fallback target.
     */
    fun resolveHwDec(mode: MpvHwDec, is64Bit: Boolean): String {
        return when (mode) {
            MpvHwDec.AUTO_COPY -> if (is64Bit) "mediacodec,mediacodec-copy" else "mediacodec-copy"
            MpvHwDec.MEDIACODEC -> "mediacodec,mediacodec-copy"
            MpvHwDec.MEDIACODEC_COPY -> "mediacodec-copy"
            MpvHwDec.SOFTWARE -> "no"
        }
    }

    /**
     * Resolves `(demuxer-max-bytes, demuxer-max-back-bytes)` scaled to process bitness.
     */
    fun resolveDemuxerCacheLimits(is64Bit: Boolean): Pair<String, String> {
        return if (is64Bit) {
            "64MiB" to "32MiB"
        } else {
            "24MiB" to "12MiB"
        }
    }
}
