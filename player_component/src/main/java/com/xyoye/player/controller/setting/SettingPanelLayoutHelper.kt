package com.xyoye.player.controller.setting

import android.view.Gravity

/**
 * Pure-Kotlin helpers for calculating setting drawer slide-out offsets across variable panel widths.
 */
object SettingPanelLayoutHelper {

    fun computeHiddenTranslationX(
        gravity: Int,
        measuredWidthPx: Int,
        layoutParamWidthPx: Int,
        fallbackWidthPx: Int
    ): Float {
        val resolvedWidth = when {
            measuredWidthPx > 0 -> measuredWidthPx
            layoutParamWidthPx > 0 -> layoutParamWidthPx
            fallbackWidthPx > 0 -> fallbackWidthPx
            else -> 0
        }.toFloat()

        return when (gravity) {
            Gravity.END, Gravity.RIGHT -> resolvedWidth
            Gravity.START, Gravity.LEFT -> -resolvedWidth
            else -> resolvedWidth
        }
    }
}
