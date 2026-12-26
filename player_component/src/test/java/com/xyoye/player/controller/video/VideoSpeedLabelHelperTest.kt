package com.xyoye.player.controller.video

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoSpeedLabelHelperTest {

    @Test
    fun isDefaultSpeedHandlesNominalAndInvalidValues() {
        assertTrue(VideoSpeedLabelHelper.isDefaultSpeed(1.0f))
        assertTrue(VideoSpeedLabelHelper.isDefaultSpeed(1.002f))
        assertTrue(VideoSpeedLabelHelper.isDefaultSpeed(0f))
        assertTrue(VideoSpeedLabelHelper.isDefaultSpeed(-1.5f))
        assertTrue(VideoSpeedLabelHelper.isDefaultSpeed(Float.NaN))
        assertTrue(VideoSpeedLabelHelper.isDefaultSpeed(Float.POSITIVE_INFINITY))

        assertFalse(VideoSpeedLabelHelper.isDefaultSpeed(0.75f))
        assertFalse(VideoSpeedLabelHelper.isDefaultSpeed(1.25f))
        assertFalse(VideoSpeedLabelHelper.isDefaultSpeed(2.0f))
    }

    @Test
    fun formatSpeedValueAndBottomBarLabelMatchPresetsAndCustom() {
        assertEquals("倍速", VideoSpeedLabelHelper.formatBottomBarLabel(1.0f))
        assertEquals("倍速", VideoSpeedLabelHelper.formatBottomBarLabel(0f))
        assertEquals("倍速", VideoSpeedLabelHelper.formatBottomBarLabel(Float.NaN))

        assertEquals("0.5x", VideoSpeedLabelHelper.formatBottomBarLabel(0.5f))
        assertEquals("0.75x", VideoSpeedLabelHelper.formatBottomBarLabel(0.75f))
        assertEquals("1.25x", VideoSpeedLabelHelper.formatBottomBarLabel(1.25f))
        assertEquals("1.5x", VideoSpeedLabelHelper.formatBottomBarLabel(1.5f))
        assertEquals("1.75x", VideoSpeedLabelHelper.formatBottomBarLabel(1.75f))
        assertEquals("2.0x", VideoSpeedLabelHelper.formatBottomBarLabel(2.0f))
        assertEquals("3.0x", VideoSpeedLabelHelper.formatBottomBarLabel(3.0f))
        assertEquals("1.15x", VideoSpeedLabelHelper.formatBottomBarLabel(1.15f))

        assertEquals("1.0x", VideoSpeedLabelHelper.formatSpeedValue(1.0f))
        assertEquals("1.0x", VideoSpeedLabelHelper.formatSpeedValue(-2.0f))
    }

    @Test
    fun snapToSliderRangeClampsAndAlignsToStepGrid() {
        assertEquals(1.0f, VideoSpeedLabelHelper.snapToSliderRange(Float.NaN), 0.0001f)
        assertEquals(1.0f, VideoSpeedLabelHelper.snapToSliderRange(-1f), 0.0001f)
        assertEquals(0.25f, VideoSpeedLabelHelper.snapToSliderRange(0.1f), 0.0001f)
        assertEquals(4.0f, VideoSpeedLabelHelper.snapToSliderRange(5.0f), 0.0001f)
        assertEquals(1.25f, VideoSpeedLabelHelper.snapToSliderRange(1.23f), 0.0001f)
        assertEquals(1.5f, VideoSpeedLabelHelper.snapToSliderRange(1.52f), 0.0001f)
    }
}
