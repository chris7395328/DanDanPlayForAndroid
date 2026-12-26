package com.xyoye.player.controller.danmu

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Point
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Process
import android.util.AttributeSet
import android.view.WindowManager
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LiveData
import com.xyoye.common_component.config.DanmuConfig
import com.xyoye.common_component.weight.ToastCenter
import com.xyoye.danmaku.BiliDanmakuLoader
import com.xyoye.danmaku.BiliDanmakuParser
import com.xyoye.danmaku.filter.KeywordFilter
import com.xyoye.danmaku.filter.LanguageConverter
import com.xyoye.danmaku.filter.RegexFilter
import com.xyoye.data_component.bean.SendDanmuBean
import com.xyoye.data_component.bean.VideoTrackBean
import com.xyoye.data_component.entity.DanmuBlockEntity
import com.xyoye.data_component.enums.DanmakuLanguage
import com.xyoye.data_component.enums.PlayState
import com.xyoye.player.controller.video.InterControllerView
import com.xyoye.player.info.PlayerInitializer
import com.xyoye.player.wrapper.ControlWrapper
import master.flame.danmaku.controller.DrawHandler
import master.flame.danmaku.controller.DrawHelper
import master.flame.danmaku.controller.IDanmakuView
import master.flame.danmaku.danmaku.model.AbsDanmakuSync
import master.flame.danmaku.danmaku.model.BaseDanmaku
import master.flame.danmaku.danmaku.model.DanmakuTimer
import master.flame.danmaku.danmaku.model.IDisplayer.DANMAKU_STYLE_STROKEN
import master.flame.danmaku.danmaku.model.android.CachingPolicy
import master.flame.danmaku.danmaku.model.android.DanmakuContext
import master.flame.danmaku.ui.widget.DanmakuView
import java.io.File
import java.util.ArrayDeque
import java.util.Locale
import kotlin.math.abs


/**
 * Created by xyoye on 2020/11/17.
 */

class DanmuView(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : DanmakuView(context, attrs, defStyleAttr), InterControllerView {
    companion object {
        private const val DANMU_MAX_TEXT_SIZE = 2f
        private const val DANMU_MAX_TEXT_ALPHA = 1f
        private const val DANMU_MAX_TEXT_STOKE = 20f
        private const val MAX_FPS_SAMPLES = 60

        private const val INVALID_VALUE = -1L

        private val sInitRenderingConfigsMethod by lazy {
            runCatching {
                DrawHandler::class.java.getDeclaredMethod("initRenderingConfigs").apply {
                    isAccessible = true
                }
            }.getOrNull()
        }
    }

    private lateinit var mControlWrapper: ControlWrapper

    private val mDanmakuContext = DanmakuContext.create()
    private val mDanmakuLoader = BiliDanmakuLoader.instance()
    private val mKeywordFilter = KeywordFilter()
    private val mRegexFilter = RegexFilter()
    private val mLanguageConverter = LanguageConverter()
    private val mCacheStuffer = ShadowTextCacheStuffer()

    private val mDanmakuSync = object : AbsDanmakuSync() {
        override fun getUptimeMillis(): Long {
            return if (this@DanmuView::mControlWrapper.isInitialized) {
                DanmuSyncHelper.resolveTargetTimeMs(
                    mControlWrapper.getCurrentPosition(),
                    PlayerInitializer.Danmu.offsetPosition
                )
            } else {
                currentTime
            }
        }

        override fun getSyncState(): Int {
            return if (
                this@DanmuView::mControlWrapper.isInitialized &&
                mDanmuLoaded &&
                mControlWrapper.isPlaying()
            ) {
                SYNC_STATE_PLAYING
            } else {
                SYNC_STATE_HALT
            }
        }

        override fun getThresholdTimeMills(): Long = DanmuSyncHelper.SYNC_THRESHOLD_MS

        override fun isSyncPlayingState(): Boolean = false
    }

    private var mSeekPosition = INVALID_VALUE

    // 当前是否处于悬浮窗模式
    private var mIsPopupMode = false

    // 当前已添加的弹幕轨道，不一定被成功加载或选中
    private var mAddedTrack: VideoTrackBean? = null

    // 当前弹幕轨道是否被选中
    private var mTrackSelected = false

    // 弹幕是否加载完成
    private var mDanmuLoaded = false

    // 当前实际视频播放倍速
    private var mPlaybackSpeed = 1f

    // 真实墙钟 FPS 调试叠加（必须在 init 块前初始化）
    private var mShowRealFps = false
    private val mRealDrawTimesNanos = ArrayDeque<Long>(MAX_FPS_SAMPLES)

    // 显示器刷新率变化监听
    private var mLastRefreshRate = 0f
    private var mDisplayListenerRegistered = false
    private val mDisplayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) = Unit

        override fun onDisplayRemoved(displayId: Int) = Unit

        override fun onDisplayChanged(displayId: Int) {
            val viewDisplayId = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR1) {
                display?.displayId
            } else {
                null
            }
            if (viewDisplayId != null && displayId != viewDisplayId) {
                return
            }
            val newRate = getCurrentDisplayRefreshRate()
            if (newRate <= 0f || abs(newRate - mLastRefreshRate) < 1f) {
                return
            }
            mLastRefreshRate = newRate
            refreshRenderingConfigs()
        }
    }

    init {
        setDrawingThreadType(IDanmakuView.THREAD_TYPE_HIGH_PRIORITY)
        showFPS(DanmuConfig.isDanmuDebug())

        initDanmuContext()

        setCallback(object : DrawHandler.Callback {
            override fun drawingFinished() {

            }

            override fun danmakuShown(danmaku: BaseDanmaku?) {

            }

            override fun prepared() {
                post {
                    mDanmuLoaded = true
                    if (this@DanmuView::mControlWrapper.isInitialized) {
                        setSpeed(mControlWrapper.getSpeed())
                        if (mControlWrapper.isPlaying()) {
                            val position = if (mSeekPosition == INVALID_VALUE) {
                                DanmuSyncHelper.resolveTargetTimeMs(
                                    mControlWrapper.getCurrentPosition(),
                                    PlayerInitializer.Danmu.offsetPosition
                                )
                            } else {
                                mSeekPosition
                            }
                            seekTo(position)
                            mSeekPosition = INVALID_VALUE
                        }
                    }
                }
            }

            override fun updateTimer(timer: DanmakuTimer?) {

            }
        })
    }

    override fun attach(controlWrapper: ControlWrapper) {
        mControlWrapper = controlWrapper
    }

    override fun onVisibilityChanged(isVisible: Boolean) {

    }

    override fun onPlayStateChanged(playState: PlayState) {
        when (playState) {
            PlayState.STATE_IDLE -> {
                release()
            }

            PlayState.STATE_PLAYING -> {
                if (isPrepared) {
                    resume()
                }
            }

            PlayState.STATE_BUFFERING_PAUSED -> {
                if (isPrepared) {
                    pause()
                }
            }

            PlayState.STATE_BUFFERING_PLAYING -> {
                if (isPrepared && mControlWrapper.isPlaying()) {
                    resume()
                }
            }

            PlayState.STATE_COMPLETED,
            PlayState.STATE_ERROR,
            PlayState.STATE_PAUSED -> {
                if (isPrepared) {
                    pause()
                }
            }

            else -> {
            }
        }
    }

    override fun onProgressChanged(duration: Long, position: Long) {

    }

    override fun onLockStateChanged(isLocked: Boolean) {

    }

    override fun onVideoSizeChanged(videoSize: Point) {

    }

    override fun onPopupModeChanged(isPopup: Boolean) {
        // 悬浮窗状态下，将弹幕文字大小、阴影与描边缩小为原来的50%
        mIsPopupMode = isPopup
        updateDanmuSize()
        updateDanmuShadow()
    }

    override fun resume() {
        if (mSeekPosition != INVALID_VALUE) {
            seekTo(mSeekPosition)
            mSeekPosition = INVALID_VALUE
        }
        super.resume()
    }

    override fun release() {
        // CustomClock is a process-wide singleton inside DanmakuFlameMaster.
        mPlaybackSpeed = 1f
        mDanmakuContext.setSpeed(1f)
        updateDanmuSpeed()
        mRealDrawTimesNanos.clear()
        mAddedTrack = null
        mDanmuLoaded = false
        hide()
        clear()
        clearDanmakusOnScreen()
        super.release()
    }

    fun seekTo(timeMs: Long, isPlaying: Boolean) {
        val target = DanmuSyncHelper.resolveTargetTimeMs(
            timeMs,
            PlayerInitializer.Danmu.offsetPosition
        )
        if (isPlaying && mDanmuLoaded) {
            seekTo(target)
        } else {
            mSeekPosition = target
        }
    }

    fun addTrack(track: VideoTrackBean): Boolean {
        val danmu = track.type.getDanmu(track.trackResource)
            ?: return false

        val danmuFile = File(danmu.danmuPath)
        if (danmuFile.exists().not())
            return false

        // 释放上一次加载的弹幕
        release()

        // 获取弹幕文件
        mDanmakuLoader.load(danmu.danmuPath)
        val dataSource = mDanmakuLoader.dataSource
        if (dataSource == null) {
            ToastCenter.showOriginalToast("弹幕加载失败")
            return false
        }

        mAddedTrack = track
        mDanmuLoaded = false
        val danmuParser = BiliDanmakuParser().apply {
            load(dataSource)
        }
        prepare(danmuParser, mDanmakuContext)
        return true
    }

    fun getAddedTrack() = mAddedTrack?.copy(selected = mTrackSelected)

    fun setTrackSelected(selected: Boolean) {
        mTrackSelected = selected
        setDanmuVisible(selected)
    }

    fun toggleVisible() {
        if (mTrackSelected.not()) {
            return
        }

        setDanmuVisible(isShown.not())
    }

    private fun setDanmuVisible(visible: Boolean) {
        if (visible) {
            show()
        } else {
            hide()
        }
    }

    private fun initDanmuContext() {
        //设置禁止重叠
        val overlappingPair: MutableMap<Int, Boolean> = HashMap()
        overlappingPair[BaseDanmaku.TYPE_SCROLL_LR] = true
        overlappingPair[BaseDanmaku.TYPE_SCROLL_RL] = true
        overlappingPair[BaseDanmaku.TYPE_FIX_TOP] = true
        overlappingPair[BaseDanmaku.TYPE_FIX_BOTTOM] = true

        //弹幕更新方式, 0:Choreographer (按屏幕 VSYNC 60Hz/90Hz/120Hz+ 刷新), 1:new Thread, 2:DrawHandler
        val danmuUpdateMethod: Byte =
            if (PlayerInitializer.Danmu.updateInChoreographer) 0 else 2

        val is64Bit = Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && Process.is64Bit()
        val poolFactor = if (is64Bit) 0.45f else 0.35f
        val recycleThreshold = if (is64Bit) 0.005f else 0.01f

        mDanmakuContext.apply {
            //合并重复弹幕
            isDuplicateMergingEnabled = true
            //弹幕view开启绘制缓存
            enableDanmakuDrawingCache(true)
            //按进程位数扩大绘图缓存池，减少高密度描边+阴影弹幕在 UI 线程的缓存未命中重绘
            setCachingPolicy(
                CachingPolicy(
                    CachingPolicy.BMP_BPP_ARGB_8888,
                    poolFactor,
                    CachingPolicy.CACHE_PERIOD_AUTO.toLong(),
                    50,
                    recycleThreshold
                )
            )
            //自定义绘制器，支持描边+阴影+加粗同时生效
            setCacheStuffer(mCacheStuffer, null)
            //绑定播放器真实时间戳，保证倍速播放（含非整数与<1x倍速）下时间轴同步
            setDanmakuSync(mDanmakuSync)
            //设置禁止重叠
            mDanmakuContext.preventOverlapping(overlappingPair)
            //默认使用 Choreographer 跟随屏幕刷新率（>=60Hz）绘制
            updateMethod = danmuUpdateMethod
            //添加关键字过滤器
            registerFilter(mKeywordFilter)
            //添加正则过滤器
            registerFilter(mRegexFilter)
            //添加简繁转换器
            registerFilter(mLanguageConverter)
        }

        updateDanmuSize()
        updateDanmuSpeed()
        updateDanmuAlpha()
        updateDanmuBold()
        updateDanmuShadow()
        updateMobileDanmuState()
        updateTopDanmuState()
        updateBottomDanmuState()
        updateMaxLine()
        updateMaxScreenNum()
        setLanguage(PlayerInitializer.Danmu.language)
    }

    fun updateDanmuSize() {
        val progress = PlayerInitializer.Danmu.size / 100f
        var size = progress * DANMU_MAX_TEXT_SIZE
        if (mIsPopupMode) {
            size *= 0.5f
        }
        mDanmakuContext.setScaleTextSize(size)
    }

    fun updateDanmuSpeed() {
        val factor = DanmuSyncHelper.resolveScrollSpeedFactor(
            speedPercent = PlayerInitializer.Danmu.speed,
            playerType = PlayerInitializer.playerType,
            playbackSpeed = mPlaybackSpeed,
            followVideoSpeed = PlayerInitializer.Danmu.speedFollowVideo
        )
        mDanmakuContext.setScrollSpeedFactor(factor)
    }

    fun updateDanmuAlpha() {
        val progress = PlayerInitializer.Danmu.alpha / 100f
        val alpha = progress * DANMU_MAX_TEXT_ALPHA
        mDanmakuContext.setDanmakuTransparency(alpha)
    }

    fun updateDanmuStoke() {
        val progress = PlayerInitializer.Danmu.stoke / 100f
        var stoke = progress * DANMU_MAX_TEXT_STOKE
        if (mIsPopupMode) {
            stoke *= 0.5f
        }
        mDanmakuContext.setDanmakuStyle(DANMAKU_STYLE_STROKEN, stoke)
    }

    fun updateDanmuBold() {
        mDanmakuContext.setDanmakuBold(PlayerInitializer.Danmu.bold)
    }

    fun updateDanmuShadow() {
        val params = ShadowTextCacheStuffer.computeShadowParams(
            PlayerInitializer.Danmu.shadow,
            mIsPopupMode
        )
        mCacheStuffer.shadowRadius = params.radius
        mCacheStuffer.shadowOffset = params.offset
        mCacheStuffer.clearCaches()
        // 触发 DanmakuContext 清理绘图缓存并重绘当前弹幕
        updateDanmuStoke()
    }

    fun updateMobileDanmuState() {
        mDanmakuContext.r2LDanmakuVisibility = PlayerInitializer.Danmu.mobileDanmu
    }

    fun updateTopDanmuState() {
        mDanmakuContext.ftDanmakuVisibility = PlayerInitializer.Danmu.topDanmu
    }

    fun updateBottomDanmuState() {
        mDanmakuContext.fbDanmakuVisibility = PlayerInitializer.Danmu.bottomDanmu
    }

    fun updateOffsetTime() {
        val basePosition = if (this::mControlWrapper.isInitialized) {
            mControlWrapper.getCurrentPosition()
        } else {
            currentTime
        }
        val isPlaying = this::mControlWrapper.isInitialized && mControlWrapper.isPlaying()
        seekTo(basePosition, isPlaying)
    }

    fun updateMaxLine() {
        val danmuMaxLineMap: MutableMap<Int, Int?> = mutableMapOf()

        val scrollLine = PlayerInitializer.Danmu.maxScrollLine
        val topLine = PlayerInitializer.Danmu.maxTopLine
        val bottomLine = PlayerInitializer.Danmu.maxBottomLine
        danmuMaxLineMap[BaseDanmaku.TYPE_SCROLL_LR] = getLineLimitValue(scrollLine)
        danmuMaxLineMap[BaseDanmaku.TYPE_SCROLL_RL] = getLineLimitValue(scrollLine)
        danmuMaxLineMap[BaseDanmaku.TYPE_FIX_TOP] = getLineLimitValue(topLine)
        danmuMaxLineMap[BaseDanmaku.TYPE_FIX_BOTTOM] = getLineLimitValue(bottomLine)
        mDanmakuContext.setMaximumLines(danmuMaxLineMap)
    }

    private fun getLineLimitValue(line: Int): Int? {
        if (line <= 0) {
            return null
        }
        return line
    }

    fun updateMaxScreenNum() {
        mDanmakuContext.setMaximumVisibleSizeInScreen(PlayerInitializer.Danmu.maxNum)
    }

    fun addBlackList(isRegex: Boolean, vararg keyword: String) {
        keyword.forEach {
            if (isRegex) {
                mRegexFilter.addRegex(it)
            } else {
                mKeywordFilter.addKeyword(it)
            }
        }
        notifyFilterChanged()
    }

    fun removeBlackList(isRegex: Boolean, keyword: String) {
        if (isRegex) {
            mRegexFilter.removeRegex(keyword)
        } else {
            mKeywordFilter.removeKeyword(keyword)
        }
        notifyFilterChanged()
    }

    fun setCloudBlockLiveData(cloudBlockLiveData: LiveData<MutableList<DanmuBlockEntity>>?) {
        if (PlayerInitializer.Danmu.cloudBlock) {
            cloudBlockLiveData?.observe(context as LifecycleOwner) {
                it.forEach { entity ->
                    if (entity.isRegex) {
                        mRegexFilter.addRegex(entity.keyword)
                    } else {
                        mKeywordFilter.addKeyword(entity.keyword)
                    }
                }
                notifyFilterChanged()
            }
        }
    }

    fun isDanmuLoaded(): Boolean {
        return mDanmuLoaded
    }

    fun addDanmuToView(danmuBean: SendDanmuBean) {
        val type = when {
            danmuBean.isScroll -> BaseDanmaku.TYPE_SCROLL_RL
            danmuBean.isTop -> BaseDanmaku.TYPE_FIX_TOP
            else -> BaseDanmaku.TYPE_FIX_BOTTOM
        }

        val danmaku = mDanmakuContext.mDanmakuFactory.createDanmaku(type)
        danmaku.apply {
            text = danmuBean.text
            padding = 5
            isLive = false
            priority = 0
            textColor = danmuBean.color
            underlineColor = Color.GREEN
            time = this@DanmuView.currentTime + 500
        }
        addDanmaku(danmaku)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        registerDisplayListener()
    }

    override fun onDetachedFromWindow() {
        unregisterDisplayListener()
        super.onDetachedFromWindow()
    }

    override fun showFPS(show: Boolean) {
        mShowRealFps = show
        if (!show) {
            mRealDrawTimesNanos.clear()
        }
        super.showFPS(false)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (mShowRealFps && isShown && handler != null) {
            val nowNanos = android.os.SystemClock.elapsedRealtimeNanos()
            mRealDrawTimesNanos.addLast(nowNanos)
            while (mRealDrawTimesNanos.size > MAX_FPS_SAMPLES) {
                mRealDrawTimesNanos.removeFirst()
            }
            val fps = DisplayRefreshRateHelper.computeWallClockFps(mRealDrawTimesNanos)
            val text = String.format(
                Locale.getDefault(),
                "fps %.2f,time:%d s",
                fps,
                currentTime / 1000L
            )
            DrawHelper.drawFPS(canvas, text)
        }
    }

    fun setSpeed(speed: Float) {
        mPlaybackSpeed = if (speed.isFinite() && speed > 0f) speed else 1f
        mDanmakuContext.setSpeed(
            DanmuSyncHelper.resolveClockSpeed(PlayerInitializer.playerType, mPlaybackSpeed)
        )
        updateDanmuSpeed()
    }

    fun setLanguage(language: DanmakuLanguage) {
        mLanguageConverter.setData(language)
    }

    private fun getCurrentDisplayRefreshRate(): Float {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR1) {
            display?.refreshRate?.let { if (it > 0f) return it }
        }
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
        @Suppress("DEPRECATION")
        return wm?.defaultDisplay?.refreshRate ?: 0f
    }

    private fun registerDisplayListener() {
        if (mDisplayListenerRegistered || Build.VERSION.SDK_INT < Build.VERSION_CODES.JELLY_BEAN_MR1) {
            return
        }
        val dm = context.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager ?: return
        mLastRefreshRate = getCurrentDisplayRefreshRate()
        dm.registerDisplayListener(mDisplayListener, null)
        mDisplayListenerRegistered = true
    }

    private fun unregisterDisplayListener() {
        if (!mDisplayListenerRegistered || Build.VERSION.SDK_INT < Build.VERSION_CODES.JELLY_BEAN_MR1) {
            return
        }
        val dm = context.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager ?: return
        dm.unregisterDisplayListener(mDisplayListener)
        mDisplayListenerRegistered = false
    }

    private fun refreshRenderingConfigs() {
        if (mDanmakuContext.updateMethod != 0.toByte()) {
            return
        }
        val drawHandler = handler ?: return
        val method = sInitRenderingConfigsMethod ?: return
        drawHandler.post {
            runCatching {
                method.invoke(drawHandler)
            }
        }
    }

    private fun notifyFilterChanged() {
        //该方法内部会调用弹幕刷新，能达到相应效果
        mDanmakuContext.addUserHashBlackList()
    }
}