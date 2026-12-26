package com.xyoye.player.controller.danmu

import com.xyoye.data_component.enums.PlayerType
import org.junit.Assert.assertEquals
import org.junit.Test

class DanmuStyleAndSyncTest {

    @Test
    fun resolveClockSpeedMatchesKernelAndClampsBelowOne() {
        val speeds = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f, 3.0f)
        val nonIjkTypes = listOf(
            PlayerType.TYPE_MPV_PLAYER,
            PlayerType.TYPE_EXO_PLAYER,
            PlayerType.TYPE_VLC_PLAYER
        )

        for (type in nonIjkTypes) {
            assertEquals(1.0f, DanmuSyncHelper.resolveClockSpeed(type, 0.5f), 0.0001f)
            assertEquals(1.0f, DanmuSyncHelper.resolveClockSpeed(type, 0.75f), 0.0001f)
            assertEquals(1.0f, DanmuSyncHelper.resolveClockSpeed(type, 1.0f), 0.0001f)
            assertEquals(1.25f, DanmuSyncHelper.resolveClockSpeed(type, 1.25f), 0.0001f)
            assertEquals(1.5f, DanmuSyncHelper.resolveClockSpeed(type, 1.5f), 0.0001f)
            assertEquals(2.0f, DanmuSyncHelper.resolveClockSpeed(type, 2.0f), 0.0001f)
            assertEquals(3.0f, DanmuSyncHelper.resolveClockSpeed(type, 3.0f), 0.0001f)
            assertEquals(1.0f, DanmuSyncHelper.resolveClockSpeed(type, 0f), 0.0001f)
            assertEquals(1.0f, DanmuSyncHelper.resolveClockSpeed(type, -1.5f), 0.0001f)
            assertEquals(1.0f, DanmuSyncHelper.resolveClockSpeed(type, Float.NaN), 0.0001f)
            assertEquals(1.0f, DanmuSyncHelper.resolveClockSpeed(type, Float.POSITIVE_INFINITY), 0.0001f)
        }

        for (speed in speeds) {
            assertEquals(1.0f, DanmuSyncHelper.resolveClockSpeed(PlayerType.TYPE_IJK_PLAYER, speed), 0.0001f)
        }
    }

    @Test
    fun resolveTargetTimeMsAppliesOffsetAndClampsNegative() {
        assertEquals(1500L, DanmuSyncHelper.resolveTargetTimeMs(1000L, 500L))
        assertEquals(400L, DanmuSyncHelper.resolveTargetTimeMs(1000L, -600L))
        assertEquals(0L, DanmuSyncHelper.resolveTargetTimeMs(1000L, -2000L))
        assertEquals(0L, DanmuSyncHelper.resolveTargetTimeMs(0L, 0L))
    }

    @Test
    fun shadowParamsScaleForPercentAndPopupMode() {
        assertEquals(DanmuShadowParams(0f, 0f), ShadowTextCacheStuffer.computeShadowParams(0, isPopup = false))
        assertEquals(DanmuShadowParams(0f, 0f), ShadowTextCacheStuffer.computeShadowParams(-20, isPopup = false))
        assertEquals(DanmuShadowParams(0f, 0f), ShadowTextCacheStuffer.computeShadowParams(0, isPopup = true))

        val half = ShadowTextCacheStuffer.computeShadowParams(50, isPopup = false)
        assertEquals(6f, half.radius, 0.0001f)
        assertEquals(2.1f, half.offset, 0.0001f)

        val full = ShadowTextCacheStuffer.computeShadowParams(150, isPopup = false)
        assertEquals(12f, full.radius, 0.0001f)
        assertEquals(4.2f, full.offset, 0.0001f)

        val popupFull = ShadowTextCacheStuffer.computeShadowParams(100, isPopup = true)
        assertEquals(6f, popupFull.radius, 0.0001f)
        assertEquals(2.1f, popupFull.offset, 0.0001f)
    }

    @Test
    fun shadowColorScalesAlphaAndPreservesRgb() {
        val base = (0xFF shl 24) or (16 shl 16) or (32 shl 8) or 48
        val opaqueColor = ShadowTextCacheStuffer.computeShadowColor(base, 255)
        assertEquals(216, (opaqueColor ushr 24) and 0xFF)
        assertEquals(16, (opaqueColor ushr 16) and 0xFF)
        assertEquals(32, (opaqueColor ushr 8) and 0xFF)
        assertEquals(48, opaqueColor and 0xFF)

        val translucent = ShadowTextCacheStuffer.computeShadowColor(base, 100)
        assertEquals(85, (translucent ushr 24) and 0xFF)
        assertEquals(16, (translucent ushr 16) and 0xFF)
        assertEquals(32, (translucent ushr 8) and 0xFF)
        assertEquals(48, translucent and 0xFF)

        val zero = ShadowTextCacheStuffer.computeShadowColor(base, 0)
        assertEquals(0, (zero ushr 24) and 0xFF)
    }

    @Test
    fun resolveScrollSpeedFactorFollowModeScalesWithPlaybackSpeed() {
        val speedPercent = 35
        val baseFactor = DanmuSyncHelper.DANMU_MAX_SCROLL_SPEED_FACTOR * (1f - speedPercent / 100f)

        val mpv1x = DanmuSyncHelper.resolveScrollSpeedFactor(speedPercent, PlayerType.TYPE_MPV_PLAYER, 1.0f, true)
        val mpv15x = DanmuSyncHelper.resolveScrollSpeedFactor(speedPercent, PlayerType.TYPE_MPV_PLAYER, 1.5f, true)
        val mpv2x = DanmuSyncHelper.resolveScrollSpeedFactor(speedPercent, PlayerType.TYPE_MPV_PLAYER, 2.0f, true)
        val mpv05x = DanmuSyncHelper.resolveScrollSpeedFactor(speedPercent, PlayerType.TYPE_MPV_PLAYER, 0.5f, true)

        assertEquals(baseFactor, mpv1x, 0.0001f)
        assertEquals(baseFactor, mpv15x, 0.0001f)
        assertEquals(baseFactor, mpv2x, 0.0001f)
        // Below 1.0x clock is clamped to 1.0f, so factor doubles to keep wall-clock speed at 0.5x.
        assertEquals(baseFactor * 2f, mpv05x, 0.0001f)
    }

    @Test
    fun resolveScrollSpeedFactorNormalModeKeepsConstantWallClockSpeed() {
        val speedPercent = 35
        val baseFactor = DanmuSyncHelper.DANMU_MAX_SCROLL_SPEED_FACTOR * (1f - speedPercent / 100f)

        for (playbackSpeed in listOf(0.5f, 1.0f, 1.5f, 2.0f)) {
            val mpvFactor = DanmuSyncHelper.resolveScrollSpeedFactor(
                speedPercent,
                PlayerType.TYPE_MPV_PLAYER,
                playbackSpeed,
                followVideoSpeed = false
            )
            val mpvClock = DanmuSyncHelper.resolveClockSpeed(PlayerType.TYPE_MPV_PLAYER, playbackSpeed)
            assertEquals(baseFactor, mpvFactor / mpvClock, 0.0001f)
        }

        val ijk2x = DanmuSyncHelper.resolveScrollSpeedFactor(
            speedPercent,
            PlayerType.TYPE_IJK_PLAYER,
            playbackSpeed = 2.0f,
            followVideoSpeed = false
        )
        assertEquals(baseFactor, ijk2x, 0.0001f)
    }

    @Test
    fun resolveScrollSpeedFactorHandlesEdgeCases() {
        assertEquals(
            DanmuSyncHelper.DANMU_MAX_SCROLL_SPEED_FACTOR,
            DanmuSyncHelper.resolveScrollSpeedFactor(0, PlayerType.TYPE_MPV_PLAYER, 1.0f, true),
            0.0001f
        )
        assertEquals(
            DanmuSyncHelper.DANMU_MIN_SCROLL_SPEED_FACTOR,
            DanmuSyncHelper.resolveScrollSpeedFactor(100, PlayerType.TYPE_MPV_PLAYER, 1.0f, true),
            0.0001f
        )
        val expectedDefault = DanmuSyncHelper.DANMU_MAX_SCROLL_SPEED_FACTOR * 0.65f
        assertEquals(
            expectedDefault,
            DanmuSyncHelper.resolveScrollSpeedFactor(35, PlayerType.TYPE_MPV_PLAYER, 0f, true),
            0.0001f
        )
        assertEquals(
            expectedDefault,
            DanmuSyncHelper.resolveScrollSpeedFactor(35, PlayerType.TYPE_MPV_PLAYER, -1f, false),
            0.0001f
        )
        assertEquals(
            expectedDefault,
            DanmuSyncHelper.resolveScrollSpeedFactor(35, PlayerType.TYPE_MPV_PLAYER, Float.NaN, true),
            0.0001f
        )
    }

    @Test
    fun selectPreferredModePrefersHighestSameResolutionRefreshRate() {
        val m24 = DisplayModeInfo(1, 3840, 2160, 24f)
        val m30 = DisplayModeInfo(2, 3840, 2160, 30f)
        val m60 = DisplayModeInfo(3, 3840, 2160, 60f)
        val m120Fhd = DisplayModeInfo(4, 1920, 1080, 120f)
        val m120Uhd = DisplayModeInfo(5, 3840, 2160, 120f)
        val m144Uhd = DisplayModeInfo(6, 3840, 2160, 144f)

        // Never downgrade 4K@60Hz to 1080p@120Hz.
        assertEquals(m60, DisplayRefreshRateHelper.selectPreferredMode(m60, listOf(m24, m30, m60, m120Fhd)))
        // Prefer 60Hz over 24Hz/30Hz.
        assertEquals(m60, DisplayRefreshRateHelper.selectPreferredMode(m24, listOf(m24, m30, m60)))
        // Prefer 144Hz/120Hz when available at the same physical resolution.
        assertEquals(m120Uhd, DisplayRefreshRateHelper.selectPreferredMode(m60, listOf(m60, m120Uhd)))
        assertEquals(m144Uhd, DisplayRefreshRateHelper.selectPreferredMode(m60, listOf(m60, m120Uhd, m144Uhd)))

        // NTSC 59.94Hz stays on current mode when tied with 60.0Hz within epsilon.
        val mNtsc = DisplayModeInfo(7, 1920, 1080, 59.94f)
        val m60Fhd = DisplayModeInfo(8, 1920, 1080, 60.0f)
        assertEquals(mNtsc, DisplayRefreshRateHelper.selectPreferredMode(mNtsc, listOf(mNtsc, m60Fhd)))
    }

    @Test
    fun computeWallClockFpsCalculatesAccurateRates() {
        assertEquals(0f, DisplayRefreshRateHelper.computeWallClockFps(emptyList()), 0.0001f)
        assertEquals(0f, DisplayRefreshRateHelper.computeWallClockFps(listOf(1_000_000L)), 0.0001f)

        val fps60Samples = (0 until 60).map { it * 16_666_667L }
        assertEquals(60f, DisplayRefreshRateHelper.computeWallClockFps(fps60Samples), 0.1f)

        val fps120Samples = (0 until 60).map { it * 8_333_333L }
        assertEquals(120f, DisplayRefreshRateHelper.computeWallClockFps(fps120Samples), 0.2f)
    }
}
