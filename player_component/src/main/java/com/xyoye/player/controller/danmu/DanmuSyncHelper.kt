package com.xyoye.player.controller.danmu

import com.xyoye.data_component.enums.PlayerType

/**
 * Pure-Kotlin helpers for synchronizing DanmakuFlameMaster's timer with playback speed and offset.
 */
object DanmuSyncHelper {

    const val SYNC_THRESHOLD_MS = 500L
    const val DANMU_MAX_SCROLL_SPEED_FACTOR = 2.5f
    const val DANMU_MIN_SCROLL_SPEED_FACTOR = 0.1f

    /**
     * Resolves the clock speed passed to `DanmakuContext.setSpeed()`.
     *
     * IJK does not report consistent accelerated playback, so its danmaku clock stays at 1.0x.
     * DanmakuFlameMaster's `DrawHandler.syncTimer()` clamps frame deltas to `>= mFrameUpdateRate`,
     * so speeds below 1.0x are reset to 1.0f here and slowed accurately by `AbsDanmakuSync`.
     */
    fun resolveClockSpeed(playerType: PlayerType, playbackSpeed: Float): Float {
        if (playerType == PlayerType.TYPE_IJK_PLAYER) {
            return 1f
        }
        if (!playbackSpeed.isFinite() || playbackSpeed <= 0f) {
            return 1f
        }
        return playbackSpeed.coerceAtLeast(1f)
    }

    /**
     * Resolves the `scrollSpeedFactor` passed to `DanmakuContext.setScrollSpeedFactor()`.
     *
     * A scrolling danmaku's wall-clock crossing time is `(initialDuration * effectiveFactor) / clockSpeed`.
     * When [followVideoSpeed] is true, scroll speed scales with [playbackSpeed] (including `< 1x`).
     * When false, scroll speed stays at normal 1x speed while the spawn timeline stays synced.
     */
    fun resolveScrollSpeedFactor(
        speedPercent: Int,
        playerType: PlayerType,
        playbackSpeed: Float,
        followVideoSpeed: Boolean
    ): Float {
        val clampedPercent = speedPercent.coerceIn(0, 100)
        val baseFactor = (DANMU_MAX_SCROLL_SPEED_FACTOR * (1f - clampedPercent / 100f))
            .coerceAtLeast(DANMU_MIN_SCROLL_SPEED_FACTOR)
        val safePlaybackSpeed = if (playbackSpeed.isFinite() && playbackSpeed > 0f) {
            playbackSpeed
        } else {
            1f
        }
        val clockSpeed = resolveClockSpeed(playerType, safePlaybackSpeed)
        val effectiveFactor = if (followVideoSpeed) {
            baseFactor * (clockSpeed / safePlaybackSpeed)
        } else {
            baseFactor * clockSpeed
        }
        return effectiveFactor.coerceAtLeast(DANMU_MIN_SCROLL_SPEED_FACTOR)
    }

    /**
     * Computes a non-negative danmaku target timestamp after applying user offset.
     */
    fun resolveTargetTimeMs(positionMs: Long, offsetMs: Long): Long {
        return (positionMs + offsetMs).coerceAtLeast(0L)
    }
}
