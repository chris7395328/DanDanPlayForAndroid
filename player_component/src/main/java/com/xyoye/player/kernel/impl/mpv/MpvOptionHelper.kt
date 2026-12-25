package com.xyoye.player.kernel.impl.mpv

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
}
