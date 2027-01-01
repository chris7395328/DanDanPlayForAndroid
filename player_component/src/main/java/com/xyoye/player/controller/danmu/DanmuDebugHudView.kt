package com.xyoye.player.controller.danmu

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.TextPaint
import android.util.AttributeSet
import android.view.View
import android.view.ViewTreeObserver
import java.util.ArrayDeque
import java.util.Locale

data class DanmuDebugSnapshot(
    val loaded: Boolean,
    val visible: Boolean,
    val playing: Boolean,
    val timeSec: Long,
    val cacheHitNum: Int,
    val cacheHitDen: Int,
    val playbackInfo: String?
)

/**
 * Lightweight top-left debug HUD that measures real AkDanmaku frame redraw FPS
 * via [ViewTreeObserver.OnDrawListener] (gated by frame signature so unrelated redraws
 * never inflate FPS) and refreshes playback diagnostics independently of controller progress.
 */
class DanmuDebugHudView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    companion object {
        private const val REFRESH_INTERVAL_MS = 500L
        private const val MAX_FPS_SAMPLES = 120
        private const val FPS_WINDOW_NANOS = 1_500_000_000L
    }

    private val density = resources.displayMetrics.density
    private val marginStartPx = 16f * density
    private val marginTopPx = 18f * density
    private val paddingHPx = 8f * density
    private val paddingVPx = 6f * density
    private val lineGapPx = 3f * density
    private val cornerRadiusPx = 6f * density

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x99000000.toInt()
        style = Paint.Style.FILL
    }
    private val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 12f * resources.displayMetrics.scaledDensity
        setShadowLayer(2f * density, 1f, 1f, Color.BLACK)
    }
    private val bgRect = RectF()

    private val mainHandler = Handler(Looper.getMainLooper())
    private val drawTimestampsNanos = ArrayDeque<Long>(MAX_FPS_SAMPLES)
    private var lastFrameSignature = Long.MIN_VALUE

    private var debugEnabled = false
    private var isDrawListenerAttached = false
    private var isRefreshScheduled = false
    private var cachedLines: List<String> = emptyList()

    private var snapshotProvider: (() -> DanmuDebugSnapshot)? = null
    private var frameSignatureProvider: (() -> Long)? = null
    private var isDanmuActiveProvider: (() -> Boolean)? = null

    private val drawListener = ViewTreeObserver.OnDrawListener {
        if (!debugEnabled) return@OnDrawListener
        if (isDanmuActiveProvider?.invoke() != true) return@OnDrawListener
        val sig = frameSignatureProvider?.invoke() ?: return@OnDrawListener
        if (sig == lastFrameSignature) return@OnDrawListener
        lastFrameSignature = sig
        val nowNanos = SystemClock.elapsedRealtimeNanos()
        drawTimestampsNanos.addLast(nowNanos)
        pruneOldTimestamps(nowNanos)
        while (drawTimestampsNanos.size > MAX_FPS_SAMPLES) {
            drawTimestampsNanos.removeFirst()
        }
    }

    private val refreshRunnable = object : Runnable {
        override fun run() {
            isRefreshScheduled = false
            if (!shouldRunLoop()) {
                return
            }
            updateLines()
            invalidate()
            scheduleNextRefresh()
        }
    }

    init {
        isClickable = false
        isFocusable = false
        visibility = GONE
    }

    fun bindProviders(
        snapshotProvider: () -> DanmuDebugSnapshot,
        frameSignatureProvider: () -> Long,
        isDanmuActiveProvider: () -> Boolean
    ) {
        this.snapshotProvider = snapshotProvider
        this.frameSignatureProvider = frameSignatureProvider
        this.isDanmuActiveProvider = isDanmuActiveProvider
    }

    fun setDebugEnabled(enabled: Boolean) {
        if (debugEnabled == enabled) {
            if (enabled) {
                startLoopIfReady()
            }
            return
        }
        debugEnabled = enabled
        drawTimestampsNanos.clear()
        lastFrameSignature = Long.MIN_VALUE
        if (enabled) {
            visibility = VISIBLE
            updateLines()
            invalidate()
            startLoopIfReady()
        } else {
            stopLoop()
            cachedLines = emptyList()
            visibility = GONE
        }
    }

    fun resetFrameStats() {
        drawTimestampsNanos.clear()
        lastFrameSignature = Long.MIN_VALUE
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (debugEnabled) {
            startLoopIfReady()
        }
    }

    override fun onDetachedFromWindow() {
        stopLoop()
        super.onDetachedFromWindow()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility == VISIBLE && debugEnabled) {
            startLoopIfReady()
        } else {
            stopLoop()
        }
    }

    private fun shouldRunLoop(): Boolean {
        return debugEnabled && isAttachedToWindow && windowVisibility == VISIBLE
    }

    private fun startLoopIfReady() {
        if (!shouldRunLoop()) {
            return
        }
        attachDrawListenerIfNeeded()
        if (!isRefreshScheduled) {
            isRefreshScheduled = true
            mainHandler.post(refreshRunnable)
        }
    }

    private fun stopLoop() {
        detachDrawListenerIfNeeded()
        mainHandler.removeCallbacks(refreshRunnable)
        isRefreshScheduled = false
    }

    private fun scheduleNextRefresh() {
        if (!isRefreshScheduled && shouldRunLoop()) {
            isRefreshScheduled = true
            mainHandler.postDelayed(refreshRunnable, REFRESH_INTERVAL_MS)
        }
    }

    private fun attachDrawListenerIfNeeded() {
        if (isDrawListenerAttached) return
        val vto = viewTreeObserver
        if (vto.isAlive) {
            vto.addOnDrawListener(drawListener)
            isDrawListenerAttached = true
        }
    }

    private fun detachDrawListenerIfNeeded() {
        if (!isDrawListenerAttached) return
        val vto = viewTreeObserver
        if (vto.isAlive) {
            vto.removeOnDrawListener(drawListener)
        }
        isDrawListenerAttached = false
    }

    private fun pruneOldTimestamps(nowNanos: Long) {
        val cutoff = nowNanos - FPS_WINDOW_NANOS
        while (drawTimestampsNanos.isNotEmpty() && drawTimestampsNanos.first() < cutoff) {
            drawTimestampsNanos.removeFirst()
        }
    }

    private fun resolveRefreshRate(): Float {
        val d = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            context.display ?: display
        } else {
            display
        }
        val rate = d?.refreshRate ?: 60f
        return if (rate.isFinite() && rate > 0f) rate else 60f
    }

    private fun updateLines() {
        val nowNanos = SystemClock.elapsedRealtimeNanos()
        pruneOldTimestamps(nowNanos)
        val fps = if (isDanmuActiveProvider?.invoke() == true) {
            DisplayRefreshRateHelper.computeWallClockFps(drawTimestampsNanos)
        } else {
            0f
        }
        val refreshRate = resolveRefreshRate()
        val snapshot = snapshotProvider?.invoke()

        val lines = ArrayList<String>(4)
        if (snapshot != null) {
            val hitText = if (snapshot.cacheHitDen > 0) {
                val pct = (snapshot.cacheHitNum * 100f / snapshot.cacheHitDen).toInt().coerceIn(0, 100)
                "$pct% (${snapshot.cacheHitNum}/${snapshot.cacheHitDen})"
            } else {
                "--"
            }
            val stateText = when {
                !snapshot.loaded -> "未加载"
                !snapshot.visible -> "已隐藏"
                snapshot.playing -> "播放 ${snapshot.timeSec}s"
                else -> "暂停 ${snapshot.timeSec}s"
            }
            lines.add(
                String.format(
                    Locale.getDefault(),
                    "弹幕 FPS: %.1f / %.0fHz | 命中: %s | 状态: %s",
                    fps,
                    refreshRate,
                    hitText,
                    stateText
                )
            )
            snapshot.playbackInfo?.let { info ->
                info.split('\n').forEach { part ->
                    val trimmed = part.trim()
                    if (trimmed.isNotEmpty()) {
                        lines.add(trimmed)
                    }
                }
            }
        } else {
            lines.add(
                String.format(Locale.getDefault(), "弹幕 FPS: %.1f / %.0fHz | 状态: 初始化中", fps, refreshRate)
            )
        }
        cachedLines = lines
    }

    override fun onDraw(canvas: Canvas) {
        if (!debugEnabled || cachedLines.isEmpty()) {
            return
        }
        val fm = textPaint.fontMetrics
        val lineHeight = (fm.descent - fm.ascent) + lineGapPx
        var maxTextWidth = 0f
        for (line in cachedLines) {
            val w = textPaint.measureText(line)
            if (w > maxTextWidth) {
                maxTextWidth = w
            }
        }
        val maxAllowedRight = (width - marginStartPx).coerceAtLeast(marginStartPx + 1f)
        val right = (marginStartPx + maxTextWidth + paddingHPx * 2f).coerceAtMost(maxAllowedRight)
        val totalTextHeight = lineHeight * cachedLines.size - lineGapPx
        val bottom = marginTopPx + totalTextHeight + paddingVPx * 2f
        bgRect.set(marginStartPx, marginTopPx, right, bottom)
        canvas.drawRoundRect(bgRect, cornerRadiusPx, cornerRadiusPx, bgPaint)

        canvas.save()
        canvas.clipRect(bgRect)
        var baseline = marginTopPx + paddingVPx - fm.ascent
        val textX = marginStartPx + paddingHPx
        for (line in cachedLines) {
            canvas.drawText(line, textX, baseline, textPaint)
            baseline += lineHeight
        }
        canvas.restore()
    }
}
