package com.xyoye.data_component.enums

/**
 * MPV 音频输出后端
 */
enum class MpvAudioOutput(val value: String) {
    AUTO("aaudio,audiotrack,opensles"),

    AUDIOTRACK("audiotrack"),

    OPENSLES("opensles");

    companion object {
        fun valueOfValue(value: String?): MpvAudioOutput {
            return values().find { it.value == value } ?: AUTO
        }
    }
}
