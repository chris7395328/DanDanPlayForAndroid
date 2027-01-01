package com.xyoye.player.controller.danmu

import android.graphics.Paint
import android.os.Handler
import android.os.Looper
import android.view.Choreographer
import com.kuaishou.akdanmaku.DanmakuConfig
import com.kuaishou.akdanmaku.data.DanmakuItem
import com.kuaishou.akdanmaku.data.DanmakuItemData
import com.kuaishou.akdanmaku.data.ItemState
import com.kuaishou.akdanmaku.ui.DanmakuDisplayer
import com.kuaishou.akdanmaku.ui.DanmakuPlayer
import com.kuaishou.akdanmaku.ui.DanmakuView as AkDanmakuView
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.roundToLong

/**
 * Pure-Kotlin helper for sub-millisecond rolling X interpolation to eliminate 1ms quantization jitter.
 */
internal object RollingPositionInterpolator {
    fun computeRollingX(
        exactNowMs: Double,
        itemPositionMs: Long,
        viewportWidth: Int,
        itemWidth: Float,
        rollingDurationMs: Long
    ): Float {
        if (rollingDurationMs <= 0L) {
            return viewportWidth.toFloat()
        }
        val elapsedMs = exactNowMs - itemPositionMs.toDouble()
        val progress = elapsedMs / rollingDurationMs.toDouble()
        val travel = viewportWidth.toDouble() + itemWidth.toDouble()
        return (viewportWidth.toDouble() - progress * travel).toFloat()
    }
}

/**
 * Enhances AkDanmaku 1.0.3 smoothness on 32-bit/64-bit Android TVs by:
 * 1. Enabling bilinear bitmap filtering (`isFilterBitmap = true`) on `RenderSystem.drawPaint`
 *    to avoid nearest-neighbor pixel snapping on sub-pixel transforms.
 * 2. Installing a sub-millisecond rolling locator proxy on the existing rolling layouter
 *    to eliminate 1ms integer position quantization.
 * 3. Driving `DanmakuEngine` directly from hardware `Choreographer` `frameTimeNanos`
 *    without AkDanmaku's jittery wall-clock `onDraw` step or `drawSemaphore` stalls.
 * 4. Sizing AkDanmaku's bitmap cache pool adaptively for large-heap 32-bit TVs.
 *
 * Internal AkDanmaku classes are resolved via Java reflection (`Class.forName`) because they
 * are marked Kotlin `internal` in library metadata while remaining public at JVM runtime.
 */
class AkDanmakuSmoothnessEnhancer {

    companion object {
        private const val CACHE_POOL_64BIT_BYTES = 48 * 1024 * 1024
        private const val CACHE_POOL_32BIT_LARGE_HEAP_BYTES = 32 * 1024 * 1024
        private const val CACHE_POOL_32BIT_BYTES = 20 * 1024 * 1024
        private const val LARGE_HEAP_THRESHOLD_BYTES = 256L * 1024 * 1024
        private const val DEFAULT_FRAME_NANOS = 16_666_667L
        private const val MAX_FRAME_DELTA_NANOS = 50_000_000L

        fun computeCachePoolBytes(is64Bit: Boolean, maxHeapBytes: Long): Int {
            return when {
                is64Bit -> CACHE_POOL_64BIT_BYTES
                maxHeapBytes >= LARGE_HEAP_THRESHOLD_BYTES -> CACHE_POOL_32BIT_LARGE_HEAP_BYTES
                else -> CACHE_POOL_32BIT_BYTES
            }
        }

        private val engineClass: Class<*>? = findClass("com.kuaishou.akdanmaku.ecs.DanmakuEngine")
        private val renderSystemClass: Class<*>? = findClass("com.kuaishou.akdanmaku.ecs.system.RenderSystem")
        private val layoutSystemClass: Class<*>? = findClass("com.kuaishou.akdanmaku.ecs.system.layout.LayoutSystem")
        private val typedLayouterClass: Class<*>? = findClass("com.kuaishou.akdanmaku.layout.TypedDanmakuLayouter")
        private val baseLayouterClass: Class<*>? = findClass("com.kuaishou.akdanmaku.layout.BaseLayouter")
        private val locatorInterfaceClass: Class<*>? =
            findClass("com.kuaishou.akdanmaku.layout.retainer.DanmakuRetainer\$Locator")
        private val timerClass: Class<*>? = findClass("com.kuaishou.akdanmaku.utils.DanmakuTimer")
        private val drawStateClass: Class<*>? = findClass("com.kuaishou.akdanmaku.data.state.DrawState")

        internal val playerEngineField: Field? = findField(DanmakuPlayer::class.java, "engine")
        internal val playerActionHandlerMethod: Method? = findMethod(DanmakuPlayer::class.java, "getActionHandler")
        internal val playerActionHandlerDelegateField: Field? =
            findField(DanmakuPlayer::class.java, "actionHandler\$delegate")
        internal val playerSetManualStepMethod: Method? = findMethod(
            DanmakuPlayer.Companion::class.java,
            "setManualStep",
            Boolean::class.javaPrimitiveType!!
        )

        internal val engineTimerField: Field? = engineClass?.let { findField(it, "timer") }
        internal val enginePreActMethod: Method? = engineClass?.let { findMethod(it, "preAct\$library_release") }
        internal val engineActMethod: Method? = engineClass?.let { findMethod(it, "act\$library_release") }
        internal val engineGetSystemMethod: Method? =
            engineClass?.let { findMethod(it, "getSystem", Class::class.java) }

        internal val renderDrawPaintField: Field? = renderSystemClass?.let { findField(it, "drawPaint") }
        internal val renderLastGenField: Field? = renderSystemClass?.let { findField(it, "lastRenderGeneration") }

        internal val layoutSystemLayouterField: Field? = layoutSystemClass?.let { findField(it, "layouter") }
        internal val typedLayouterMapField: Field? = typedLayouterClass?.let { findField(it, "layouters") }
        internal val baseLayouterLocatorField: Field? = baseLayouterClass?.let { findField(it, "locator") }

        internal val itemDrawStateMethod: Method? = findMethod(DanmakuItem::class.java, "getDrawState\$library_release")
        internal val itemTimePositionMethod: Method? = findMethod(DanmakuItem::class.java, "getTimePosition")
        internal val drawStateWidthMethod: Method? = drawStateClass?.let { findMethod(it, "getWidth") }
        internal val drawStateSetPosXMethod: Method? =
            drawStateClass?.let { findMethod(it, "setPositionX", Float::class.javaPrimitiveType!!) }
        internal val drawStateSetVisibilityMethod: Method? =
            drawStateClass?.let { findMethod(it, "setVisibility", Boolean::class.javaPrimitiveType!!) }

        internal val timerCurrentNanoTimeField: Field? = timerClass?.let { findField(it, "currentNanoTime") }
        internal val timerDeltaTimeSecondsField: Field? = timerClass?.let { findField(it, "deltaTimeSeconds") }
        internal val timerLastFrameTimeField: Field? = timerClass?.let { findField(it, "lastFrameTime") }
        internal val timerPausedField: Field? = timerClass?.let { findField(it, "paused") }
        internal val timerFactorField: Field? = timerClass?.let { findField(it, "factor") }

        private fun findClass(name: String): Class<*>? {
            return runCatching { Class.forName(name) }.getOrNull()
        }

        private fun findField(clazz: Class<*>, name: String): Field? {
            var current: Class<*>? = clazz
            while (current != null) {
                val target = current
                val field = runCatching {
                    target.getDeclaredField(name).apply { isAccessible = true }
                }.getOrNull()
                if (field != null) {
                    return field
                }
                current = target.superclass
            }
            return null
        }

        private fun findMethod(clazz: Class<*>, name: String, vararg params: Class<*>): Method? {
            var current: Class<*>? = clazz
            while (current != null) {
                val target = current
                val method = runCatching {
                    target.getDeclaredMethod(name, *params).apply { isAccessible = true }
                }.getOrNull()
                if (method != null) {
                    return method
                }
                current = target.superclass
            }
            return null
        }
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private var attachedPlayer: DanmakuPlayer? = null
    private var attachedView: AkDanmakuView? = null
    private var engine: Any? = null
    private var timer: Any? = null
    private var renderSystem: Any? = null
    private var actionHandler: Handler? = null

    private var vsyncEnabled = false
    private var isRunning = false
    private var isFrameCallbackPosted = false
    private var lastVsyncNanos = 0L
    private val pendingDeltaNanos = AtomicLong(0L)
    private val actScheduled = AtomicBoolean(false)
    private var nominalFrameNanos = DEFAULT_FRAME_NANOS

    private val frameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            isFrameCallbackPosted = false
            val player = attachedPlayer
            val currentTimer = timer
            if (!vsyncEnabled || !isRunning || player == null || player.isReleased || currentTimer == null || isTimerPaused(currentTimer)) {
                lastVsyncNanos = 0L
                return
            }

            val deltaNanos = if (lastVsyncNanos == 0L) {
                nominalFrameNanos
            } else {
                (frameTimeNanos - lastVsyncNanos).coerceIn(0L, MAX_FRAME_DELTA_NANOS)
            }
            lastVsyncNanos = frameTimeNanos
            pendingDeltaNanos.addAndGet(deltaNanos)
            scheduleActPass()
            postNextFrameCallback()
        }
    }

    private val actRunnable = Runnable {
        actScheduled.set(false)
        val player = attachedPlayer ?: return@Runnable
        val currentEngine = engine ?: return@Runnable
        val currentTimer = timer ?: return@Runnable
        val targetView = attachedView ?: return@Runnable
        if (player.isReleased) {
            return@Runnable
        }

        val dtNanos = pendingDeltaNanos.getAndSet(0L)
        if (!isTimerPaused(currentTimer) && dtNanos > 0L) {
            val factor = runCatching { timerFactorField?.getFloat(currentTimer) ?: 1f }.getOrDefault(1f)
            val scaledNanos = (dtNanos.toDouble() * factor.toDouble()).roundToLong()
            runCatching {
                val nextNano = timerCurrentNanoTimeField?.getLong(currentTimer)?.plus(scaledNanos)
                if (nextNano != null) {
                    timerCurrentNanoTimeField.setLong(currentTimer, nextNano)
                }
                timerDeltaTimeSecondsField?.setFloat(currentTimer, scaledNanos / 1_000_000_000f)
                timerLastFrameTimeField?.setLong(currentTimer, System.nanoTime())
            }
        }

        runCatching {
            enginePreActMethod?.invoke(currentEngine)
            engineActMethod?.invoke(currentEngine)
        }
        targetView.postInvalidateOnAnimation()
    }

    /**
     * Attaches enhancements to [player] and [view]. Safe to call before [DanmakuPlayer.start].
     * Falls back cleanly to stock AkDanmaku if any required internal field/method is unavailable.
     */
    fun attach(player: DanmakuPlayer, view: AkDanmakuView) {
        onRelease()
        attachedPlayer = player
        attachedView = view

        val refreshRate = view.display?.refreshRate ?: 60f
        nominalFrameNanos = if (refreshRate.isFinite() && refreshRate >= 20f) {
            (1_000_000_000f / refreshRate).roundToLong()
        } else {
            DEFAULT_FRAME_NANOS
        }

        val resolvedEngine = runCatching { playerEngineField?.get(player) }.getOrNull()
        engine = resolvedEngine

        val resolvedTimer = resolvedEngine?.let {
            runCatching { engineTimerField?.get(it) }.getOrNull()
        }
        timer = resolvedTimer

        val resolvedRenderSystem = if (resolvedEngine != null && renderSystemClass != null) {
            runCatching { engineGetSystemMethod?.invoke(resolvedEngine, renderSystemClass) }.getOrNull()
        } else {
            null
        }
        renderSystem = resolvedRenderSystem

        // 1. Enable bilinear bitmap filtering on RenderSystem.drawPaint.
        resolvedRenderSystem?.let { rs ->
            runCatching {
                val paint = renderDrawPaintField?.get(rs) as? Paint
                if (paint != null) {
                    paint.isAntiAlias = true
                    paint.isFilterBitmap = true
                }
            }
        }

        // 2. Replace the rolling locator inside the existing TopRollingLayouter via dynamic Proxy.
        installSubMsRollingLocator(resolvedEngine, resolvedTimer)

        // 3. Resolve ActionHandler and activate hardware VSYNC manual-step driving if all hooks exist.
        val resolvedActionHandler = runCatching {
            (playerActionHandlerMethod?.invoke(player) as? Handler)
                ?: (playerActionHandlerDelegateField?.get(player) as? Lazy<*>)?.value as? Handler
        }.getOrNull()
        actionHandler = resolvedActionHandler

        val canDriveVsync = resolvedEngine != null &&
            resolvedTimer != null &&
            resolvedActionHandler != null &&
            enginePreActMethod != null &&
            engineActMethod != null &&
            timerCurrentNanoTimeField != null &&
            timerDeltaTimeSecondsField != null &&
            timerLastFrameTimeField != null &&
            timerPausedField != null &&
            timerFactorField != null &&
            playerSetManualStepMethod != null

        if (canDriveVsync) {
            val enabled = runCatching {
                playerSetManualStepMethod?.invoke(DanmakuPlayer.Companion, true)
                true
            }.getOrDefault(false)
            vsyncEnabled = enabled
        } else {
            vsyncEnabled = false
            runCatching { playerSetManualStepMethod?.invoke(DanmakuPlayer.Companion, false) }
        }
    }

    private fun installSubMsRollingLocator(resolvedEngine: Any?, resolvedTimer: Any?) {
        if (resolvedEngine == null || resolvedTimer == null) return
        val lsClass = layoutSystemClass ?: return
        val locInterface = locatorInterfaceClass ?: return
        val nanoField = timerCurrentNanoTimeField ?: return
        val getDrawState = itemDrawStateMethod ?: return
        val getTimePos = itemTimePositionMethod ?: return
        val getWidth = drawStateWidthMethod ?: return
        val setPosX = drawStateSetPosXMethod ?: return
        val setVis = drawStateSetVisibilityMethod ?: return
        val mapField = typedLayouterMapField ?: return
        val locField = baseLayouterLocatorField ?: return
        val layouterField = layoutSystemLayouterField ?: return

        runCatching {
            val layoutSystem = engineGetSystemMethod?.invoke(resolvedEngine, lsClass) ?: return
            val rootLayouter = layouterField.get(layoutSystem) ?: return
            val layoutersMap = mapField.get(rootLayouter) as? Map<*, *> ?: return
            val rollingLayouter = layoutersMap[DanmakuItemData.DANMAKU_MODE_ROLLING] ?: return

            val proxyLocator = Proxy.newProxyInstance(
                locInterface.classLoader,
                arrayOf(locInterface)
            ) { _, method, args ->
                if (method.name == "layout" && args != null && args.size == 4) {
                    val item = args[0] as? DanmakuItem
                    val displayer = args[2] as? DanmakuDisplayer
                    val config = args[3] as? DanmakuConfig
                    if (item != null && displayer != null && config != null) {
                        val drawState = getDrawState.invoke(item)
                        if (drawState != null) {
                            if (item.state >= ItemState.Measured) {
                                val exactNowMs = nanoField.getLong(resolvedTimer) / 1_000_000.0
                                val itemTimePos = (getTimePos.invoke(item) as? Long) ?: item.data.position
                                val itemWidth = (getWidth.invoke(drawState) as? Float) ?: 0f
                                val posX = RollingPositionInterpolator.computeRollingX(
                                    exactNowMs = exactNowMs,
                                    itemPositionMs = itemTimePos,
                                    viewportWidth = displayer.width,
                                    itemWidth = itemWidth,
                                    rollingDurationMs = config.rollingDurationMs
                                )
                                setPosX.invoke(drawState, posX)
                                setVis.invoke(drawState, true)
                            } else {
                                setVis.invoke(drawState, false)
                            }
                        }
                    }
                }
                null
            }
            locField.set(rollingLayouter, proxyLocator)
        }
    }

    private fun isTimerPaused(currentTimer: Any): Boolean {
        return runCatching { timerPausedField?.getBoolean(currentTimer) ?: false }.getOrDefault(false)
    }

    fun onStart() {
        if (!vsyncEnabled) return
        val player = attachedPlayer ?: return
        if (player.isReleased) return
        runOnMain {
            if (!vsyncEnabled || attachedPlayer?.isReleased == true) return@runOnMain
            isRunning = true
            lastVsyncNanos = 0L
            pendingDeltaNanos.set(0L)
            postNextFrameCallback()
        }
    }

    fun onPause() {
        if (!vsyncEnabled) return
        runOnMain {
            isRunning = false
            lastVsyncNanos = 0L
            pendingDeltaNanos.set(0L)
            removeFrameCallback()
            requestSingleFrame()
        }
    }

    fun requestSingleFrame() {
        if (!vsyncEnabled) return
        val player = attachedPlayer ?: return
        if (player.isReleased) return
        scheduleActPass()
    }

    fun onRelease() {
        if (vsyncEnabled) {
            runCatching { playerSetManualStepMethod?.invoke(DanmakuPlayer.Companion, false) }
        }
        vsyncEnabled = false
        isRunning = false
        lastVsyncNanos = 0L
        pendingDeltaNanos.set(0L)
        actScheduled.set(false)
        val handler = actionHandler
        runCatching { handler?.removeCallbacks(actRunnable) }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            removeFrameCallback()
        } else {
            mainHandler.post { removeFrameCallback() }
        }
        attachedPlayer = null
        attachedView = null
        engine = null
        timer = null
        renderSystem = null
        actionHandler = null
    }

    /**
     * Returns a monotonically changing frame signature when AkDanmaku renders a new frame,
     * used by [DanmuDebugHudView] to avoid counting unrelated view redraws as danmaku FPS.
     */
    fun getFrameSignature(): Long {
        val rs = renderSystem
        if (rs != null && renderLastGenField != null) {
            val gen = runCatching { renderLastGenField.getInt(rs) }.getOrNull()
            if (gen != null) {
                return gen.toLong()
            }
        }
        val t = timer ?: return 0L
        return runCatching { timerLastFrameTimeField?.getLong(t) ?: 0L }.getOrDefault(0L)
    }

    private fun postNextFrameCallback() {
        if (isFrameCallbackPosted || !isRunning || !vsyncEnabled) return
        isFrameCallbackPosted = true
        Choreographer.getInstance().postFrameCallback(frameCallback)
    }

    private fun removeFrameCallback() {
        if (isFrameCallbackPosted) {
            isFrameCallbackPosted = false
            Choreographer.getInstance().removeFrameCallback(frameCallback)
        }
    }

    private fun scheduleActPass() {
        val handler = actionHandler ?: return
        if (actScheduled.compareAndSet(false, true)) {
            if (!handler.post(actRunnable)) {
                actScheduled.set(false)
            }
        }
    }

    private inline fun runOnMain(crossinline block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post { block() }
        }
    }
}
