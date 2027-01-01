package com.xyoye.player.controller.danmu

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AkDanmakuSmoothnessEnhancerTest {

    @Test
    fun reflectionTargetsExistInAkDanmaku() {
        assertNotNull("DanmakuPlayer.engine missing", AkDanmakuSmoothnessEnhancer.playerEngineField)
        assertNotNull("DanmakuPlayer.getActionHandler missing", AkDanmakuSmoothnessEnhancer.playerActionHandlerMethod)
        assertNotNull(
            "DanmakuPlayer.actionHandler\$delegate missing",
            AkDanmakuSmoothnessEnhancer.playerActionHandlerDelegateField
        )
        assertNotNull("DanmakuPlayer.Companion.setManualStep missing", AkDanmakuSmoothnessEnhancer.playerSetManualStepMethod)

        assertNotNull("DanmakuEngine.timer missing", AkDanmakuSmoothnessEnhancer.engineTimerField)
        assertNotNull("DanmakuEngine.preAct missing", AkDanmakuSmoothnessEnhancer.enginePreActMethod)
        assertNotNull("DanmakuEngine.act missing", AkDanmakuSmoothnessEnhancer.engineActMethod)
        assertNotNull("DanmakuEngine.getSystem missing", AkDanmakuSmoothnessEnhancer.engineGetSystemMethod)

        assertNotNull("RenderSystem.drawPaint missing", AkDanmakuSmoothnessEnhancer.renderDrawPaintField)
        assertNotNull("RenderSystem.lastRenderGeneration missing", AkDanmakuSmoothnessEnhancer.renderLastGenField)

        assertNotNull("LayoutSystem.layouter missing", AkDanmakuSmoothnessEnhancer.layoutSystemLayouterField)
        assertNotNull("TypedDanmakuLayouter.layouters missing", AkDanmakuSmoothnessEnhancer.typedLayouterMapField)
        assertNotNull("BaseLayouter.locator missing", AkDanmakuSmoothnessEnhancer.baseLayouterLocatorField)

        assertNotNull("DanmakuItem.getDrawState missing", AkDanmakuSmoothnessEnhancer.itemDrawStateMethod)
        assertNotNull("DanmakuItem.getTimePosition missing", AkDanmakuSmoothnessEnhancer.itemTimePositionMethod)
        assertNotNull("DrawState.getWidth missing", AkDanmakuSmoothnessEnhancer.drawStateWidthMethod)
        assertNotNull("DrawState.setPositionX missing", AkDanmakuSmoothnessEnhancer.drawStateSetPosXMethod)
        assertNotNull("DrawState.setVisibility missing", AkDanmakuSmoothnessEnhancer.drawStateSetVisibilityMethod)

        assertNotNull("DanmakuTimer.currentNanoTime missing", AkDanmakuSmoothnessEnhancer.timerCurrentNanoTimeField)
        assertNotNull("DanmakuTimer.deltaTimeSeconds missing", AkDanmakuSmoothnessEnhancer.timerDeltaTimeSecondsField)
        assertNotNull("DanmakuTimer.lastFrameTime missing", AkDanmakuSmoothnessEnhancer.timerLastFrameTimeField)
        assertNotNull("DanmakuTimer.paused missing", AkDanmakuSmoothnessEnhancer.timerPausedField)
        assertNotNull("DanmakuTimer.factor missing", AkDanmakuSmoothnessEnhancer.timerFactorField)
    }

    @Test
    fun computeCachePoolBytesAdaptsToArchitectureAndHeap() {
        val mb = 1024 * 1024
        assertEquals(48 * mb, AkDanmakuSmoothnessEnhancer.computeCachePoolBytes(is64Bit = true, maxHeapBytes = 128L * mb))
        assertEquals(48 * mb, AkDanmakuSmoothnessEnhancer.computeCachePoolBytes(is64Bit = true, maxHeapBytes = 512L * mb))
        assertEquals(32 * mb, AkDanmakuSmoothnessEnhancer.computeCachePoolBytes(is64Bit = false, maxHeapBytes = 256L * mb))
        assertEquals(32 * mb, AkDanmakuSmoothnessEnhancer.computeCachePoolBytes(is64Bit = false, maxHeapBytes = 512L * mb))
        assertEquals(20 * mb, AkDanmakuSmoothnessEnhancer.computeCachePoolBytes(is64Bit = false, maxHeapBytes = 192L * mb))
    }

    @Test
    fun rollingPositionInterpolatorPreservesSubMillisecondPrecision() {
        val x0 = RollingPositionInterpolator.computeRollingX(
            exactNowMs = 1000.0,
            itemPositionMs = 1000L,
            viewportWidth = 1920,
            itemWidth = 280f,
            rollingDurationMs = 8000L
        )
        val xHalf = RollingPositionInterpolator.computeRollingX(
            exactNowMs = 1000.5,
            itemPositionMs = 1000L,
            viewportWidth = 1920,
            itemWidth = 280f,
            rollingDurationMs = 8000L
        )
        val x1 = RollingPositionInterpolator.computeRollingX(
            exactNowMs = 1001.0,
            itemPositionMs = 1000L,
            viewportWidth = 1920,
            itemWidth = 280f,
            rollingDurationMs = 8000L
        )

        assertEquals(1920f, x0, 0.001f)
        // 2200px / 8000ms = 0.275 px/ms, so +0.5ms must advance by ~0.1375px smoothly.
        assertTrue("Expected xHalf < x0", xHalf < x0)
        assertTrue("Expected x1 < xHalf", x1 < xHalf)
        assertEquals(0.1375f, x0 - xHalf, 0.002f)
        assertEquals(0.275f, x0 - x1, 0.002f)
        assertEquals(
            1920f,
            RollingPositionInterpolator.computeRollingX(1500.0, 1000L, 1920, 280f, 0L),
            0.001f
        )
    }
}
