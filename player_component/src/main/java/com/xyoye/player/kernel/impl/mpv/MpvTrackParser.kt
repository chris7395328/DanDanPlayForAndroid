package com.xyoye.player.kernel.impl.mpv

import com.xyoye.data_component.bean.VideoTrackBean
import com.xyoye.data_component.enums.TrackType
import java.io.File
import java.util.Locale

data class MpvRawTrack(
    val id: Int,
    val type: String,
    val title: String? = null,
    val lang: String? = null,
    val codec: String? = null,
    val selected: Boolean = false,
    val external: Boolean = false,
    val externalFilename: String? = null,
    val isDefault: Boolean = false,
    val isForced: Boolean = false
)

/**
 * Pure-Kotlin parser/formatter turning MPV track-list properties into VideoTrackBean items.
 */
object MpvTrackParser {

    fun toTrackBeans(rawTracks: List<MpvRawTrack>): List<VideoTrackBean> {
        return rawTracks.mapNotNull { raw ->
            val trackType = when (raw.type.lowercase(Locale.ROOT)) {
                "sub" -> TrackType.SUBTITLE
                "audio" -> TrackType.AUDIO
                else -> return@mapNotNull null
            }
            VideoTrackBean.internal(
                id = raw.id.toString(),
                name = formatTrackName(raw, trackType),
                type = trackType,
                selected = raw.selected
            )
        }
    }

    fun formatTrackName(raw: MpvRawTrack, type: TrackType): String {
        val parts = mutableListOf<String>()

        val title = raw.title?.trim().orEmpty()
        val lang = raw.lang?.trim().orEmpty()
        val externalName = raw.externalFilename
            ?.takeIf { it.isNotBlank() }
            ?.let { path ->
                val cleaned = path.replace('\\', '/')
                File(cleaned).name.ifBlank { path }
            }

        when {
            raw.external && title.isNotEmpty() -> {
                parts.add("外挂: $title")
            }

            raw.external && externalName != null -> {
                parts.add("外挂: $externalName")
            }

            title.isNotEmpty() && lang.isNotEmpty() && !title.equals(lang, ignoreCase = true) -> {
                parts.add("$title ($lang)")
            }

            title.isNotEmpty() -> {
                parts.add(title)
            }

            lang.isNotEmpty() -> {
                parts.add(lang)
            }

            else -> {
                val prefix = if (type == TrackType.SUBTITLE) "字幕" else "音轨"
                parts.add("$prefix #${raw.id}")
            }
        }

        val flags = mutableListOf<String>()
        if (raw.isDefault) {
            flags.add("默认")
        }
        if (raw.isForced) {
            flags.add("强制")
        }
        if (flags.isNotEmpty()) {
            parts.add("(${flags.joinToString("/")})")
        }

        val codecLabel = formatCodec(raw.codec)
        if (codecLabel != null) {
            parts.add("[$codecLabel]")
        }

        return parts.joinToString(" ")
    }

    private fun formatCodec(codec: String?): String? {
        val normalized = codec?.trim()?.lowercase(Locale.ROOT).orEmpty()
        if (normalized.isEmpty()) {
            return null
        }
        return when (normalized) {
            "ass", "ssa" -> "ASS"
            "subrip", "srt" -> "SRT"
            "webvtt", "vtt" -> "VTT"
            "hdmv_pgs_subtitle", "pgs" -> "PGS"
            "dvd_subtitle", "dvdsub" -> "DVD"
            "dvb_subtitle", "dvbsub" -> "DVB"
            else -> normalized.uppercase(Locale.ROOT)
        }
    }
}
