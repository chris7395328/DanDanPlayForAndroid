package com.xyoye.player.controller.video

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Pure-Kotlin helper for formatting playback speed labels and snapping slider values.
 */
object VideoSpeedLabelHelper {

    val PRESET_SPEEDS: FloatArray = floatArrayOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f, 3.0f)

    private const val MIN_SLIDER_SPEED = 0.25f
    private const val MAX_SLIDER_SPEED = 4.0f
    private const val SLIDER_STEP = 0.05f
    private const val DEFAULT_SPEED_EPSILON = 0.005f

    fun isDefaultSpeed(speed: Float): Boolean {
        return !speed.isFinite() || speed <= 0f || abs(speed - 1.0f) < DEFAULT_SPEED_EPSILON
    }

    fun formatSpeedValue(speed: Float): String {
        val normalized = if (!speed.isFinite() || speed <= 0f) 1.0f else speed
        val hundredths = (normalized * 100f).roundToInt()
        val integerPart = hundredths / 100
        val fracPart = hundredths % 100
        return when {
            fracPart == 0 -> "$integerPart.0x"
            fracPart % 10 == 0 -> "$integerPart.${fracPart / 10}x"
            else -> "$integerPart.${fracPart.toString().padStart(2, '0')}x"
        }
    }

    fun formatBottomBarLabel(speed: Float, defaultLabel: String = "倍速"): String {
        return if (isDefaultSpeed(speed)) defaultLabel else formatSpeedValue(speed)
    }

    fun snapToSliderRange(speed: Float): Float {
        if (!speed.isFinite() || speed <= 0f) {
            return 1.0f
        }
        val clamped = speed.coerceIn(MIN_SLIDER_SPEED, MAX_SLIDER_SPEED)
        val steps = ((clamped - MIN_SLIDER_SPEED) / SLIDER_STEP).roundToInt()
        return ((MIN_SLIDER_SPEED + steps * SLIDER_STEP) * 100f).roundToInt() / 100f
    }
}
