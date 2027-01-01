package com.xyoye.player.controller.danmu

import android.content.Context
import android.graphics.Point
import android.os.Build
import android.os.Process
import android.os.SystemClock
import android.util.AttributeSet
import android.view.View
import android.widget.FrameLayout
import androidx.core.view.isVisible
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LiveData
import com.kuaishou.akdanmaku.DanmakuConfig
import com.kuaishou.akdanmaku.data.DanmakuItemData
import com.kuaishou.akdanmaku.ui.DanmakuPlayer
import com.kuaishou.akdanmaku.ui.DanmakuView as AkDanmakuView
import com.xyoye.common_component.config.DanmuConfig
import com.xyoye.common_component.weight.ToastCenter
import com.xyoye.danmaku.BiliXmlDanmakuParser
import com.xyoye.danmaku.filter.AkDensityAndLineFilter
import com.xyoye.danmaku.filter.AkDuplicateMergeFilter
import com.xyoye.danmaku.filter.AkKeywordAndRegexFilter
import com.xyoye.danmaku.filter.AkTypeAndColorFilter
import com.xyoye.data_component.bean.SendDanmuBean
import com.xyoye.data_component.bean.VideoTrackBean
import com.xyoye.data_component.entity.DanmuBlockEntity
import com.xyoye.data_component.enums.DanmakuLanguage
import com.xyoye.data_component.enums.PlayState
import com.xyoye.player.controller.video.InterControllerView
import com.xyoye.player.info.PlayerInitializer
import com.xyoye.player.wrapper.ControlWrapper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs

/**
 * AkDanmaku-backed danmaku controller view supporting high-refresh-rate scrolling,
 * custom stroke/shadow/bold/spacing/area rendering, accurate speed sync, and rich filters.
 */
class DanmuView(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : FrameLayout(context, attrs, defStyleAttr), InterControllerView {

    companion object {
        private const val INVALID_VALUE = -1L
        private const val SELF_SENT_ID_BASE = 1_000_000_000L
        private const val PRE_CACHE_TIME_MS = 2_500L
    }

    private lateinit var mControlWrapper: ControlWrapper

    private val akDanmakuView = AkDanmakuView(context)
    private val debugHudView = DanmuDebugHudView(context)
    private val mSmoothnessEnhancer = AkDanmakuSmoothnessEnhancer()
    private val mRenderer = DanDanAkRenderer()
    private val mTypeAndColorFilter = AkTypeAndColorFilter()
    private val mKeywordAndRegexFilter = AkKeywordAndRegexFilter()
    private val mDuplicateMergeFilter = AkDuplicateMergeFilter()
    private val mDensityAndLineFilter = AkDensityAndLineFilter()

    private val mDataFilters = listOf(
        mTypeAndColorFilter,
        mKeywordAndRegexFilter,
        mDuplicateMergeFilter,
        mDensityAndLineFilter
    )

    private var mDanmakuPlayer: DanmakuPlayer? = null
    private var mDanmakuConfig: DanmakuConfig = buildBaseConfig()

    private val mScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var mLoadJob: Job? = null
    private val mLoadGeneration = AtomicInteger(0)
    private val mSelfSentCounter = AtomicLong(0L)

    private var mSeekPosition = INVALID_VALUE
    private var mIsPopupMode = false
    private var mAddedTrack: VideoTrackBean? = null
    private var mTrackSelected = false
    private var mIsDanmuVisible = true
    private var mDanmuLoaded = false
    private var mPlaybackSpeed = PlayerInitializer.Player.videoSpeed.takeIf { it.isFinite() && it > 0f } ?: 1f
    private var mCloudBlockObserved = false
    private var mLastSyncElapsedMs = 0L
    private var mWasBuffering = false

    init {
        val is64Bit = Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && Process.is64Bit()
        DanmakuConfig.CACHE_POOL_MAX_MEMORY_SIZE = AkDanmakuSmoothnessEnhancer.computeCachePoolBytes(
            is64Bit = is64Bit,
            maxHeapBytes = Runtime.getRuntime().maxMemory()
        )

        addView(akDanmakuView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(debugHudView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        debugHudView.bindProviders(
            snapshotProvider = {
                val player = mDanmakuPlayer
                val hit = player?.cacheHit
                val playing = mDanmuLoaded && this::mControlWrapper.isInitialized && mControlWrapper.isPlaying()
                val playbackInfo = if (this::mControlWrapper.isInitialized) {
                    mControlWrapper.getPlaybackDebugInfo()
                } else {
                    null
                }
                DanmuDebugSnapshot(
                    loaded = mDanmuLoaded,
                    visible = mTrackSelected && mIsDanmuVisible,
                    playing = playing,
                    timeSec = (player?.getCurrentTimeMs() ?: 0L) / 1000L,
                    cacheHitNum = hit?.num ?: 0,
                    cacheHitDen = hit?.den ?: 0,
                    playbackInfo = playbackInfo
                )
            },
            frameSignatureProvider = { mSmoothnessEnhancer.getFrameSignature() },
            isDanmuActiveProvider = { mDanmuLoaded && mTrackSelected && mIsDanmuVisible }
        )

        akDanmakuView.addOnLayoutChangeListener { _, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom ->
            val newW = right - left
            val newH = bottom - top
            val oldW = oldRight - oldLeft
            val oldH = oldBottom - oldTop
            if (newW > 0 && newH > 0) {
                if (newW != oldW || newH != oldH) {
                    post {
                        updateAutoMaxCount(newH)
                        updateDanmuTopMargin()
                        if (!mDanmuLoaded) {
                            return@post
                        }
                        val newPart = resolveEffectiveScreenPart()
                        val newRolling = computeRollingDurationMs(newW)
                        val screenChanged = abs(newPart - mDanmakuConfig.screenPart) > 0.001f
                        val rollingChanged = newRolling != mDanmakuConfig.rollingDurationMs
                        if (screenChanged || rollingChanged) {
                            updateConfig { config ->
                                config.copy(
                                    screenPart = newPart,
                                    rollingDurationMs = newRolling
                                ).apply {
                                    if (screenChanged) {
                                        updateRetainer()
                                        updateVisibility()
                                    }
                                    updateLayout()
                                }
                            }
                        }
                        ensureDanmuSpeedSynced(newW)
                    }
                } else if (mDanmuLoaded) {
                    // AkDanmaku's onLayout() calls updateViewportState() before this listener fires
                    // and can overwrite rollingDurationMs in-place even when dimensions are unchanged.
                    ensureDanmuSpeedSynced(newW)
                }
            }
        }

        debugHudView.setDebugEnabled(DanmuConfig.isDanmuDebug())
        syncAllSettingsToEngine()
    }

    private fun computeRollingDurationMs(
        viewportWidthPx: Int = akDanmakuView.width.takeIf { it > 0 } ?: resources.displayMetrics.widthPixels
    ): Long {
        val density = resources.displayMetrics.density.coerceAtLeast(1f)
        return DanmuSyncHelper.resolveRollingDurationMs(
            speedPercent = PlayerInitializer.Danmu.speed,
            playerType = PlayerInitializer.playerType,
            playbackSpeed = mPlaybackSpeed,
            followVideoSpeed = PlayerInitializer.Danmu.speedFollowVideo,
            viewportWidthPx = viewportWidthPx,
            density = density
        )
    }

    private fun buildBaseConfig(): DanmakuConfig {
        val densityDpi = resources.displayMetrics.densityDpi
        return DanmakuConfig(
            preCacheTimeMs = PRE_CACHE_TIME_MS,
            durationMs = DanmuSyncHelper.resolveFixedDurationMs(
                PlayerInitializer.playerType,
                mPlaybackSpeed,
                PlayerInitializer.Danmu.speedFollowVideo
            ),
            rollingDurationMs = computeRollingDurationMs(),
            textSizeScale = DanmuStyleHelper.computeTextSizeScale(PlayerInitializer.Danmu.size, mIsPopupMode),
            timeFactor = DanmuSyncHelper.resolveClockSpeed(PlayerInitializer.playerType, mPlaybackSpeed),
            screenPart = resolveEffectiveScreenPart(),
            alpha = (PlayerInitializer.Danmu.alpha.coerceIn(0, 100) / 100f),
            bold = PlayerInitializer.Danmu.bold,
            density = densityDpi,
            visibility = mTrackSelected && mIsDanmuVisible,
            allowOverlap = PlayerInitializer.Danmu.allowOverlap,
            dataFilter = mDataFilters
        )
    }

    override fun attach(controlWrapper: ControlWrapper) {
        mControlWrapper = controlWrapper
    }

    override fun getView(): View = this

    override fun onVisibilityChanged(isVisible: Boolean) {
    }

    override fun onPlayStateChanged(playState: PlayState) {
        when (playState) {
            PlayState.STATE_IDLE -> {
                release()
            }

            PlayState.STATE_PLAYING,
            PlayState.STATE_BUFFERING_PLAYING -> {
                if (mDanmuLoaded) {
                    ensureDanmuSpeedSynced()
                    val hasPendingSeek = mSeekPosition != INVALID_VALUE
                    applyPendingSeek()
                    if (mWasBuffering && !hasPendingSeek && this::mControlWrapper.isInitialized) {
                        val player = mDanmakuPlayer
                        if (player != null) {
                            val targetMs = DanmuSyncHelper.resolveTargetTimeMs(
                                mControlWrapper.getCurrentPosition(),
                                PlayerInitializer.Danmu.offsetPosition
                            )
                            if (abs(player.getCurrentTimeMs() - targetMs) > DanmuSyncHelper.RESUME_SYNC_THRESHOLD_MS) {
                                mDuplicateMergeFilter.reset()
                                mDensityAndLineFilter.reset()
                                player.seekTo(targetMs)
                                mLastSyncElapsedMs = SystemClock.elapsedRealtime()
                            }
                        }
                    }
                    mWasBuffering = false
                    if (playState == PlayState.STATE_PLAYING || (this::mControlWrapper.isInitialized && mControlWrapper.isPlaying())) {
                        mDanmakuPlayer?.start()
                        mSmoothnessEnhancer.onStart()
                    }
                }
            }

            PlayState.STATE_BUFFERING_PAUSED -> {
                mWasBuffering = true
                if (mDanmuLoaded) {
                    mDanmakuPlayer?.pause()
                    mSmoothnessEnhancer.onPause()
                }
            }

            PlayState.STATE_COMPLETED,
            PlayState.STATE_ERROR,
            PlayState.STATE_PAUSED -> {
                if (mDanmuLoaded) {
                    mDanmakuPlayer?.pause()
                    mSmoothnessEnhancer.onPause()
                }
            }

            else -> {
            }
        }
    }

    override fun onProgressChanged(duration: Long, position: Long) {
        if (!mDanmuLoaded || !this::mControlWrapper.isInitialized || !mControlWrapper.isPlaying()) {
            return
        }
        ensureDanmuSpeedSynced()
        val player = mDanmakuPlayer ?: return
        val now = SystemClock.elapsedRealtime()
        val targetMs = DanmuSyncHelper.resolveTargetTimeMs(position, PlayerInitializer.Danmu.offsetPosition)
        val driftMs = abs(player.getCurrentTimeMs() - targetMs)
        if (DanmuSyncHelper.shouldSyncProgress(driftMs, now - mLastSyncElapsedMs)) {
            mLastSyncElapsedMs = now
            mDuplicateMergeFilter.reset()
            mDensityAndLineFilter.reset()
            player.seekTo(targetMs)
            mSmoothnessEnhancer.requestSingleFrame()
        }
    }

    override fun onLockStateChanged(isLocked: Boolean) {
    }

    override fun onVideoSizeChanged(videoSize: Point) {
    }

    override fun onPopupModeChanged(isPopup: Boolean) {
        mIsPopupMode = isPopup
        mRenderer.isPopupMode = isPopup
        updateDanmuSize()
        updateDanmuStrokeAndShadow()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (mDanmuLoaded && this::mControlWrapper.isInitialized && mControlWrapper.isPlaying()) {
            mSmoothnessEnhancer.onStart()
        }
    }

    override fun onDetachedFromWindow() {
        mSmoothnessEnhancer.onPause()
        super.onDetachedFromWindow()
    }

    fun updateDanmuDebug() {
        debugHudView.setDebugEnabled(DanmuConfig.isDanmuDebug())
    }

    fun release() {
        mLoadGeneration.incrementAndGet()
        mLoadJob?.cancel()
        mLoadJob = null
        mPlaybackSpeed = PlayerInitializer.Player.videoSpeed.takeIf { it.isFinite() && it > 0f } ?: 1f
        mLastSyncElapsedMs = 0L
        mWasBuffering = false
        debugHudView.resetFrameStats()
        mSmoothnessEnhancer.onRelease()
        mAddedTrack = null
        mDanmuLoaded = false
        mSeekPosition = INVALID_VALUE
        mDuplicateMergeFilter.reset()
        mDensityAndLineFilter.reset()
        mDanmakuPlayer?.let {
            it.pause()
            it.release()
        }
        mDanmakuPlayer = null
        akDanmakuView.visibility = View.INVISIBLE
    }

    fun seekTo(timeMs: Long, isPlaying: Boolean) {
        val target = DanmuSyncHelper.resolveTargetTimeMs(
            timeMs,
            PlayerInitializer.Danmu.offsetPosition
        )
        mLastSyncElapsedMs = SystemClock.elapsedRealtime()
        mDuplicateMergeFilter.reset()
        mDensityAndLineFilter.reset()
        if (mDanmuLoaded) {
            mDanmakuPlayer?.seekTo(target)
            if (isPlaying) {
                mDanmakuPlayer?.start()
                mSmoothnessEnhancer.onStart()
            } else {
                mDanmakuPlayer?.pause()
                mSmoothnessEnhancer.onPause()
            }
        } else {
            mSeekPosition = target
        }
    }

    private fun applyPendingSeek() {
        if (mSeekPosition != INVALID_VALUE) {
            mLastSyncElapsedMs = SystemClock.elapsedRealtime()
            mDuplicateMergeFilter.reset()
            mDensityAndLineFilter.reset()
            mDanmakuPlayer?.seekTo(mSeekPosition)
            mSmoothnessEnhancer.requestSingleFrame()
            mSeekPosition = INVALID_VALUE
        }
    }

    fun addTrack(track: VideoTrackBean): Boolean {
        val danmu = track.type.getDanmu(track.trackResource) ?: return false
        val danmuFile = File(danmu.danmuPath)
        if (!danmuFile.exists()) {
            return false
        }

        release()
        mAddedTrack = track
        debugHudView.setDebugEnabled(DanmuConfig.isDanmuDebug())
        val generation = mLoadGeneration.incrementAndGet()

        mLoadJob = mScope.launch {
            val items = withContext(Dispatchers.IO) {
                runCatching { BiliXmlDanmakuParser.parse(danmuFile) }.getOrNull()
            }
            if (generation != mLoadGeneration.get()) {
                return@launch
            }
            if (items == null) {
                ToastCenter.showOriginalToast("弹幕加载失败")
                return@launch
            }
            initAndStartPlayer(items)
        }
        return true
    }

    private fun initAndStartPlayer(items: List<DanmakuItemData>) {
        val controllerSpeed = if (this::mControlWrapper.isInitialized) mControlWrapper.getSpeed() else null
        mPlaybackSpeed = DanmuSyncHelper.resolveEffectivePlaybackSpeed(
            controllerSpeed = controllerSpeed,
            savedSpeed = PlayerInitializer.Player.videoSpeed
        )

        syncAllSettingsToEngine()
        updateDanmuTopMargin()
        updateAutoMaxCount(akDanmakuView.height.takeIf { it > 0 } ?: height)
        mDanmakuConfig = buildBaseConfig()

        // Keep akDanmakuView VISIBLE whenever DanmakuPlayer runs so ActionThread never stalls on drawSemaphore.
        akDanmakuView.visibility = View.VISIBLE

        val player = DanmakuPlayer(mRenderer)
        mDanmakuPlayer = player
        player.bindView(akDanmakuView)
        mSmoothnessEnhancer.attach(player, akDanmakuView)
        player.updateData(items)
        // Pass a defensive copy so AkDanmaku's in-place viewport mutations cannot corrupt mDanmakuConfig.
        player.start(mDanmakuConfig.copy())
        mDanmuLoaded = true
        debugHudView.resetFrameStats()

        val clockSpeed = DanmuSyncHelper.resolveClockSpeed(PlayerInitializer.playerType, mPlaybackSpeed)
        player.updatePlaySpeed(clockSpeed)
        akDanmakuView.post {
            if (mDanmuLoaded) {
                ensureDanmuSpeedSynced()
            }
        }

        if (this::mControlWrapper.isInitialized) {
            val target = if (mSeekPosition != INVALID_VALUE) {
                mSeekPosition.also { mSeekPosition = INVALID_VALUE }
            } else {
                DanmuSyncHelper.resolveTargetTimeMs(
                    mControlWrapper.getCurrentPosition(),
                    PlayerInitializer.Danmu.offsetPosition
                )
            }
            if (target > 0L) {
                mLastSyncElapsedMs = SystemClock.elapsedRealtime()
                mDuplicateMergeFilter.reset()
                mDensityAndLineFilter.reset()
                player.seekTo(target)
            }
            if (mControlWrapper.isPlaying()) {
                mSmoothnessEnhancer.onStart()
            } else {
                player.pause()
                mSmoothnessEnhancer.onPause()
            }
        } else {
            mSmoothnessEnhancer.onStart()
        }
    }

    private fun syncAllSettingsToEngine() {
        mRenderer.strokePercent = PlayerInitializer.Danmu.stoke
        mRenderer.shadowPercent = PlayerInitializer.Danmu.shadow
        mRenderer.lineSpacingPercent = PlayerInitializer.Danmu.lineSpacing
        mRenderer.isPopupMode = mIsPopupMode
        mRenderer.setLanguage(PlayerInitializer.Danmu.language)

        mTypeAndColorFilter.showRolling = PlayerInitializer.Danmu.mobileDanmu
        mTypeAndColorFilter.showTop = PlayerInitializer.Danmu.topDanmu
        mTypeAndColorFilter.showBottom = PlayerInitializer.Danmu.bottomDanmu
        mTypeAndColorFilter.blockColorful = PlayerInitializer.Danmu.blockColorful

        mDuplicateMergeFilter.enabled = PlayerInitializer.Danmu.mergeDuplicate
        mDensityAndLineFilter.maxTopLine = PlayerInitializer.Danmu.maxTopLine
        mDensityAndLineFilter.maxBottomLine = PlayerInitializer.Danmu.maxBottomLine
        mDensityAndLineFilter.maxScreenNum = PlayerInitializer.Danmu.maxNum
    }

    private fun updateConfig(transform: (DanmakuConfig) -> DanmakuConfig) {
        val next = transform(mDanmakuConfig.copy())
        mDanmakuConfig = next
        // Pass a defensive copy so AkDanmaku's in-place viewport mutations cannot corrupt mDanmakuConfig.
        mDanmakuPlayer?.updateConfig(next.copy())
        mSmoothnessEnhancer.requestSingleFrame()
    }

    private fun resolveEffectiveScreenPart(): Float {
        val containerHeight = akDanmakuView.height.takeIf { it > 0 } ?: height
        val density = resources.displayMetrics.density.coerceAtLeast(1f)
        val scale = DanmuStyleHelper.computeTextSizeScale(PlayerInitializer.Danmu.size, mIsPopupMode)
        val lineSpacing = DanmuStyleHelper.computeLineSpacingPx(PlayerInitializer.Danmu.lineSpacing, density, mIsPopupMode)
        val estimatedLineHeight = 25f * density * 0.72f * scale * 1.25f + lineSpacing + 6f
        return DanmuStyleHelper.computeEffectiveScreenPart(
            areaPercent = PlayerInitializer.Danmu.area,
            maxScrollLine = PlayerInitializer.Danmu.maxScrollLine,
            estimatedLineHeightPx = estimatedLineHeight,
            containerHeightPx = containerHeight
        )
    }

    private fun updateAutoMaxCount(containerHeightPx: Int) {
        if (containerHeightPx <= 0) {
            return
        }
        val density = resources.displayMetrics.density.coerceAtLeast(1f)
        val scale = DanmuStyleHelper.computeTextSizeScale(PlayerInitializer.Danmu.size, mIsPopupMode)
        val lineHeight = (25f * density * 0.72f * scale * 1.25f + 6f).coerceAtLeast(24f)
        val lines = (containerHeightPx * resolveEffectiveScreenPart() / lineHeight).toInt()
        mDensityAndLineFilter.autoMaxCount = (lines * 3).coerceIn(24, 80)
    }

    fun getAddedTrack(): VideoTrackBean? = mAddedTrack?.copy(selected = mTrackSelected)

    fun setTrackSelected(selected: Boolean) {
        mTrackSelected = selected
        mIsDanmuVisible = selected
        setDanmuVisible(selected)
    }

    fun toggleVisible() {
        if (!mTrackSelected) {
            return
        }
        mIsDanmuVisible = !mIsDanmuVisible
        setDanmuVisible(mIsDanmuVisible)
    }

    private fun setDanmuVisible(visible: Boolean) {
        // Control visibility via DanmakuConfig.visibility so akDanmakuView keeps drawing and never deadlocks ActionThread.
        if (mDanmakuPlayer != null && !akDanmakuView.isVisible) {
            akDanmakuView.visibility = View.VISIBLE
        }
        updateConfig { config ->
            config.copy(visibility = visible).apply {
                updateVisibility()
            }
        }
    }

    fun updateDanmuSize() {
        val scale = DanmuStyleHelper.computeTextSizeScale(PlayerInitializer.Danmu.size, mIsPopupMode)
        updateAutoMaxCount(akDanmakuView.height.takeIf { it > 0 } ?: height)
        updateConfig { config ->
            config.copy(
                textSizeScale = scale,
                screenPart = resolveEffectiveScreenPart()
            ).apply {
                updateMeasure()
                updateCache()
                updateLayout()
                updateRetainer()
            }
        }
    }

    private fun ensureDanmuSpeedSynced(
        viewportWidthPx: Int = akDanmakuView.width.takeIf { it > 0 } ?: resources.displayMetrics.widthPixels
    ) {
        val controllerSpeed = if (this::mControlWrapper.isInitialized) mControlWrapper.getSpeed() else null
        val effectiveSpeed = DanmuSyncHelper.resolveEffectivePlaybackSpeed(
            controllerSpeed = controllerSpeed,
            savedSpeed = mPlaybackSpeed
        )
        val density = resources.displayMetrics.density.coerceAtLeast(1f)
        val expectedRolling = DanmuSyncHelper.resolveRollingDurationMs(
            speedPercent = PlayerInitializer.Danmu.speed,
            playerType = PlayerInitializer.playerType,
            playbackSpeed = effectiveSpeed,
            followVideoSpeed = PlayerInitializer.Danmu.speedFollowVideo,
            viewportWidthPx = viewportWidthPx,
            density = density
        )
        val expectedFixed = DanmuSyncHelper.resolveFixedDurationMs(
            playerType = PlayerInitializer.playerType,
            playbackSpeed = effectiveSpeed,
            followVideoSpeed = PlayerInitializer.Danmu.speedFollowVideo
        )
        val liveConfig = mDanmakuPlayer?.getConfig()
        val speedChanged = abs(effectiveSpeed - mPlaybackSpeed) > 0.001f
        val liveClobbered = liveConfig != null && DanmuSyncHelper.needsRollingDurationRestore(
            actualRollingMs = liveConfig.rollingDurationMs,
            expectedRollingMs = expectedRolling,
            actualFixedMs = liveConfig.durationMs,
            expectedFixedMs = expectedFixed
        )
        val localOutOfSync = DanmuSyncHelper.needsRollingDurationRestore(
            actualRollingMs = mDanmakuConfig.rollingDurationMs,
            expectedRollingMs = expectedRolling,
            actualFixedMs = mDanmakuConfig.durationMs,
            expectedFixedMs = expectedFixed
        )
        if (speedChanged || liveClobbered || localOutOfSync) {
            mPlaybackSpeed = effectiveSpeed
            updateDanmuSpeed(viewportWidthPx)
        }
    }

    fun updateDanmuSpeed(
        viewportWidthPx: Int = akDanmakuView.width.takeIf { it > 0 } ?: resources.displayMetrics.widthPixels
    ) {
        if (this::mControlWrapper.isInitialized) {
            val controllerSpeed = mControlWrapper.getSpeed()
            if (controllerSpeed.isFinite() && controllerSpeed > 0f) {
                mPlaybackSpeed = controllerSpeed
            }
        }
        val density = resources.displayMetrics.density.coerceAtLeast(1f)
        val rollingMs = DanmuSyncHelper.resolveRollingDurationMs(
            speedPercent = PlayerInitializer.Danmu.speed,
            playerType = PlayerInitializer.playerType,
            playbackSpeed = mPlaybackSpeed,
            followVideoSpeed = PlayerInitializer.Danmu.speedFollowVideo,
            viewportWidthPx = viewportWidthPx,
            density = density
        )
        val fixedMs = DanmuSyncHelper.resolveFixedDurationMs(
            playerType = PlayerInitializer.playerType,
            playbackSpeed = mPlaybackSpeed,
            followVideoSpeed = PlayerInitializer.Danmu.speedFollowVideo
        )
        val clockSpeed = DanmuSyncHelper.resolveClockSpeed(PlayerInitializer.playerType, mPlaybackSpeed)
        mDanmakuPlayer?.updatePlaySpeed(clockSpeed)
        updateConfig { config ->
            config.copy(
                rollingDurationMs = rollingMs,
                durationMs = fixedMs,
                timeFactor = clockSpeed
            ).apply {
                updateLayout()
            }
        }
    }

    fun updateDanmuAlpha() {
        val alpha = (PlayerInitializer.Danmu.alpha.coerceIn(0, 100) / 100f)
        updateConfig { config ->
            config.copy(alpha = alpha).apply {
                updateRender()
            }
        }
    }

    fun updateDanmuStoke() {
        mRenderer.strokePercent = PlayerInitializer.Danmu.stoke
        updateDanmuStrokeAndShadow()
    }

    fun updateDanmuBold() {
        updateConfig { config ->
            config.copy(bold = PlayerInitializer.Danmu.bold).apply {
                updateMeasure()
                updateCache()
                updateLayout()
                updateRetainer()
            }
        }
    }

    fun updateDanmuShadow() {
        mRenderer.shadowPercent = PlayerInitializer.Danmu.shadow
        updateDanmuStrokeAndShadow()
    }

    private fun updateDanmuStrokeAndShadow() {
        mRenderer.strokePercent = PlayerInitializer.Danmu.stoke
        mRenderer.shadowPercent = PlayerInitializer.Danmu.shadow
        updateConfig { config ->
            config.apply {
                updateMeasure()
                updateCache()
                updateLayout()
                updateRetainer()
            }
        }
    }

    fun updateDanmuArea() {
        updateAutoMaxCount(akDanmakuView.height.takeIf { it > 0 } ?: height)
        val part = resolveEffectiveScreenPart()
        updateConfig { config ->
            config.copy(screenPart = part).apply {
                updateRetainer()
                updateLayout()
                updateVisibility()
            }
        }
    }

    fun updateDanmuLineSpacing() {
        mRenderer.lineSpacingPercent = PlayerInitializer.Danmu.lineSpacing
        updateAutoMaxCount(akDanmakuView.height.takeIf { it > 0 } ?: height)
        updateConfig { config ->
            config.copy(screenPart = resolveEffectiveScreenPart()).apply {
                updateMeasure()
                updateCache()
                updateRetainer()
                updateLayout()
            }
        }
    }

    fun updateDanmuTopMargin() {
        val containerHeight = height.takeIf { it > 0 } ?: resources.displayMetrics.heightPixels
        val marginPx = DanmuStyleHelper.computeTopMarginPx(PlayerInitializer.Danmu.topMargin, containerHeight)
        val lp = akDanmakuView.layoutParams as? LayoutParams ?: return
        if (lp.topMargin != marginPx) {
            lp.topMargin = marginPx
            akDanmakuView.layoutParams = lp
        }
    }

    fun updateDanmuAllowOverlap() {
        updateConfig { config ->
            config.copy(allowOverlap = PlayerInitializer.Danmu.allowOverlap).apply {
                updateRetainer()
                updateLayout()
                updateVisibility()
            }
        }
    }

    fun updateDanmuMergeDuplicate() {
        mDuplicateMergeFilter.enabled = PlayerInitializer.Danmu.mergeDuplicate
        mDuplicateMergeFilter.reset()
        notifyFilterChanged()
    }

    fun updateDanmuBlockColorful() {
        mTypeAndColorFilter.blockColorful = PlayerInitializer.Danmu.blockColorful
        notifyFilterChanged()
    }

    fun updateMobileDanmuState() {
        mTypeAndColorFilter.showRolling = PlayerInitializer.Danmu.mobileDanmu
        notifyFilterChanged()
    }

    fun updateTopDanmuState() {
        mTypeAndColorFilter.showTop = PlayerInitializer.Danmu.topDanmu
        notifyFilterChanged()
    }

    fun updateBottomDanmuState() {
        mTypeAndColorFilter.showBottom = PlayerInitializer.Danmu.bottomDanmu
        notifyFilterChanged()
    }

    fun updateOffsetTime() {
        val basePosition = if (this::mControlWrapper.isInitialized) {
            mControlWrapper.getCurrentPosition()
        } else {
            mDanmakuPlayer?.getCurrentTimeMs() ?: 0L
        }
        val isPlaying = this::mControlWrapper.isInitialized && mControlWrapper.isPlaying()
        seekTo(basePosition, isPlaying)
    }

    fun updateMaxLine() {
        mDensityAndLineFilter.maxTopLine = PlayerInitializer.Danmu.maxTopLine
        mDensityAndLineFilter.maxBottomLine = PlayerInitializer.Danmu.maxBottomLine
        mDensityAndLineFilter.reset()
        updateDanmuArea()
        notifyFilterChanged()
    }

    fun updateMaxScreenNum() {
        mDensityAndLineFilter.maxScreenNum = PlayerInitializer.Danmu.maxNum
        mDensityAndLineFilter.reset()
        notifyFilterChanged()
    }

    fun addBlackList(isRegex: Boolean, vararg keyword: String) {
        keyword.forEach {
            if (isRegex) {
                mKeywordAndRegexFilter.addRegex(it)
            } else {
                mKeywordAndRegexFilter.addKeyword(it)
            }
        }
        notifyFilterChanged()
    }

    fun removeBlackList(isRegex: Boolean, keyword: String) {
        if (isRegex) {
            mKeywordAndRegexFilter.removeRegex(keyword)
        } else {
            mKeywordAndRegexFilter.removeKeyword(keyword)
        }
        notifyFilterChanged()
    }

    fun setCloudBlockLiveData(cloudBlockLiveData: LiveData<MutableList<DanmuBlockEntity>>?) {
        if (mCloudBlockObserved || !PlayerInitializer.Danmu.cloudBlock) {
            return
        }
        val owner = context as? LifecycleOwner ?: return
        mCloudBlockObserved = true
        cloudBlockLiveData?.observe(owner) { entities ->
            entities.forEach { entity ->
                if (entity.isRegex) {
                    mKeywordAndRegexFilter.addRegex(entity.keyword)
                } else {
                    mKeywordAndRegexFilter.addKeyword(entity.keyword)
                }
            }
            notifyFilterChanged()
        }
    }

    fun isDanmuLoaded(): Boolean = mDanmuLoaded

    fun addDanmuToView(danmuBean: SendDanmuBean) {
        val player = mDanmakuPlayer ?: return
        val mode = when {
            danmuBean.isScroll -> DanmakuItemData.DANMAKU_MODE_ROLLING
            danmuBean.isTop -> DanmakuItemData.DANMAKU_MODE_CENTER_TOP
            else -> DanmakuItemData.DANMAKU_MODE_CENTER_BOTTOM
        }
        val data = DanmakuItemData(
            danmakuId = SELF_SENT_ID_BASE + mSelfSentCounter.incrementAndGet(),
            position = player.getCurrentTimeMs() + 150L,
            content = danmuBean.text,
            mode = mode,
            textSize = 25,
            textColor = danmuBean.color or 0xFF000000.toInt(),
            score = 1,
            danmakuStyle = DanmakuItemData.DANMAKU_STYLE_SELF_SEND
        )
        player.send(data)
    }

    fun setSpeed(speed: Float) {
        mPlaybackSpeed = if (speed.isFinite() && speed > 0f) speed else 1f
        val clockSpeed = DanmuSyncHelper.resolveClockSpeed(PlayerInitializer.playerType, mPlaybackSpeed)
        mDanmakuPlayer?.updatePlaySpeed(clockSpeed)
        updateDanmuSpeed()
    }

    fun setLanguage(language: DanmakuLanguage) {
        mRenderer.setLanguage(language)
        updateConfig { config ->
            config.apply {
                updateMeasure()
                updateCache()
                updateLayout()
            }
        }
    }

    private fun notifyFilterChanged() {
        updateConfig { config ->
            config.copy(dataFilter = mDataFilters).apply {
                updateFilter()
                updateLayout()
            }
        }
    }
}