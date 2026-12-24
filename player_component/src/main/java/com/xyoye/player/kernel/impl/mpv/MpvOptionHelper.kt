package com.xyoye.player.kernel.impl.mpv

import com.xyoye.data_component.enums.VideoScreenScale

data class MpvScaleConfig(
    val aspectOverride: String,
    val panscan: Double,
    val keepAspect: String,
    val videoUnscaled: String
)

/**
 * Helper utilities for formatting MPV HTTP options and mapping screen scale enums.
 */
object MpvOptionHelper {

    /**
     * Splits HTTP headers into (userAgent, httpHeaderFields).
     *
     * Remaining headers are encoded using MPV's length-prefixed list syntax
     * (`%<utf8ByteLen>%Key: Value`) joined by commas so commas/colons inside
     * header values (e.g. Cookie, Authorization) cannot break parsing.
     */
    fun formatHttpHeaders(headers: Map<String, String>?): Pair<String?, String?> {
        if (headers.isNullOrEmpty()) {
            return null to null
        }

        var userAgent: String? = null
        val formattedFields = mutableListOf<String>()

        for ((rawKey, rawValue) in headers) {
            val key = rawKey.trim()
            if (key.isEmpty()) {
                continue
            }
            if (key.equals("User-Agent", ignoreCase = true)) {
                userAgent = rawValue
            } else {
                val entry = "$key: $rawValue"
                val byteLength = entry.toByteArray(Charsets.UTF_8).size
                formattedFields.add("%$byteLength%$entry")
            }
        }

        val headerFieldsValue = if (formattedFields.isEmpty()) {
            null
        } else {
            formattedFields.joinToString(",")
        }
        return userAgent to headerFieldsValue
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
