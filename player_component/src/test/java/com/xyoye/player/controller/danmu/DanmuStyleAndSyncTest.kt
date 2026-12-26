package com.xyoye.player.controller.danmu

import com.xyoye.data_component.enums.PlayerType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DanmuStyleAndSyncTest {

    @Test
    fun resolveClockSpeedSupportsSubOneXAndClampsIjk() {
        val nonIjkTypes = listOf(
            PlayerType.TYPE_MPV_PLAYER,
            PlayerType.TYPE_EXO_PLAYER,
            PlayerType.TYPE_VLC_PLAYER
        )

        for (type in nonIjkTypes) {
            assertEquals(0.5f, DanmuSyncHelper.resolveClockSpeed(type, 0.5f), 0.0001f)
            assertEquals(0.75f, DanmuSyncHelper.resolveClockSpeed(type, 0.75f), 0.0001f)
            assertEquals(1.0f, DanmuSyncHelper.resolveClockSpeed(type, 1.0f), 0.0001f)
            assertEquals(1.25f, DanmuSyncHelper.resolveClockSpeed(type, 1.25f), 0.0001f)
            assertEquals(2.0f, DanmuSyncHelper.resolveClockSpeed(type, 2.0f), 0.0001f)
            assertEquals(3.0f, DanmuSyncHelper.resolveClockSpeed(type, 3.0f), 0.0001f)
            assertEquals(1.0f, DanmuSyncHelper.resolveClockSpeed(type, 0f), 0.0001f)
            assertEquals(1.0f, DanmuSyncHelper.resolveClockSpeed(type, -1.5f), 0.0001f)
            assertEquals(1.0f, DanmuSyncHelper.resolveClockSpeed(type, Float.NaN), 0.0001f)
            assertEquals(8.0f, DanmuSyncHelper.resolveClockSpeed(type, 12.0f), 0.0001f)
            assertEquals(0.1f, DanmuSyncHelper.resolveClockSpeed(type, 0.05f), 0.0001f)
        }

        for (speed in listOf(0.5f, 1.0f, 1.5f, 2.0f, 3.0f)) {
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
    fun resolveRollingDurationFollowsOrHoldsWallClockSpeed() {
        val base1x = DanmuSyncHelper.resolveRollingDurationMs(
            speedPercent = 35,
            playerType = PlayerType.TYPE_EXO_PLAYER,
            playbackSpeed = 1.0f,
            followVideoSpeed = true,
            viewportWidthPx = 1364,
            density = 2f
        )

        val follow2x = DanmuSyncHelper.resolveRollingDurationMs(
            speedPercent = 35,
            playerType = PlayerType.TYPE_EXO_PLAYER,
            playbackSpeed = 2.0f,
            followVideoSpeed = true,
            viewportWidthPx = 1364,
            density = 2f
        )
        // Follow mode keeps timeline duration equal to base so wall-clock duration halves at 2x.
        assertEquals(base1x, follow2x)

        val followHalf = DanmuSyncHelper.resolveRollingDurationMs(
            speedPercent = 35,
            playerType = PlayerType.TYPE_MPV_PLAYER,
            playbackSpeed = 0.5f,
            followVideoSpeed = true,
            viewportWidthPx = 1364,
            density = 2f
        )
        assertEquals(base1x, followHalf)

        val normal2x = DanmuSyncHelper.resolveRollingDurationMs(
            speedPercent = 35,
            playerType = PlayerType.TYPE_EXO_PLAYER,
            playbackSpeed = 2.0f,
            followVideoSpeed = false,
            viewportWidthPx = 1364,
            density = 2f
        )
        // Normal mode doubles timeline duration at 2x so wall-clock crossing time stays 1x.
        assertEquals(base1x * 2, normal2x)

        val normalHalf = DanmuSyncHelper.resolveRollingDurationMs(
            speedPercent = 35,
            playerType = PlayerType.TYPE_MPV_PLAYER,
            playbackSpeed = 0.5f,
            followVideoSpeed = false,
            viewportWidthPx = 1364,
            density = 2f
        )
        assertEquals(base1x / 2, normalHalf)

        val slowSetting = DanmuSyncHelper.resolveRollingDurationMs(0, PlayerType.TYPE_EXO_PLAYER, 1.0f, true, 1364, 2f)
        val fastSetting = DanmuSyncHelper.resolveRollingDurationMs(100, PlayerType.TYPE_EXO_PLAYER, 1.0f, true, 1364, 2f)
        assertTrue(slowSetting > base1x)
        assertTrue(base1x > fastSetting)
    }

    @Test
    fun resolveFixedDurationRespectsFollowToggle() {
        assertEquals(4000L, DanmuSyncHelper.resolveFixedDurationMs(PlayerType.TYPE_EXO_PLAYER, 2.0f, true))
        assertEquals(8000L, DanmuSyncHelper.resolveFixedDurationMs(PlayerType.TYPE_EXO_PLAYER, 2.0f, false))
        assertEquals(2000L, DanmuSyncHelper.resolveFixedDurationMs(PlayerType.TYPE_MPV_PLAYER, 0.5f, false))
        assertEquals(4000L, DanmuSyncHelper.resolveFixedDurationMs(PlayerType.TYPE_IJK_PLAYER, 2.0f, false))
    }

    @Test
    fun styleHelpersScaleCorrectly() {
        assertEquals(DanmuShadowParams(0f, 0f), DanmuStyleHelper.computeShadowParams(0, isPopup = false))
        assertEquals(DanmuShadowParams(6f, 2.1f), DanmuStyleHelper.computeShadowParams(50, isPopup = false))
        assertEquals(DanmuShadowParams(6f, 2.1f), DanmuStyleHelper.computeShadowParams(100, isPopup = true))

        val base = (0xFF shl 24) or (16 shl 16) or (32 shl 8) or 48
        val opaqueColor = DanmuStyleHelper.computeShadowColor(base, 255)
        assertEquals(216, (opaqueColor ushr 24) and 0xFF)
        assertEquals(16, (opaqueColor ushr 16) and 0xFF)
        assertEquals(32, (opaqueColor ushr 8) and 0xFF)
        assertEquals(48, opaqueColor and 0xFF)

        assertEquals(1.12f, DanmuStyleHelper.computeTextSizeScale(40, isPopup = false), 0.001f)
        assertEquals(0.56f, DanmuStyleHelper.computeTextSizeScale(40, isPopup = true), 0.001f)
        assertEquals(0f, DanmuStyleHelper.computeStrokeWidthPx(0, 2f, isPopup = false), 0.001f)
        assertEquals(3.2f, DanmuStyleHelper.computeStrokeWidthPx(20, 2f, isPopup = false), 0.001f)
        assertEquals(1.6f, DanmuStyleHelper.computeStrokeWidthPx(20, 2f, isPopup = true), 0.001f)
        assertEquals(0, DanmuStyleHelper.computeLineSpacingPx(0, 2f, isPopup = false))
        assertEquals(24, DanmuStyleHelper.computeLineSpacingPx(50, 2f, isPopup = false))
        assertEquals(0.85f, DanmuStyleHelper.computeScreenPart(85), 0.001f)
        assertEquals(0.10f, DanmuStyleHelper.computeScreenPart(0), 0.001f)
        assertEquals(0.50f, DanmuStyleHelper.computeEffectiveScreenPart(100, 10, 54f, 1080), 0.001f)
        assertEquals(0.25f, DanmuStyleHelper.computeEffectiveScreenPart(25, 10, 54f, 1080), 0.001f)
        assertEquals(270, DanmuStyleHelper.computeTopMarginPx(100, 1080))
        assertEquals(0, DanmuStyleHelper.computeTopMarginPx(0, 1080))
    }

    @Test
    fun selectPreferredModePrefersHighestSameResolutionRefreshRate() {
        val m24 = DisplayModeInfo(1, 3840, 2160, 24f)
        val m30 = DisplayModeInfo(2, 3840, 2160, 30f)
        val m60 = DisplayModeInfo(3, 3840, 2160, 60f)
        val m120Fhd = DisplayModeInfo(4, 1920, 1080, 120f)
        val m120Uhd = DisplayModeInfo(5, 3840, 2160, 120f)
        val m144Uhd = DisplayModeInfo(6, 3840, 2160, 144f)

        assertEquals(m60, DisplayRefreshRateHelper.selectPreferredMode(m60, listOf(m24, m30, m60, m120Fhd)))
        assertEquals(m60, DisplayRefreshRateHelper.selectPreferredMode(m24, listOf(m24, m30, m60)))
        assertEquals(m120Uhd, DisplayRefreshRateHelper.selectPreferredMode(m60, listOf(m60, m120Uhd)))
        assertEquals(m144Uhd, DisplayRefreshRateHelper.selectPreferredMode(m60, listOf(m60, m120Uhd, m144Uhd)))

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

    @Test
    fun alignCacheDimensionRoundsToBucketAndCapsAtMax() {
        assertEquals(32, DanmuStyleHelper.alignCacheDimension(1, 32, 2048))
        assertEquals(32, DanmuStyleHelper.alignCacheDimension(32, 32, 2048))
        assertEquals(64, DanmuStyleHelper.alignCacheDimension(33, 32, 2048))
        assertEquals(256, DanmuStyleHelper.alignCacheDimension(225, 32, 2048))
        assertEquals(2048, DanmuStyleHelper.alignCacheDimension(2500, 32, 2048))
        assertEquals(2016, DanmuStyleHelper.alignCacheDimension(2020, 32, 2020))
        assertEquals(44, DanmuStyleHelper.alignCacheDimension(41, 4, 512))
    }

    @Test
    fun shouldSyncProgressEnforcesThresholdAndCooldown() {
        assertEquals(false, DanmuSyncHelper.shouldSyncProgress(899L, 2_000L))
        assertEquals(false, DanmuSyncHelper.shouldSyncProgress(1_200L, 1_499L))
        assertEquals(true, DanmuSyncHelper.shouldSyncProgress(901L, 1_500L))
        assertEquals(true, DanmuSyncHelper.shouldSyncProgress(2_000L, 5_000L))
    }

    @Test
    fun resolveEffectivePlaybackSpeedPrefersValidControllerSpeedThenSavedSpeed() {
        assertEquals(1.5f, DanmuSyncHelper.resolveEffectivePlaybackSpeed(1.5f, 2.0f), 0.0001f)
        assertEquals(2.0f, DanmuSyncHelper.resolveEffectivePlaybackSpeed(null, 2.0f), 0.0001f)
        assertEquals(2.0f, DanmuSyncHelper.resolveEffectivePlaybackSpeed(0f, 2.0f), 0.0001f)
        assertEquals(2.0f, DanmuSyncHelper.resolveEffectivePlaybackSpeed(-1f, 2.0f), 0.0001f)
        assertEquals(2.0f, DanmuSyncHelper.resolveEffectivePlaybackSpeed(Float.NaN, 2.0f), 0.0001f)
        assertEquals(1.0f, DanmuSyncHelper.resolveEffectivePlaybackSpeed(null, 0f), 0.0001f)
        assertEquals(1.0f, DanmuSyncHelper.resolveEffectivePlaybackSpeed(Float.POSITIVE_INFINITY, Float.NaN), 0.0001f)
    }

    @Test
    fun needsRollingDurationRestoreDetectsViewportClobber() {
        assertEquals(false, DanmuSyncHelper.needsRollingDurationRestore(12_000L, 12_000L, 8_000L, 8_000L))
        assertEquals(true, DanmuSyncHelper.needsRollingDurationRestore(6_500L, 12_000L, 8_000L, 8_000L))
        assertEquals(true, DanmuSyncHelper.needsRollingDurationRestore(12_000L, 12_000L, 4_000L, 8_000L))
        assertEquals(true, DanmuSyncHelper.needsRollingDurationRestore(5_000L, 12_000L, 4_000L, 8_000L))
    }
}
