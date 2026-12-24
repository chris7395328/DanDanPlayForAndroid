package com.xyoye.data_component.enums

/**
 * MPV 视频输出渲染器
 */
enum class MpvVideoOutput(val value: String) {
    GPU("gpu"),

    GPU_NEXT("gpu-next");

    companion object {
        fun valueOfValue(value: String?): MpvVideoOutput {
            return values().find { it.value == value } ?: GPU
        }
    }
}
