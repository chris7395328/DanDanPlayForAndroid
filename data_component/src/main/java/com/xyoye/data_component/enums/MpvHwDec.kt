package com.xyoye.data_component.enums

/**
 * MPV 硬件解码模式
 */
enum class MpvHwDec(val value: String) {
    AUTO_COPY("mediacodec,mediacodec-copy"),

    MEDIACODEC("mediacodec"),

    MEDIACODEC_COPY("mediacodec-copy"),

    SOFTWARE("no");

    companion object {
        fun valueOfValue(value: String?): MpvHwDec {
            return values().find { it.value == value } ?: AUTO_COPY
        }
    }
}
