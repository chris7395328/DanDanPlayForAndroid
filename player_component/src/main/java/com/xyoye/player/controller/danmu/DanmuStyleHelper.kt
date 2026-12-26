package com.xyoye.player.controller.danmu

import kotlin.math.ceil
import kotlin.math.min

data class DanmuShadowParams(
    val radius: Float,
    val offset: Float
)

/**
 * Pure-Kotlin style math helpers for AkDanmaku rendering and layout.
 */
object DanmuStyleHelper {

    private const val MAX_SHADOW_RADIUS = 12f
    private const val SHADOW_OFFSET_RATIO = 0.35f
    private const val SHADOW_ALPHA_RATIO = 0.85f

    private const val MIN_TEXT_SIZE_SCALE = 0.4f
    private const val TEXT_SIZE_SCALE_RANGE = 1.8f

    private const val MAX_STROKE_DP = 8f
    private const val MAX_LINE_SPACING_DP = 24f

    const val MIN_AREA_PERCENT = 25
    const val MAX_AREA_PERCENT = 100
    private const val MIN_SCREEN_PART = 0.10f
    private const val MAX_TOP_MARGIN_RATIO = 0.25f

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

    fun computeTextSizeScale(sizePercent: Int, isPopup: Boolean): Float {
        val clamped = sizePercent.coerceIn(0, 100)
        val scale = MIN_TEXT_SIZE_SCALE + (clamped / 100f) * TEXT_SIZE_SCALE_RANGE
        return if (isPopup) scale * 0.5f else scale
    }

    fun computeStrokeWidthPx(strokePercent: Int, density: Float, isPopup: Boolean): Float {
        val clamped = strokePercent.coerceIn(0, 100)
        if (clamped == 0) {
            return 0f
        }
        val safeDensity = if (density.isFinite() && density > 0f) density else 1f
        val width = (clamped / 100f) * MAX_STROKE_DP * safeDensity
        return if (isPopup) width * 0.5f else width
    }

    fun computeLineSpacingPx(lineSpacingPercent: Int, density: Float, isPopup: Boolean): Int {
        val clamped = lineSpacingPercent.coerceIn(0, 100)
        if (clamped == 0) {
            return 0
        }
        val safeDensity = if (density.isFinite() && density > 0f) density else 1f
        val spacing = (clamped / 100f) * MAX_LINE_SPACING_DP * safeDensity
        val scaled = if (isPopup) spacing * 0.5f else spacing
        return ceil(scaled).toInt()
    }

    fun computeScreenPart(areaPercent: Int): Float {
        val clamped = areaPercent.coerceIn(10, MAX_AREA_PERCENT)
        return (clamped / 100f).coerceIn(MIN_SCREEN_PART, 1.0f)
    }

    fun computeEffectiveScreenPart(
        areaPercent: Int,
        maxScrollLine: Int,
        estimatedLineHeightPx: Float,
        containerHeightPx: Int
    ): Float {
        val areaPart = computeScreenPart(areaPercent)
        if (maxScrollLine <= 0 || containerHeightPx <= 0 || !estimatedLineHeightPx.isFinite() || estimatedLineHeightPx <= 0f) {
            return areaPart
        }
        val linePart = ((maxScrollLine * estimatedLineHeightPx) / containerHeightPx).coerceIn(0.05f, 1.0f)
        return min(areaPart, linePart)
    }

    const val CACHE_WIDTH_BUCKET_PX = 32
    const val CACHE_HEIGHT_BUCKET_PX = 4

    fun computeTopMarginPx(topMarginPercent: Int, containerHeightPx: Int): Int {
        val clamped = topMarginPercent.coerceIn(0, 100)
        if (clamped == 0 || containerHeightPx <= 0) {
            return 0
        }
        return ((clamped / 100f) * (containerHeightPx * MAX_TOP_MARGIN_RATIO)).toInt()
    }

    /**
     * Rounds cache dimensions up to discrete bucket multiples so AkDanmaku's DrawingCachePool
     * (which requires cache.size - request.size < 5) achieves high bitmap reuse across danmaku items.
     */
    fun alignCacheDimension(rawPx: Int, bucketPx: Int, maxPx: Int): Int {
        val safeBucket = bucketPx.coerceAtLeast(1)
        val safeMax = maxPx.coerceAtLeast(safeBucket)
        val clamped = rawPx.coerceIn(1, safeMax)
        val rounded = ((clamped + safeBucket - 1) / safeBucket) * safeBucket
        if (rounded <= safeMax) {
            return rounded
        }
        return (safeMax / safeBucket) * safeBucket
    }
}
