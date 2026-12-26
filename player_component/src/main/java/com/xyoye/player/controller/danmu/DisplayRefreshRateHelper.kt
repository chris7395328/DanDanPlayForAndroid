package com.xyoye.player.controller.danmu

import android.app.Activity
import android.os.Build
import kotlin.math.abs

data class DisplayModeInfo(
    val modeId: Int,
    val physicalWidth: Int,
    val physicalHeight: Int,
    val refreshRate: Float
)

/**
 * Helpers for keeping the player window at >= 60Hz (or the panel's highest refresh rate)
 * without changing physical resolution, and computing real wall-clock danmaku FPS.
 */
object DisplayRefreshRateHelper {

    const val MIN_TARGET_REFRESH_RATE = 59.5f
    private const val RATE_TIE_EPSILON = 0.1f

    fun selectPreferredMode(
        currentMode: DisplayModeInfo,
        supportedModes: List<DisplayModeInfo>
    ): DisplayModeInfo {
        val sameResolutionModes = supportedModes.filter {
            it.physicalWidth == currentMode.physicalWidth &&
                it.physicalHeight == currentMode.physicalHeight
        }
        if (sameResolutionModes.isEmpty()) {
            return currentMode
        }

        val candidates = sameResolutionModes.filter {
            it.refreshRate >= MIN_TARGET_REFRESH_RATE
        }.ifEmpty {
            sameResolutionModes
        }

        val highestRate = candidates.maxOf { it.refreshRate }
        if (currentMode.refreshRate >= highestRate - RATE_TIE_EPSILON &&
            candidates.any { it.modeId == currentMode.modeId }
        ) {
            return currentMode
        }

        return candidates.maxByOrNull { it.refreshRate } ?: currentMode
    }

    fun computeWallClockFps(timestampsNanos: Collection<Long>): Float {
        if (timestampsNanos.size < 2) {
            return 0f
        }
        val first = timestampsNanos.first()
        val last = timestampsNanos.last()
        val elapsedNanos = last - first
        if (elapsedNanos <= 0L) {
            return 0f
        }
        return (timestampsNanos.size - 1) * 1_000_000_000f / elapsedNanos
    }

    fun applyHighRefreshRate(activity: Activity) {
        runCatching {
            val display = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                activity.display
            } else {
                @Suppress("DEPRECATION")
                activity.windowManager.defaultDisplay
            } ?: return

            val window = activity.window ?: return
            val attrs = window.attributes ?: return

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                val activeMode = display.mode
                val currentInfo = DisplayModeInfo(
                    modeId = activeMode.modeId,
                    physicalWidth = activeMode.physicalWidth,
                    physicalHeight = activeMode.physicalHeight,
                    refreshRate = activeMode.refreshRate
                )
                val supportedInfos = display.supportedModes.map { mode ->
                    DisplayModeInfo(
                        modeId = mode.modeId,
                        physicalWidth = mode.physicalWidth,
                        physicalHeight = mode.physicalHeight,
                        refreshRate = mode.refreshRate
                    )
                }
                val preferred = selectPreferredMode(currentInfo, supportedInfos)
                if (attrs.preferredDisplayModeId != preferred.modeId) {
                    attrs.preferredDisplayModeId = preferred.modeId
                    window.attributes = attrs
                }
            } else {
                val targetRate = maxOf(60f, display.refreshRate)
                @Suppress("DEPRECATION")
                if (abs(attrs.preferredRefreshRate - targetRate) >= RATE_TIE_EPSILON) {
                    attrs.preferredRefreshRate = targetRate
                    window.attributes = attrs
                }
            }
        }
    }
}
