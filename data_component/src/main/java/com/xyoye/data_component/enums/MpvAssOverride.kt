package com.xyoye.data_component.enums

/**
 * MPV ASS/SSA 特效字幕样式覆盖模式
 */
enum class MpvAssOverride(val value: String) {
    NO("no"),

    SCALE("scale"),

    FORCE("force");

    companion object {
        fun valueOfValue(value: String?): MpvAssOverride {
            return values().find { it.value == value } ?: NO
        }
    }
}
