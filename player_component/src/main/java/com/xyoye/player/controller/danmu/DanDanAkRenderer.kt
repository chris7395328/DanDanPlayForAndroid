package com.xyoye.player.controller.danmu

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.text.TextPaint
import android.util.LruCache
import androidx.core.math.MathUtils.clamp
import com.kuaishou.akdanmaku.DanmakuConfig
import com.kuaishou.akdanmaku.data.DanmakuItem
import com.kuaishou.akdanmaku.data.DanmakuItemData
import com.kuaishou.akdanmaku.render.SimpleRenderer
import com.kuaishou.akdanmaku.ui.DanmakuDisplayer
import com.xyoye.data_component.enums.DanmakuLanguage
import com.xyoye.open_cc.OpenCC
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * Thread-safe AkDanmaku renderer supporting stroke, shadow, bold, line spacing,
 * popup mode scaling, OpenCC SC/TC conversion, and self-sent underline styling.
 */
class DanDanAkRenderer : SimpleRenderer() {

    private class PaintBundle {
        val textPaint = TextPaint().apply {
            color = Color.WHITE
            style = Paint.Style.FILL
            isAntiAlias = true
        }
        val strokePaint = TextPaint().apply {
            color = Color.BLACK
            style = Paint.Style.STROKE
            strokeJoin = Paint.Join.ROUND
            strokeCap = Paint.Cap.ROUND
            isAntiAlias = true
        }
        val selfUnderlinePaint = Paint().apply {
            color = Color.GREEN
            style = Paint.Style.STROKE
            isAntiAlias = true
        }
    }

    private val paintBundleLocal = object : ThreadLocal<PaintBundle>() {
        override fun initialValue(): PaintBundle = PaintBundle()
    }

    private val textConvertCache = object : LruCache<String, String>(512) {}

    @Volatile
    var strokePercent: Int = 20

    @Volatile
    var shadowPercent: Int = 0

    @Volatile
    var lineSpacingPercent: Int = 20

    @Volatile
    var isPopupMode: Boolean = false

    @Volatile
    private var language: DanmakuLanguage = DanmakuLanguage.ORIGINAL

    fun setLanguage(newLanguage: DanmakuLanguage) {
        if (language != newLanguage) {
            language = newLanguage
            synchronized(textConvertCache) {
                textConvertCache.evictAll()
            }
        }
    }

    private fun resolveDisplayText(raw: String): String {
        val targetLang = language
        if (targetLang == DanmakuLanguage.ORIGINAL || raw.isEmpty()) {
            return raw
        }
        val cacheKey = "${targetLang.value}:$raw"
        synchronized(textConvertCache) {
            textConvertCache.get(cacheKey)?.let { return it }
        }
        val converted = when (targetLang) {
            DanmakuLanguage.SC -> OpenCC.convertSC(raw)
            DanmakuLanguage.TC -> OpenCC.convertTC(raw)
            else -> raw
        }
        synchronized(textConvertCache) {
            textConvertCache.put(cacheKey, converted)
        }
        return converted
    }

    private fun configurePaints(
        bundle: PaintBundle,
        item: DanmakuItem,
        displayer: DanmakuDisplayer,
        config: DanmakuConfig
    ): Float {
        val data = item.data
        val density = displayer.density.coerceAtLeast(1f)
        val baseTextSize = clamp(data.textSize.toFloat(), 12f, 36f) * density * BASE_SIZE_FACTOR
        val textSize = baseTextSize * config.textSizeScale
        val typeface = if (config.bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT

        val textColor = data.textColor or OPAQUE_BLACK
        val darkText = isDarkColor(textColor)
        val outlineColor = if (darkText) Color.WHITE else Color.BLACK

        bundle.textPaint.color = textColor
        bundle.textPaint.textSize = textSize
        bundle.textPaint.typeface = typeface

        val strokeWidth = DanmuStyleHelper.computeStrokeWidthPx(strokePercent, density, isPopupMode)
        bundle.strokePaint.color = outlineColor
        bundle.strokePaint.textSize = textSize
        bundle.strokePaint.typeface = typeface
        bundle.strokePaint.strokeWidth = strokeWidth

        bundle.selfUnderlinePaint.strokeWidth = (2f * density).coerceAtLeast(2f)
        return strokeWidth
    }

    override fun updatePaint(
        item: DanmakuItem,
        displayer: DanmakuDisplayer,
        config: DanmakuConfig
    ) {
        val bundle = paintBundleLocal.get() ?: return
        configurePaints(bundle, item, displayer, config)
    }

    override fun measure(
        item: DanmakuItem,
        displayer: DanmakuDisplayer,
        config: DanmakuConfig
    ): com.kuaishou.akdanmaku.utils.Size {
        val bundle = paintBundleLocal.get() ?: PaintBundle()
        val strokeWidth = configurePaints(bundle, item, displayer, config)
        val text = resolveDisplayText(item.data.content)
        val density = displayer.density.coerceAtLeast(1f)

        val shadow = DanmuStyleHelper.computeShadowParams(shadowPercent, isPopupMode)
        val shadowExtra = if (shadow.radius > 0f) ceil(shadow.radius) * 2f + ceil(shadow.offset) else 0f
        val strokeExtra = if (strokeWidth > 0f) ceil(strokeWidth) * 2f else 0f
        val lineSpacingPx = DanmuStyleHelper.computeLineSpacingPx(lineSpacingPercent, density, isPopupMode)

        val textWidth = bundle.textPaint.measureText(text)
        val fontMetrics = bundle.textPaint.fontMetrics
        val textHeight = fontMetrics.descent - fontMetrics.ascent + fontMetrics.leading
        val selfExtra = if (item.data.danmakuStyle == DanmakuItemData.DANMAKU_STYLE_SELF_SEND) {
            (4f * density).roundToInt()
        } else {
            0
        }

        val width = (textWidth + BASE_PADDING + strokeExtra + shadowExtra).roundToInt().coerceAtLeast(1)
        val height = (textHeight + BASE_PADDING + strokeExtra + shadowExtra + lineSpacingPx + selfExtra)
            .roundToInt()
            .coerceAtLeast(1)
        return com.kuaishou.akdanmaku.utils.Size(width, height)
    }

    override fun draw(
        item: DanmakuItem,
        canvas: Canvas,
        displayer: DanmakuDisplayer,
        config: DanmakuConfig
    ) {
        val bundle = paintBundleLocal.get() ?: PaintBundle()
        val strokeWidth = configurePaints(bundle, item, displayer, config)
        val text = resolveDisplayText(item.data.content)
        val density = displayer.density.coerceAtLeast(1f)
        val shadow = DanmuStyleHelper.computeShadowParams(shadowPercent, isPopupMode)
        val lineSpacingPx = DanmuStyleHelper.computeLineSpacingPx(lineSpacingPercent, density, isPopupMode)

        val strokePad = if (strokeWidth > 0f) ceil(strokeWidth) else 0f
        val shadowPad = if (shadow.radius > 0f) ceil(shadow.radius) else 0f
        val x = BASE_PADDING * 0.5f + strokePad + shadowPad
        val y = BASE_PADDING * 0.5f + strokePad + shadowPad + lineSpacingPx * 0.5f - bundle.textPaint.ascent()

        val hasStroke = strokeWidth > 0f
        val hasShadow = shadow.radius > 0f
        val baseShadowColor = bundle.strokePaint.color

        if (hasStroke) {
            if (hasShadow) {
                val shadowColor = DanmuStyleHelper.computeShadowColor(baseShadowColor, bundle.strokePaint.alpha)
                bundle.strokePaint.setShadowLayer(shadow.radius, shadow.offset, shadow.offset, shadowColor)
            }
            try {
                canvas.drawText(text, x, y, bundle.strokePaint)
            } finally {
                if (hasShadow) {
                    bundle.strokePaint.clearShadowLayer()
                }
            }
        }

        val applyShadowOnFill = hasShadow && !hasStroke
        if (applyShadowOnFill) {
            val shadowColor = DanmuStyleHelper.computeShadowColor(baseShadowColor, bundle.textPaint.alpha)
            bundle.textPaint.setShadowLayer(shadow.radius, shadow.offset, shadow.offset, shadowColor)
        }
        try {
            canvas.drawText(text, x, y, bundle.textPaint)
        } finally {
            if (applyShadowOnFill) {
                bundle.textPaint.clearShadowLayer()
            }
        }

        if (item.data.danmakuStyle == DanmakuItemData.DANMAKU_STYLE_SELF_SEND) {
            val textWidth = bundle.textPaint.measureText(text)
            val underlineY = y + bundle.textPaint.descent() + 2f * density
            canvas.drawLine(x, underlineY, x + textWidth, underlineY, bundle.selfUnderlinePaint)
        }
    }

    private fun isDarkColor(color: Int): Boolean {
        val r = (color shr 16) and 0xFF
        val g = (color shr 8) and 0xFF
        val b = color and 0xFF
        val luminance = (r * 299 + g * 587 + b * 114) / 1000
        return luminance < 45
    }

    companion object {
        private const val BASE_SIZE_FACTOR = 0.72f
        private const val BASE_PADDING = 6f
        private const val OPAQUE_BLACK = 0xFF000000.toInt()
    }
}
