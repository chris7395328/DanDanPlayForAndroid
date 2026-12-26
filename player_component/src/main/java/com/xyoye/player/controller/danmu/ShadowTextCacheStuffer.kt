package com.xyoye.player.controller.danmu

import android.graphics.Canvas
import android.graphics.Paint
import android.text.TextPaint
import master.flame.danmaku.danmaku.model.BaseDanmaku
import master.flame.danmaku.danmaku.model.android.AndroidDisplayer
import master.flame.danmaku.danmaku.model.android.SimpleTextCacheStuffer
import kotlin.math.ceil

data class DanmuShadowParams(
    val radius: Float,
    val offset: Float
)

/**
 * Custom text cache stuffer that allows danmaku stroke, shadow, and bold to be combined
 * inside DanmakuFlameMaster's drawing cache without clipping.
 */
class ShadowTextCacheStuffer : SimpleTextCacheStuffer() {

    companion object {
        private const val MAX_SHADOW_RADIUS = 12f
        private const val SHADOW_OFFSET_RATIO = 0.35f
        private const val SHADOW_ALPHA_RATIO = 0.85f

        fun computeShadowParams(shadowPercent: Int, isPopup: Boolean): DanmuShadowParams {
            val clamped = shadowPercent.coerceIn(0, 100)
            if (clamped == 0) {
                return DanmuShadowParams(radius = 0f, offset = 0f)
            }
            val scale = if (isPopup) 0.5f else 1f
            val radius = (clamped / 100f) * MAX_SHADOW_RADIUS * scale
            val offset = radius * SHADOW_OFFSET_RATIO
            return DanmuShadowParams(radius = radius, offset = offset)
        }

        fun computeShadowColor(baseShadowColor: Int, paintAlpha: Int): Int {
            val alpha = (paintAlpha * SHADOW_ALPHA_RATIO).toInt().coerceIn(0, 255)
            return (alpha shl 24) or (baseShadowColor and 0x00FFFFFF)
        }
    }

    @Volatile
    var shadowRadius: Float = 0f

    @Volatile
    var shadowOffset: Float = 0f

    private val drawingHasStroke = ThreadLocal<Boolean>()

    override fun measure(danmaku: BaseDanmaku, paint: TextPaint, fromWorkerThread: Boolean) {
        super.measure(danmaku, paint, fromWorkerThread)
        val radius = shadowRadius
        if (radius > 0f) {
            val extra = ceil(radius) * 2f + ceil(shadowOffset)
            danmaku.paintWidth += extra
            danmaku.paintHeight += extra
        }
    }

    override fun drawDanmaku(
        danmaku: BaseDanmaku,
        canvas: Canvas,
        left: Float,
        top: Float,
        fromWorkerThread: Boolean,
        displayerConfig: AndroidDisplayer.DisplayerConfig
    ) {
        drawingHasStroke.set(displayerConfig.hasStroke(danmaku))
        val pad = if (shadowRadius > 0f) ceil(shadowRadius) else 0f
        try {
            super.drawDanmaku(
                danmaku,
                canvas,
                left + pad,
                top + pad,
                fromWorkerThread,
                displayerConfig
            )
        } finally {
            drawingHasStroke.remove()
        }
    }

    override fun drawStroke(
        danmaku: BaseDanmaku,
        lineText: String?,
        canvas: Canvas,
        left: Float,
        top: Float,
        paint: Paint
    ) {
        val radius = shadowRadius
        val applyShadow = radius > 0f && danmaku.textShadowColor != 0
        if (applyShadow) {
            val color = computeShadowColor(danmaku.textShadowColor, paint.alpha)
            paint.setShadowLayer(radius, shadowOffset, shadowOffset, color)
        }
        try {
            super.drawStroke(danmaku, lineText, canvas, left, top, paint)
        } finally {
            if (applyShadow) {
                paint.clearShadowLayer()
            }
        }
    }

    override fun drawText(
        danmaku: BaseDanmaku,
        lineText: String?,
        canvas: Canvas,
        left: Float,
        top: Float,
        paint: TextPaint,
        fromWorkerThread: Boolean
    ) {
        val radius = shadowRadius
        val applyShadow =
            radius > 0f && drawingHasStroke.get() != true && danmaku.textShadowColor != 0
        if (applyShadow) {
            val color = computeShadowColor(danmaku.textShadowColor, paint.alpha)
            paint.setShadowLayer(radius, shadowOffset, shadowOffset, color)
        }
        try {
            super.drawText(danmaku, lineText, canvas, left, top, paint, fromWorkerThread)
        } finally {
            if (applyShadow) {
                paint.clearShadowLayer()
            }
        }
    }
}
