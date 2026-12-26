package com.xyoye.player.controller.setting

import android.view.Gravity
import org.junit.Assert.assertEquals
import org.junit.Test

class SettingPanelLayoutHelperTest {

    @Test
    fun computeHiddenTranslationXUsesActualWidthForEndGravity() {
        assertEquals(
            960f,
            SettingPanelLayoutHelper.computeHiddenTranslationX(
                gravity = Gravity.END,
                measuredWidthPx = 960,
                layoutParamWidthPx = 900,
                fallbackWidthPx = 960
            ),
            0.001f
        )
        assertEquals(
            900f,
            SettingPanelLayoutHelper.computeHiddenTranslationX(
                gravity = Gravity.END,
                measuredWidthPx = 0,
                layoutParamWidthPx = 900,
                fallbackWidthPx = 960
            ),
            0.001f
        )
        assertEquals(
            960f,
            SettingPanelLayoutHelper.computeHiddenTranslationX(
                gravity = Gravity.END,
                measuredWidthPx = 0,
                layoutParamWidthPx = -1,
                fallbackWidthPx = 960
            ),
            0.001f
        )
    }

    @Test
    fun computeHiddenTranslationXNegatesWidthForStartGravity() {
        assertEquals(
            -900f,
            SettingPanelLayoutHelper.computeHiddenTranslationX(
                gravity = Gravity.START,
                measuredWidthPx = 900,
                layoutParamWidthPx = 0,
                fallbackWidthPx = 960
            ),
            0.001f
        )
        assertEquals(
            -960f,
            SettingPanelLayoutHelper.computeHiddenTranslationX(
                gravity = Gravity.LEFT,
                measuredWidthPx = 0,
                layoutParamWidthPx = 0,
                fallbackWidthPx = 960
            ),
            0.001f
        )
    }
}
