package com.xyoye.player.controller.danmu

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Build
import android.os.Process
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
 * Thread-safe AkDanmaku renderer supporting stroke, fast offset drop shadow, bold,
 * line spacing, popup mode scaling, OpenCC SC/TC conversion, bucketed cache sizing,
 * and self-sent underline styling.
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
        val shadowPaint = TextPaint().apply {
            color = Color.BLACK
            style = Paint.Style.FILL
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

    private val maxCacheWidthPx =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && Process.is64Bit()) 3840 else 2048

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

        bundle.shadowPaint.textSize = textSize
        bundle.shadowPaint.typeface = typeface
        bundle.shadowPaint.strokeWidth = strokeWidth

        bundle.selfUnderlinePaint.strokeWidth = (2f * density).coerceAtLeast(2f)
        return strokeWidth
    }

    override fun updatePaint(
        item: DanmakuItem,
        displayer: DanmakuDisplayer,
        config: DanmakuConfig
    ) {
        // draw() configures ThreadLocal PaintBundle once to avoid redundant work during cache-miss fallback.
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
        val shadowOffset = if (shadow.radius > 0f) shadow.offset.coerceAtLeast(1f * density) else 0f
        val shadowExtra = if (shadowOffset > 0f) ceil(shadowOffset) + 2f else 0f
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

        val rawWidth = (textWidth + BASE_PADDING + strokeExtra + shadowExtra).roundToInt().coerceAtLeast(1)
        val rawHeight = (textHeight + BASE_PADDING + strokeExtra + shadowExtra + lineSpacingPx + selfExtra)
            .roundToInt()
            .coerceAtLeast(1)
        val alignedWidth = DanmuStyleHelper.alignCacheDimension(
            rawWidth,
            DanmuStyleHelper.CACHE_WIDTH_BUCKET_PX,
            maxCacheWidthPx
        )
        val alignedHeight = DanmuStyleHelper.alignCacheDimension(
            rawHeight,
            DanmuStyleHelper.CACHE_HEIGHT_BUCKET_PX,
            MAX_CACHE_HEIGHT_PX
        )
        return com.kuaishou.akdanmaku.utils.Size(alignedWidth, alignedHeight)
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
        val x = BASE_PADDING * 0.5f + strokePad
        val y = BASE_PADDING * 0.5f + strokePad + lineSpacingPx * 0.5f - bundle.textPaint.ascent()

        val hasStroke = strokeWidth > 0f
        val hasShadow = shadow.radius > 0f
        val baseShadowColor = bundle.strokePaint.color

        if (hasShadow) {
            val shadowDx = shadow.offset.coerceAtLeast(1f * density)
            val shadowColor = DanmuStyleHelper.computeShadowColor(baseShadowColor, bundle.textPaint.alpha)
            bundle.shadowPaint.color = shadowColor
            bundle.shadowPaint.style = if (hasStroke) Paint.Style.FILL_AND_STROKE else Paint.Style.FILL
            canvas.drawText(text, x + shadowDx, y + shadowDx, bundle.shadowPaint)
        }

        if (hasStroke) {
            canvas.drawText(text, x, y, bundle.strokePaint)
        }

        canvas.drawText(text, x, y, bundle.textPaint)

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
        private const val MAX_CACHE_HEIGHT_PX = 512
        private const val OPAQUE_BLACK = 0xFF000000.toInt()
    }
}
