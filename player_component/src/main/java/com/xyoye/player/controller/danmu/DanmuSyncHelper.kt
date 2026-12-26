package com.xyoye.player.controller.danmu

import com.xyoye.data_component.enums.PlayerType

/**
 * Pure-Kotlin helpers for synchronizing AkDanmaku's nanosecond timer with playback speed and offset.
 */
object DanmuSyncHelper {

    const val SYNC_THRESHOLD_MS = 600L
    const val STEADY_SYNC_THRESHOLD_MS = 900L
    const val RESUME_SYNC_THRESHOLD_MS = 350L
    const val SYNC_COOLDOWN_MS = 1_500L
    const val DEFAULT_FIXED_DURATION_MS = 4000L

    private const val SLOWEST_ROLLING_DURATION_MS = 10_500f
    private const val ROLLING_DURATION_RANGE_MS = 8_000f
    private const val REFERENCE_VIEWPORT_DP = 682f
    private const val MIN_WIDTH_SCALE = 0.85f
    private const val MAX_WIDTH_SCALE = 1.35f
    private const val MIN_ROLLING_DURATION_MS = 1_500L
    private const val MAX_ROLLING_DURATION_MS = 30_000L

    fun shouldSyncProgress(driftMs: Long, elapsedSinceLastSyncMs: Long): Boolean {
        return driftMs > STEADY_SYNC_THRESHOLD_MS && elapsedSinceLastSyncMs >= SYNC_COOLDOWN_MS
    }

    /**
     * Resolves the clock speed passed to `DanmakuPlayer.updatePlaySpeed()`.
     *
     * AkDanmaku's `DanmakuTimer` steps in floating-point nanoseconds and natively handles `< 1.0x`.
     * IJK does not report consistent accelerated playback, so its danmaku clock stays at 1.0x.
     */
    fun resolveClockSpeed(playerType: PlayerType, playbackSpeed: Float): Float {
        if (playerType == PlayerType.TYPE_IJK_PLAYER) {
            return 1f
        }
        if (!playbackSpeed.isFinite() || playbackSpeed <= 0f) {
            return 1f
        }
        return playbackSpeed.coerceIn(0.1f, 8.0f)
    }

    /**
     * Resolves `DanmakuConfig.rollingDurationMs`.
     *
     * Higher [speedPercent] produces faster scrolling (shorter duration).
     * When [followVideoSpeed] is true, wall-clock crossing time scales inversely with [playbackSpeed].
     * When false, wall-clock crossing time stays constant at normal 1x speed while the timeline stays synced.
     */
    fun resolveRollingDurationMs(
        speedPercent: Int,
        playerType: PlayerType,
        playbackSpeed: Float,
        followVideoSpeed: Boolean,
        viewportWidthPx: Int = 1920,
        density: Float = 2f
    ): Long {
        val clampedPercent = speedPercent.coerceIn(0, 100)
        val baseMs = SLOWEST_ROLLING_DURATION_MS - (clampedPercent / 100f) * ROLLING_DURATION_RANGE_MS
        val widthDp = if (viewportWidthPx > 0 && density.isFinite() && density > 0f) {
            viewportWidthPx / density
        } else {
            REFERENCE_VIEWPORT_DP
        }
        val widthScale = (widthDp / REFERENCE_VIEWPORT_DP).coerceIn(MIN_WIDTH_SCALE, MAX_WIDTH_SCALE)
        val scaledBaseMs = baseMs * widthScale

        val safePlaybackSpeed = if (playbackSpeed.isFinite() && playbackSpeed > 0f) playbackSpeed else 1f
        val clockSpeed = resolveClockSpeed(playerType, safePlaybackSpeed)
        val effectiveDurationMs = if (followVideoSpeed) {
            scaledBaseMs * (clockSpeed / safePlaybackSpeed)
        } else {
            scaledBaseMs * clockSpeed
        }
        return effectiveDurationMs.toLong().coerceIn(MIN_ROLLING_DURATION_MS, MAX_ROLLING_DURATION_MS)
    }

    /**
     * Resolves `DanmakuConfig.durationMs` for top/bottom fixed danmaku.
     * When [followVideoSpeed] is false, scales by clock speed so fixed danmaku stay visible for ~4s wall-clock.
     */
    fun resolveFixedDurationMs(
        playerType: PlayerType,
        playbackSpeed: Float,
        followVideoSpeed: Boolean
    ): Long {
        if (followVideoSpeed) {
            return DEFAULT_FIXED_DURATION_MS
        }
        val clockSpeed = resolveClockSpeed(playerType, playbackSpeed)
        return (DEFAULT_FIXED_DURATION_MS * clockSpeed).toLong().coerceIn(1_500L, 30_000L)
    }

    /**
     * Resolves the effective playback speed from the controller, falling back to saved speed then 1f.
     */
    fun resolveEffectivePlaybackSpeed(controllerSpeed: Float?, savedSpeed: Float): Float {
        if (controllerSpeed != null && controllerSpeed.isFinite() && controllerSpeed > 0f) {
            return controllerSpeed
        }
        if (savedSpeed.isFinite() && savedSpeed > 0f) {
            return savedSpeed
        }
        return 1f
    }

    /**
     * Detects when AkDanmaku's internal viewport resize overwrites rolling or fixed danmaku durations.
     */
    fun needsRollingDurationRestore(
        actualRollingMs: Long,
        expectedRollingMs: Long,
        actualFixedMs: Long,
        expectedFixedMs: Long
    ): Boolean {
        return actualRollingMs != expectedRollingMs || actualFixedMs != expectedFixedMs
    }

    /**
     * Computes a non-negative danmaku target timestamp after applying user offset.
     */
    fun resolveTargetTimeMs(positionMs: Long, offsetMs: Long): Long {
        return (positionMs + offsetMs).coerceAtLeast(0L)
    }
}
