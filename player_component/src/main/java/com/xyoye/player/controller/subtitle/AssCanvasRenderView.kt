package com.xyoye.player.controller.subtitle

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import io.github.peerless2012.ass.AssRender
import io.github.peerless2012.ass.AssTex
import io.github.peerless2012.ass.AssTexType
import io.github.peerless2012.ass.media.AssHandler
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

internal data class AssPixelBounds(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int
) {
    val width: Int
        get() = (right - left).coerceAtLeast(0)

    val height: Int
        get() = (bottom - top).coerceAtLeast(0)

    val area: Long
        get() = width.toLong() * height.toLong()
}

internal data class AssTexRect(
    val x: Int,
    val y: Int,
    val w: Int,
    val h: Int
)

/**
 * Pure-Kotlin geometry and color helpers for [AssCanvasRenderView].
 */
internal object AssFrameBoundsCalculator {
    const val COMPOSITE_MIN_IMAGES = 16
    const val MAX_COMPOSITE_PIXELS = 2_500_000L

    fun computeClippedBounds(
        rects: List<AssTexRect>,
        frameWidth: Int,
        frameHeight: Int
    ): AssPixelBounds? {
        if (rects.isEmpty() || frameWidth <= 0 || frameHeight <= 0) {
            return null
        }
        var minX = Int.MAX_VALUE
        var minY = Int.MAX_VALUE
        var maxX = Int.MIN_VALUE
        var maxY = Int.MIN_VALUE
        var hasValidRect = false
        for (rect in rects) {
            if (rect.w <= 0 || rect.h <= 0) {
                continue
            }
            val right = rect.x.toLong() + rect.w.toLong()
            val bottom = rect.y.toLong() + rect.h.toLong()
            if (right <= 0L || bottom <= 0L || rect.x >= frameWidth || rect.y >= frameHeight) {
                continue
            }
            val clippedLeft = rect.x.coerceAtLeast(0)
            val clippedTop = rect.y.coerceAtLeast(0)
            val clippedRight = right.coerceAtMost(frameWidth.toLong()).toInt()
            val clippedBottom = bottom.coerceAtMost(frameHeight.toLong()).toInt()
            if (clippedRight <= clippedLeft || clippedBottom <= clippedTop) {
                continue
            }
            if (clippedLeft < minX) minX = clippedLeft
            if (clippedTop < minY) minY = clippedTop
            if (clippedRight > maxX) maxX = clippedRight
            if (clippedBottom > maxY) maxY = clippedBottom
            hasValidRect = true
        }
        if (!hasValidRect || maxX <= minX || maxY <= minY) {
            return null
        }
        return AssPixelBounds(left = minX, top = minY, right = maxX, bottom = maxY)
    }

    fun shouldComposite(imageCount: Int, bounds: AssPixelBounds?): Boolean {
        return imageCount >= COMPOSITE_MIN_IMAGES &&
            bounds != null &&
            bounds.width > 0 &&
            bounds.height > 0 &&
            bounds.area <= MAX_COMPOSITE_PIXELS
    }

    /**
     * Converts libass RRGGBBAA (where alpha is inverted transparency) to Android AARRGGBB.
     */
    fun assColorToArgb(assColor: Int): Int {
        val r = (assColor ushr 24) and 0xFF
        val g = (assColor ushr 16) and 0xFF
        val b = (assColor ushr 8) and 0xFF
        val a = (255 - (assColor and 0xFF)) and 0xFF
        return (a shl 24) or (r shl 16) or (g shl 8) or b
    }
}

/**
 * Custom libass canvas renderer replacing ass-media's AssSubtitleCanvasView.
 *
 * Key improvements:
 * - Renders at 1:1 native display resolution (with AssHandlerConfig.maxRenderPixels = 0).
 * - Uses anti-aliased bilinear filtering and a reusable RectF to avoid jaggies and GC churn.
 * - Coalesces timestamps on a dedicated worker thread, bypassing AssHandler's videoFramePeriod=3.
 * - Composites heavy multi-glyph frames (karaoke/furigana) into a single offscreen ARGB_8888
 *   bitmap off the UI thread and recycles transient ALPHA_8 bitmaps immediately after compositing.
 */
@UnstableApi
internal class AssCanvasRenderView(
    context: Context,
    private val assHandler: AssHandler
) : View(context) {

    private sealed class RenderedLayer {
        class Composite(
            val bitmap: Bitmap,
            val offsetX: Int,
            val offsetY: Int,
            val renderW: Int,
            val renderH: Int
        ) : RenderedLayer()

        class Direct(
            val images: Array<AssTex>,
            val renderW: Int,
            val renderH: Int
        ) : RenderedLayer()
    }

    private val drawPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val directBitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val compositePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val dstRect = RectF()

    private val queueLock = Any()
    private var isScheduled = false
    private var hasPending = false
    private var pendingTimeUs = C.TIME_UNSET
    private var pendingForce = false
    private var lastSubmittedTimeUs = C.TIME_UNSET

    private val frameGeneration = AtomicInteger(0)

    @Volatile
    private var isReleased = false

    @Volatile
    private var renderWidth = 0

    @Volatile
    private var renderHeight = 0

    @Volatile
    private var currentLayer: RenderedLayer? = null

    private val executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "ExoAssCanvasRender").apply {
            isDaemon = true
        }
    }

    private val renderDrainRunnable = Runnable {
        drainRenderQueue()
    }

    init {
        setWillNotDraw(false)
    }

    fun requestRender(mediaTimeUs: Long, force: Boolean = false) {
        if (isReleased) {
            return
        }
        val shouldSubmit = synchronized(queueLock) {
            if (isReleased) {
                return@synchronized false
            }
            pendingTimeUs = mediaTimeUs
            pendingForce = pendingForce || force
            lastSubmittedTimeUs = mediaTimeUs
            hasPending = true
            if (!isScheduled) {
                isScheduled = true
                true
            } else {
                false
            }
        }
        if (shouldSubmit) {
            val submitted = runCatching {
                executor.execute(renderDrainRunnable)
            }.isSuccess
            if (!submitted) {
                synchronized(queueLock) {
                    isScheduled = false
                }
            }
        }
    }

    fun forceRenderCurrent() {
        val timeUs = synchronized(queueLock) {
            if (lastSubmittedTimeUs == C.TIME_UNSET) {
                return
            }
            lastSubmittedTimeUs
        }
        requestRender(timeUs, force = true)
    }

    fun clearFrame() {
        frameGeneration.incrementAndGet()
        synchronized(queueLock) {
            pendingForce = true
        }
        post {
            if (!isReleased) {
                currentLayer = null
                invalidate()
            }
        }
    }

    fun getRenderSize(): Pair<Int, Int> = renderWidth to renderHeight

    private fun drainRenderQueue() {
        while (!isReleased) {
            val timeUs: Long
            val force: Boolean
            synchronized(queueLock) {
                if (!hasPending || isReleased) {
                    isScheduled = false
                    return
                }
                timeUs = pendingTimeUs
                force = pendingForce
                hasPending = false
                pendingForce = false
            }
            renderSingleFrame(timeUs, force)
        }
        synchronized(queueLock) {
            isScheduled = false
        }
    }

    private fun renderSingleFrame(timeUs: Long, force: Boolean) {
        val render = assHandler.render ?: return
        val rw = renderWidth
        val rh = renderHeight
        if (rw <= 0 || rh <= 0) {
            return
        }
        val generation = frameGeneration.get()
        val frame = runCatching {
            render.renderFrame(timeUs / 1000L, AssTexType.BITMAP_ALPHA)
        }.getOrNull()

        if (frame == null) {
            if (currentLayer != null) {
                deliverLayer(generation, null)
            }
            return
        }
        if (frame.changed == 0 && !force) {
            return
        }
        val images = frame.images
        if (images.isNullOrEmpty()) {
            deliverLayer(generation, null)
            return
        }

        val rects = ArrayList<AssTexRect>(images.size)
        for (tex in images) {
            val bmp = tex.bitmap
            val w = bmp?.width ?: tex.w
            val h = bmp?.height ?: tex.h
            rects.add(AssTexRect(tex.x, tex.y, w, h))
        }
        val bounds = AssFrameBoundsCalculator.computeClippedBounds(rects, rw, rh)

        val layer: RenderedLayer = if (AssFrameBoundsCalculator.shouldComposite(images.size, bounds)) {
            buildCompositeLayer(images, bounds!!, rw, rh) ?: buildDirectLayer(images, rw, rh)
        } else {
            buildDirectLayer(images, rw, rh)
        }
        deliverLayer(generation, layer)
    }

    private fun buildCompositeLayer(
        images: Array<AssTex>,
        bounds: AssPixelBounds,
        rw: Int,
        rh: Int
    ): RenderedLayer.Composite? {
        val composite = try {
            Bitmap.createBitmap(bounds.width, bounds.height, Bitmap.Config.ARGB_8888)
        } catch (_: Throwable) {
            return null
        }
        val canvas = Canvas(composite)
        val offsetX = bounds.left.toFloat()
        val offsetY = bounds.top.toFloat()
        val drawn = try {
            for (tex in images) {
                val bmp = tex.bitmap ?: continue
                if (bmp.isRecycled) continue
                compositePaint.color = AssFrameBoundsCalculator.assColorToArgb(tex.color)
                canvas.drawBitmap(bmp, tex.x - offsetX, tex.y - offsetY, compositePaint)
            }
            true
        } catch (_: Throwable) {
            runCatching { composite.recycle() }
            false
        }
        if (!drawn) {
            return null
        }
        // Safe to recycle transient ALPHA_8 bitmaps here because they were already composited
        // onto our offscreen bitmap and are never passed to HWUI RenderThread.
        for (tex in images) {
            val bmp = tex.bitmap ?: continue
            if (!bmp.isRecycled) {
                runCatching { bmp.recycle() }
            }
        }
        composite.prepareToDraw()
        return RenderedLayer.Composite(composite, bounds.left, bounds.top, rw, rh)
    }

    private fun buildDirectLayer(
        images: Array<AssTex>,
        rw: Int,
        rh: Int
    ): RenderedLayer.Direct {
        for (tex in images) {
            val bmp = tex.bitmap ?: continue
            if (!bmp.isRecycled) {
                bmp.prepareToDraw()
            }
        }
        return RenderedLayer.Direct(images, rw, rh)
    }

    private fun deliverLayer(generation: Int, layer: RenderedLayer?) {
        if (isReleased || generation != frameGeneration.get()) {
            return
        }
        post {
            if (isAttachedToWindow && !isReleased && generation == frameGeneration.get()) {
                currentLayer = layer
                invalidate()
            }
        }
    }

    private fun applyRenderSize(render: AssRender?, viewWidth: Int, viewHeight: Int) {
        if (viewWidth <= 0 || viewHeight <= 0) {
            return
        }
        val size = assHandler.computeRenderSize(viewWidth, viewHeight)
        renderWidth = size.width
        renderHeight = size.height
        render?.setFrameSize(size.width, size.height)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w > 0 && h > 0) {
            applyRenderSize(assHandler.render, w, h)
            forceRenderCurrent()
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (width > 0 && height > 0) {
            applyRenderSize(assHandler.render, width, height)
        }
        assHandler.renderCallback = { render ->
            if (render != null) {
                if (renderWidth > 0 && renderHeight > 0) {
                    render.setFrameSize(renderWidth, renderHeight)
                } else if (width > 0 && height > 0) {
                    applyRenderSize(render, width, height)
                }
                forceRenderCurrent()
            } else {
                clearFrame()
            }
        }
    }

    override fun onDetachedFromWindow() {
        isReleased = true
        assHandler.renderCallback = null
        synchronized(queueLock) {
            hasPending = false
            isScheduled = false
        }
        executor.shutdownNow()
        currentLayer = null
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val layer = currentLayer ?: return
        val viewW = width
        val viewH = height
        if (viewW <= 0 || viewH <= 0) {
            return
        }
        when (layer) {
            is RenderedLayer.Composite -> {
                val bmp = layer.bitmap
                if (bmp.isRecycled) return
                if (layer.renderW == viewW && layer.renderH == viewH) {
                    canvas.drawBitmap(bmp, layer.offsetX.toFloat(), layer.offsetY.toFloat(), drawPaint)
                } else if (layer.renderW > 0 && layer.renderH > 0) {
                    val scaleX = viewW.toFloat() / layer.renderW.toFloat()
                    val scaleY = viewH.toFloat() / layer.renderH.toFloat()
                    dstRect.set(
                        layer.offsetX * scaleX,
                        layer.offsetY * scaleY,
                        (layer.offsetX + bmp.width) * scaleX,
                        (layer.offsetY + bmp.height) * scaleY
                    )
                    canvas.drawBitmap(bmp, null, dstRect, drawPaint)
                }
            }

            is RenderedLayer.Direct -> {
                val isOneToOne = layer.renderW == viewW && layer.renderH == viewH
                val scaleX = if (!isOneToOne && layer.renderW > 0) viewW.toFloat() / layer.renderW.toFloat() else 1f
                val scaleY = if (!isOneToOne && layer.renderH > 0) viewH.toFloat() / layer.renderH.toFloat() else 1f
                for (tex in layer.images) {
                    val bmp = tex.bitmap ?: continue
                    if (bmp.isRecycled) continue
                    directBitmapPaint.color = AssFrameBoundsCalculator.assColorToArgb(tex.color)
                    if (isOneToOne) {
                        canvas.drawBitmap(bmp, tex.x.toFloat(), tex.y.toFloat(), directBitmapPaint)
                    } else {
                        dstRect.set(
                            tex.x * scaleX,
                            tex.y * scaleY,
                            (tex.x + bmp.width) * scaleX,
                            (tex.y + bmp.height) * scaleY
                        )
                        canvas.drawBitmap(bmp, null, dstRect, directBitmapPaint)
                    }
                }
            }
        }
    }
}
