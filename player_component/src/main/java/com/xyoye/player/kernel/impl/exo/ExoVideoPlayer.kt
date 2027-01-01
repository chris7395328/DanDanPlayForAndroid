package com.xyoye.player.kernel.impl.exo

import android.content.Context
import android.graphics.Point
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.view.Surface
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.Clock
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlaybackException
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.RenderersFactory
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.analytics.DefaultAnalyticsCollector
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.LoadEventInfo
import androidx.media3.exoplayer.source.MediaLoadData
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MediaSourceEventListener
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.exoplayer.upstream.DefaultBandwidthMeter
import androidx.media3.exoplayer.util.EventLogger
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.ui.DefaultTrackNameProvider
import com.xyoye.common_component.extension.mapByLength
import com.xyoye.common_component.utils.SupervisorScope
import com.xyoye.data_component.bean.VideoTrackBean
import com.xyoye.data_component.enums.TrackType
import com.xyoye.player.controller.subtitle.AssSubtitleOverlayView
import com.xyoye.player.info.PlayerInitializer
import com.xyoye.player.kernel.inter.AbstractVideoPlayer
import com.xyoye.player.utils.PlayerConstant
import com.xyoye.subtitle.MixedSubtitle
import com.xyoye.subtitle.SubtitleType
import io.github.peerless2012.ass.media.AssHandler
import io.github.peerless2012.ass.media.AssHandlerConfig
import io.github.peerless2012.ass.media.parser.AssSubtitleParserFactory
import io.github.peerless2012.ass.media.type.AssRenderType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.IOException
import java.util.Locale
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Computes display video dimensions after applying pixel width/height aspect ratio (SAR).
 */
internal object ExoVideoDisplaySizeHelper {
    fun computeDisplaySize(
        width: Int,
        height: Int,
        pixelWidthHeightRatio: Float
    ): Pair<Int, Int> {
        if (width <= 0 || height <= 0) {
            return width to height
        }
        if (!pixelWidthHeightRatio.isFinite() ||
            pixelWidthHeightRatio <= 0f ||
            abs(pixelWidthHeightRatio - 1f) < 0.001f
        ) {
            return width to height
        }
        return if (pixelWidthHeightRatio > 1f) {
            (width * pixelWidthHeightRatio).roundToInt().coerceAtLeast(1) to height
        } else {
            width to (height / pixelWidthHeightRatio).roundToInt().coerceAtLeast(1)
        }
    }
}

/**
 * Formats concise EXO decoder, bit-depth, buffer, and libass diagnostic info for the debug HUD.
 */
internal object ExoDebugInfoFormatter {
    fun isSoftwareDecoder(decoderName: String?): Boolean {
        val lower = decoderName?.lowercase(Locale.US) ?: return false
        return lower.contains("c2.android.") ||
            lower.contains("omx.google.") ||
            lower.contains("ffmpeg")
    }

    fun formatStateLabel(
        playbackState: Int,
        isPreparing: Boolean,
        isPlaying: Boolean,
        hasError: Boolean
    ): String {
        return when {
            hasError -> "ERR"
            playbackState == Player.STATE_ENDED -> "END"
            isPreparing -> "PREP"
            playbackState == Player.STATE_BUFFERING -> "BUF"
            playbackState == Player.STATE_READY && isPlaying -> "PLAY"
            playbackState == Player.STATE_READY -> "PAUSE"
            else -> "IDLE"
        }
    }

    fun formatCodecLabel(sampleMimeType: String?, codecs: String?, lumaBitdepth: Int): String {
        val mime = sampleMimeType?.lowercase(Locale.US).orEmpty()
        val codecLower = codecs?.lowercase(Locale.US).orEmpty()
        val base = when {
            mime == MimeTypes.VIDEO_H264 || codecLower.startsWith("avc") -> "AVC"
            mime == MimeTypes.VIDEO_H265 || codecLower.startsWith("hev") || codecLower.startsWith("hvc") -> "HEVC"
            mime == MimeTypes.VIDEO_AV1 || codecLower.startsWith("av01") -> "AV1"
            mime == MimeTypes.VIDEO_VP9 || codecLower.startsWith("vp9") || codecLower.startsWith("vp09") -> "VP9"
            mime.contains("/") -> mime.substringAfter('/').uppercase(Locale.US)
            else -> "?"
        }
        val isAvc10Bit = codecLower.startsWith("avc1.6e") ||
            codecLower.startsWith("avc1.7a") ||
            codecLower.startsWith("avc1.f4") ||
            codecLower.startsWith("avc3.6e") ||
            codecLower.startsWith("avc3.7a") ||
            codecLower.startsWith("avc3.f4")
        return if (lumaBitdepth == 10 || isAvc10Bit) "$base 10b" else base
    }

    private fun shortDecoderName(decoderName: String?): String {
        if (decoderName.isNullOrBlank()) return "?"
        return decoderName
            .removePrefix("OMX.")
            .removePrefix("omx.")
            .removePrefix("c2.")
            .take(24)
    }

    fun format(
        codecLabel: String,
        videoDecoderName: String?,
        videoWidth: Int,
        videoHeight: Int,
        droppedFrames: Long,
        audioDecoderName: String?,
        bufferAheadMs: Long,
        assWidth: Int,
        assHeight: Int,
        fontCount: Int,
        playbackStateLabel: String? = null,
        rawVideoCodecs: String? = null,
        videoFrameRate: Float = Format.NO_VALUE.toFloat(),
        diagnosticNote: String? = null,
        subtitleTrackSummary: String? = null
    ): String {
        val hwSw = if (videoDecoderName.isNullOrBlank()) {
            "?"
        } else if (isSoftwareDecoder(videoDecoderName)) {
            "SW"
        } else {
            "HW"
        }
        val header = if (playbackStateLabel.isNullOrBlank()) "EXO" else "EXO [$playbackStateLabel]"
        val codecPart = if (rawVideoCodecs.isNullOrBlank()) codecLabel else "$codecLabel($rawVideoCodecs)"
        val fpsPart = if (videoFrameRate.isFinite() && videoFrameRate > 0f) {
            String.format(Locale.US, "@%.0f", videoFrameRate)
        } else {
            ""
        }
        val shortVideo = shortDecoderName(videoDecoderName)
        val shortAudio = shortDecoderName(audioDecoderName)
        val bufSec = String.format(Locale.US, "%.1f", bufferAheadMs.coerceAtLeast(0L) / 1000.0)
        val subtitlePart = if (assWidth > 0 || assHeight > 0 || subtitleTrackSummary.isNullOrBlank()) {
            "ASS:${assWidth}x$assHeight f:$fontCount"
        } else {
            "Sub:$subtitleTrackSummary f:$fontCount"
        }
        val line1 = "$header | V:$codecPart [$shortVideo $hwSw] ${videoWidth}x$videoHeight$fpsPart drop:$droppedFrames | " +
            "A:[$shortAudio] | Buf:${bufSec}s | $subtitlePart"
        return if (diagnosticNote.isNullOrBlank()) line1 else "$line1\n诊断: $diagnosticNote"
    }
}

/**
 * Created by xyoye on 2020/10/29.
 *
 * AndroidX Media3 + libass-android playback kernel.
 */

@OptIn(UnstableApi::class)
class ExoVideoPlayer(private val mContext: Context) : AbstractVideoPlayer(), Player.Listener {

    init {
        AssFontConfigHelper.ensureInitialized(mContext)
    }

    private data class ExternalSubtitleEntry(
        val path: String,
        val config: MediaItem.SubtitleConfiguration
    )

    private lateinit var exoplayer: ExoPlayer
    private lateinit var mMediaSource: MediaSource

    private val is64Bit = Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && Process.is64Bit()
    private val bufferConfig = ExoPlaybackConfig.forArchitecture(
        is64Bit = is64Bit,
        maxHeapBytes = Runtime.getRuntime().maxMemory()
    )
    private val assConfig = AssHandlerConfig(
        glyphSize = bufferConfig.assGlyphSize,
        cacheSize = bufferConfig.assCacheSizeMb,
        maxRenderPixels = bufferConfig.assMaxRenderPixels
    )
    private val assHandler = AssHandler(AssRenderType.OVERLAY_CANVAS, assConfig)
    private val assSubtitleParserFactory = AssSubtitleParserFactory(assHandler)
    private val assDialogueDispatcher = AssDialogueDispatcher(assHandler)
    companion object {
        private const val FIRST_FRAME_WATCHDOG_MS = 2_500L
        private const val SEVERE_DROP_CHECK_WINDOW_MS = 8_000L
        private const val HI10P_ERROR_MESSAGE =
            "当前视频为 H.264 10-bit (Hi10P) 编码，安卓系统 MediaCodec 硬解/软解均不支持，请在播放器设置中切换为 MPV 内核播放"
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val startupDiagnostics = ExoStartupDiagnostics()
    private val loadedFontCount = AtomicInteger(0)
    private val totalDroppedFrames = AtomicLong(0L)
    private val excludedVideoDecoders = CopyOnWriteArraySet<String>()
    @Volatile
    private var videoDecoderName: String? = null
    @Volatile
    private var audioDecoderName: String? = null
    @Volatile
    private var videoCodecLabel: String = "?"
    @Volatile
    private var rawVideoCodecs: String? = null
    @Volatile
    private var videoFrameRate: Float = Format.NO_VALUE.toFloat()
    @Volatile
    private var selectedVideoFormat: Format? = null
    @Volatile
    private var videoFormatSupportedBySelectedCodec = true
    @Volatile
    private var hasAttemptedSwFallback = false
    @Volatile
    private var hasRenderedFirstFrame = false
    @Volatile
    private var firstFrameReadyElapsedMs = 0L
    @Volatile
    private var videoDiagnosticNote: String? = null
    @Volatile
    private var lastErrorSummary: String? = null
    private var isWatchdogScheduled = false

    private val firstFrameWatchdogRunnable = Runnable {
        isWatchdogScheduled = false
        handleFirstFrameTimeout()
    }

    private val assExtractorsFactory = DefaultExtractorsFactory()
        .withNonBlockingAssMkvSupport(
            subtitleParserFactory = assSubtitleParserFactory,
            assHandler = assHandler,
            dialogueDispatcher = assDialogueDispatcher,
            maxSingleFontBytes = bufferConfig.maxSingleFontBytes,
            maxTotalFontBytes = bufferConfig.maxTotalFontBytes,
            onFontLoaded = {
                loadedFontCount.incrementAndGet()
                mAssOverlayView?.notifyFontsChanged()
            },
            allowEofAttachmentSeekProvider = { startupDiagnostics.shouldAllowEofAttachmentSeek() },
            onEofMetadataSeek = { startupDiagnostics.onEofMetadataSeek() },
            onAttachmentSkipped = { startupDiagnostics.onAttachmentSkipped(it) }
        )

    @Volatile
    private var mSubtitleOffsetUs = 0L

    private val mRenderersFactory: RenderersFactory by lazy {
        AssOffsetRenderersFactory(
            mContext,
            assHandler,
            subtitleOffsetUsProvider = { mSubtitleOffsetUs },
            isAssActiveProvider = { isAssTrackActive },
            onAssTimeUpdate = { mediaTimeUs, force ->
                mAssOverlayView?.requestRender(mediaTimeUs, force)
            },
            excludedVideoDecodersProvider = { excludedVideoDecoders.toSet() }
        )
    }
    private val mTrackSelector: DefaultTrackSelector by lazy { DefaultTrackSelector(mContext) }
    private val mLoadControl: LoadControl by lazy {
        DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                bufferConfig.minBufferMs,
                bufferConfig.maxBufferMs,
                bufferConfig.bufferForPlaybackMs,
                bufferConfig.bufferForPlaybackAfterRebufferMs
            )
            .setTargetBufferBytes(bufferConfig.targetBufferBytes)
            .setPrioritizeTimeOverSizeThresholds(false)
            .build()
    }
    private lateinit var mSpeedPlaybackParameters: PlaybackParameters
    private lateinit var mMediaSourceEventListener: MediaSourceEventListener

    private var subtitleType = SubtitleType.UN_KNOW
    private var mIsPreparing = false
    @Volatile
    private var isAssTrackActive = false
    private var mAssOverlayView: AssSubtitleOverlayView? = null

    private var mDataSourcePath: String? = null
    private var mDataSourceHeaders: Map<String, String>? = null
    private val mExternalSubtitles = mutableListOf<ExternalSubtitleEntry>()
    private var nextExternalSubtitleId = 128
    private var pendingSelectExternalId: String? = null

    // 将 Media3 状态统一转换为播放器控制层状态
    private val playbackStateMapper = ExoPlaybackStateMapper()

    private val trackNameProvider by lazy { DefaultTrackNameProvider(mContext.resources) }

    private val debugAnalyticsListener = object : AnalyticsListener {
        override fun onVideoDecoderInitialized(
            eventTime: AnalyticsListener.EventTime,
            decoderName: String,
            initializedTimestampMs: Long,
            initializationDurationMs: Long
        ) {
            videoDecoderName = decoderName
            selectedVideoFormat?.let { fmt ->
                videoFormatSupportedBySelectedCodec =
                    ExoCodecCapabilityHelper.isFormatSupportedByCodec(fmt, decoderName)
            }
        }

        override fun onAudioDecoderInitialized(
            eventTime: AnalyticsListener.EventTime,
            decoderName: String,
            initializedTimestampMs: Long,
            initializationDurationMs: Long
        ) {
            audioDecoderName = decoderName
        }

        override fun onVideoInputFormatChanged(
            eventTime: AnalyticsListener.EventTime,
            format: Format,
            decoderReuseEvaluation: DecoderReuseEvaluation?
        ) {
            updateVideoFormatMetadata(format)
        }

        override fun onVideoCodecError(
            eventTime: AnalyticsListener.EventTime,
            videoCodecError: Exception
        ) {
            val summary = "${videoCodecError.javaClass.simpleName}: ${videoCodecError.message.orEmpty()}".trim()
            videoDiagnosticNote = summary.take(96)
        }

        override fun onAudioCodecError(
            eventTime: AnalyticsListener.EventTime,
            audioCodecError: Exception
        ) {
            val summary = "A:${audioCodecError.javaClass.simpleName}".trim()
            if (videoDiagnosticNote.isNullOrBlank()) {
                videoDiagnosticNote = summary
            }
        }

        override fun onDroppedVideoFrames(
            eventTime: AnalyticsListener.EventTime,
            droppedFrames: Int,
            elapsedMs: Long
        ) {
            if (droppedFrames > 0) {
                val totalDropped = totalDroppedFrames.addAndGet(droppedFrames.toLong())
                val elapsedSinceReady = if (firstFrameReadyElapsedMs > 0L) {
                    SystemClock.elapsedRealtime() - firstFrameReadyElapsedMs
                } else {
                    0L
                }
                if (!hasAttemptedSwFallback &&
                    elapsedSinceReady in 1L..SEVERE_DROP_CHECK_WINDOW_MS &&
                    this@ExoVideoPlayer::exoplayer.isInitialized
                ) {
                    val isHw = videoDecoderName != null &&
                        !ExoDebugInfoFormatter.isSoftwareDecoder(videoDecoderName)
                    val rendered = exoplayer.videoDecoderCounters?.renderedOutputBufferCount?.toLong() ?: 0L
                    if (ExoCodecCapabilityHelper.shouldFallbackOnSevereFrameDrops(
                            isHardwareDecoder = isHw,
                            formatSupportedByCodec = videoFormatSupportedBySelectedCodec,
                            renderedFrames = rendered,
                            droppedFrames = totalDropped
                        )
                    ) {
                        fallbackToSoftwareVideoDecoder("硬解严重丢帧")
                    }
                }
            }
        }
    }

    override fun initPlayer() {
        // 番剧，字幕优先使用中文，音频优先使用日语
        mTrackSelector.parameters = mTrackSelector.buildUponParameters()
            .setPreferredTextLanguages("zh", "zho", "chi", "zh-Hans", "zh-Hant", "zh-CN", "zh-TW", "chs", "cht")
            .setPreferredAudioLanguages("ja", "jpn", "jap")
            .build()

        val defaultMediaSourceFactory = DefaultMediaSourceFactory(mContext, assExtractorsFactory)
            .setSubtitleParserFactory(assSubtitleParserFactory)

        exoplayer = ExoPlayer.Builder(
            mContext,
            mRenderersFactory,
            defaultMediaSourceFactory,
            mTrackSelector,
            mLoadControl,
            DefaultBandwidthMeter.getSingletonInstance(mContext),
            DefaultAnalyticsCollector(Clock.DEFAULT)
        ).build()

        exoplayer.addAnalyticsListener(debugAnalyticsListener)
        assHandler.init(exoplayer)
        setOptions()

        if (PlayerInitializer.isPrintLog) {
            exoplayer.addAnalyticsListener(
                EventLogger(ExoVideoPlayer::class.java.simpleName)
            )
        }

        initListener()
    }

    override fun bindAssOverlay(overlay: AssSubtitleOverlayView) {
        mAssOverlayView = overlay
        overlay.attachAssHandler(assHandler) { width, height ->
            assHandler.onSurfaceSizeChanged(width, height)
        }
        overlay.setAssActive(isAssTrackActive)
    }

    override fun unbindAssOverlay() {
        mAssOverlayView?.detachAssHandler()
        mAssOverlayView = null
    }

    override fun setDataSource(path: String, headers: Map<String, String>?) {
        if (path.isEmpty()) {
            mPlayerEventListener.onInfo(PlayerConstant.MEDIA_INFO_URL_EMPTY, 0)
            return
        }
        mDataSourcePath = path
        mDataSourceHeaders = headers
        mExternalSubtitles.clear()
        pendingSelectExternalId = null
        resetDiagnosticAndFallbackState()
        assDialogueDispatcher.invalidatePending()
        mMediaSource = buildMediaSource(path, headers)
    }

    private fun buildMediaSource(path: String, headers: Map<String, String>?): MediaSource {
        return ExoMediaSourceHelper.getMediaSource(
            uri = path,
            headers = headers,
            isCache = false,
            extractorsFactory = assExtractorsFactory,
            subtitleParserFactory = assSubtitleParserFactory,
            subtitleConfigurations = mExternalSubtitles.map { it.config },
            transferListener = startupDiagnostics
        )
    }

    override fun setSurface(surface: Surface) {
        exoplayer.setVideoSurface(surface)
    }

    override fun clearSurface(surface: Surface) {
        exoplayer.clearVideoSurface(surface)
    }

    override fun prepareAsync() {
        if (!this::mMediaSource.isInitialized) {
            return
        }
        if (this::mSpeedPlaybackParameters.isInitialized) {
            exoplayer.playbackParameters = mSpeedPlaybackParameters
        }

        mIsPreparing = true
        hasRenderedFirstFrame = false
        cancelFirstFrameWatchdog()
        startupDiagnostics.onPrepareStart(mExternalSubtitles.size)
        mMediaSource.addEventListener(mainHandler, mMediaSourceEventListener)
        exoplayer.setMediaSource(mMediaSource)
        exoplayer.prepare()
    }

    override fun start() {
        exoplayer.playWhenReady = true
    }

    override fun pause() {
        exoplayer.playWhenReady = false
    }

    override fun stop() {
        cancelFirstFrameWatchdog()
        exoplayer.stop()
    }

    override fun reset() {
        cancelFirstFrameWatchdog()
        assDialogueDispatcher.invalidatePending()
        exoplayer.stop()
        exoplayer.clearMediaItems()
        exoplayer.setVideoSurface(null)
        mExternalSubtitles.clear()
        pendingSelectExternalId = null
        resetDiagnosticAndFallbackState()
        isAssTrackActive = false
        mAssOverlayView?.clearFrame()
        mAssOverlayView?.setAssActive(false)
        mIsPreparing = false
        playbackStateMapper.reset()
    }

    override fun release() {
        cancelFirstFrameWatchdog()
        unbindAssOverlay()
        mExternalSubtitles.clear()
        pendingSelectExternalId = null
        isAssTrackActive = false
        mIsPreparing = false
        playbackStateMapper.reset()
        assDialogueDispatcher.shutdown()

        val playerRef = if (this::exoplayer.isInitialized) exoplayer else null
        playerRef?.removeListener(this@ExoVideoPlayer)
        SupervisorScope.IO.launch(Dispatchers.Main) {
            playerRef?.release()
            assHandler.release()
        }
    }

    private fun resetDiagnosticAndFallbackState() {
        cancelFirstFrameWatchdog()
        startupDiagnostics.reset()
        loadedFontCount.set(0)
        totalDroppedFrames.set(0L)
        excludedVideoDecoders.clear()
        videoDecoderName = null
        audioDecoderName = null
        videoCodecLabel = "?"
        rawVideoCodecs = null
        videoFrameRate = Format.NO_VALUE.toFloat()
        selectedVideoFormat = null
        videoFormatSupportedBySelectedCodec = true
        hasAttemptedSwFallback = false
        hasRenderedFirstFrame = false
        firstFrameReadyElapsedMs = 0L
        videoDiagnosticNote = null
        lastErrorSummary = null
    }

    override fun seekTo(timeMs: Long) {
        exoplayer.seekTo(timeMs)
    }

    override fun setSpeed(speed: Float) {
        mSpeedPlaybackParameters = PlaybackParameters(speed)
        exoplayer.playbackParameters = mSpeedPlaybackParameters
    }

    override fun setVolume(leftVolume: Float, rightVolume: Float) {
        exoplayer.volume = (leftVolume + rightVolume) / 2
    }

    override fun setLooping(isLooping: Boolean) {
        exoplayer.repeatMode = if (isLooping) Player.REPEAT_MODE_ALL else Player.REPEAT_MODE_OFF
    }

    override fun setOptions() {
        exoplayer.playWhenReady = true
        mSubtitleOffsetUs = PlayerInitializer.Subtitle.offsetPosition * 1000L
        val savedSpeed = PlayerInitializer.Player.videoSpeed
        if (savedSpeed.isFinite() && savedSpeed > 0f) {
            setSpeed(savedSpeed)
        }
    }

    override fun setSubtitleOffset(offsetMs: Long) {
        mSubtitleOffsetUs = offsetMs * 1000L
        if (isAssTrackActive && this::exoplayer.isInitialized) {
            mAssOverlayView?.requestRender(
                (exoplayer.contentPosition * 1000L + mSubtitleOffsetUs).coerceAtLeast(0L),
                force = true
            )
        }
    }

    override fun isPlaying(): Boolean = exoplayer.isPlaying

    override fun getCurrentPosition() = exoplayer.contentPosition

    override fun getDuration() = exoplayer.duration

    override fun getSpeed(): Float {
        return if (this::mSpeedPlaybackParameters.isInitialized) {
            mSpeedPlaybackParameters.speed
        } else {
            1f
        }
    }

    override fun getVideoSize(): Point {
        val videoSize = exoplayer.videoSize
        val (displayWidth, displayHeight) = ExoVideoDisplaySizeHelper.computeDisplaySize(
            videoSize.width,
            videoSize.height,
            videoSize.pixelWidthHeightRatio
        )
        return Point(displayWidth, displayHeight)
    }

    override fun getBufferedPercentage() = exoplayer.bufferedPercentage

    //not support
    override fun getTcpSpeed(): Long = 0L

    override fun getPlaybackDebugInfo(): String? {
        if (!this::exoplayer.isInitialized) {
            return null
        }
        val videoSize = exoplayer.videoSize
        val fmt = selectedVideoFormat
        val displayW = if (videoSize.width > 0) videoSize.width else (fmt?.width?.takeIf { it > 0 } ?: 0)
        val displayH = if (videoSize.height > 0) videoSize.height else (fmt?.height?.takeIf { it > 0 } ?: 0)
        val bufferAheadMs = (exoplayer.bufferedPosition - exoplayer.contentPosition).coerceAtLeast(0L)
        val (assW, assH) = mAssOverlayView?.getRenderSize() ?: (0 to 0)
        val stateLabel = ExoDebugInfoFormatter.formatStateLabel(
            playbackState = exoplayer.playbackState,
            isPreparing = mIsPreparing,
            isPlaying = exoplayer.isPlaying,
            hasError = lastErrorSummary != null || exoplayer.playerError != null
        )
        val startupNote = startupDiagnostics.formatLiveOrStartupDiagnostic(
            isPreparing = mIsPreparing,
            playbackState = exoplayer.playbackState
        )
        val noteParts = listOfNotNull(
            videoDiagnosticNote?.takeIf { it.isNotBlank() },
            lastErrorSummary?.takeIf { it.isNotBlank() },
            startupNote?.takeIf { it.isNotBlank() }
        ).distinct()
        val note = noteParts.joinToString("\n").ifBlank { null }
        return ExoDebugInfoFormatter.format(
            codecLabel = videoCodecLabel,
            videoDecoderName = videoDecoderName,
            videoWidth = displayW,
            videoHeight = displayH,
            droppedFrames = totalDroppedFrames.get(),
            audioDecoderName = audioDecoderName,
            bufferAheadMs = bufferAheadMs,
            assWidth = assW,
            assHeight = assH,
            fontCount = loadedFontCount.get(),
            playbackStateLabel = stateLabel,
            rawVideoCodecs = rawVideoCodecs,
            videoFrameRate = videoFrameRate,
            diagnosticNote = note,
            subtitleTrackSummary = startupDiagnostics.getSubtitleTrackSummary()
        )
    }

    override fun supportAddTrack(type: TrackType): Boolean {
        return type == TrackType.SUBTITLE
    }

    override fun addTrack(track: VideoTrackBean): Boolean {
        if (track.type != TrackType.SUBTITLE) {
            return false
        }
        val subtitlePath = track.type.getSubtitle(track.trackResource)
        if (subtitlePath.isNullOrEmpty()) {
            return false
        }
        if (mExternalSubtitles.any { it.path == subtitlePath }) {
            return false
        }
        val sourcePath = mDataSourcePath ?: return false
        val id = (nextExternalSubtitleId++).toString()
        val config = ExoExternalSubtitleHelper.buildConfiguration(
            context = mContext,
            pathOrUrl = subtitlePath,
            id = id,
            label = track.name,
            selectedByDefault = true
        ) ?: return false

        mExternalSubtitles.add(ExternalSubtitleEntry(subtitlePath, config))
        mMediaSource = buildMediaSource(sourcePath, mDataSourceHeaders)
        pendingSelectExternalId = id

        if (this::exoplayer.isInitialized && exoplayer.playbackState != Player.STATE_IDLE) {
            val savedPosition = exoplayer.currentPosition.coerceAtLeast(0L)
            val wasPlayWhenReady = exoplayer.playWhenReady
            assDialogueDispatcher.invalidatePending()
            startupDiagnostics.onPrepareStart(mExternalSubtitles.size)
            mMediaSource.addEventListener(Handler(Looper.getMainLooper()), mMediaSourceEventListener)
            exoplayer.setMediaSource(mMediaSource, if (savedPosition > 0L) savedPosition else C.TIME_UNSET)
            exoplayer.prepare()
            if (this::mSpeedPlaybackParameters.isInitialized) {
                exoplayer.playbackParameters = mSpeedPlaybackParameters
            }
            exoplayer.playWhenReady = wasPlayWhenReady
        }
        return true
    }

    override fun getTracks(type: TrackType): List<VideoTrackBean> {
        val exoTrackType = getExoTrackType(type) ?: return emptyList()

        return exoplayer.currentTracks.groups.flatMapIndexed { groupIndex: Int, group: Tracks.Group ->
            if (group.type != exoTrackType) {
                return@flatMapIndexed emptyList()
            }
            mapByLength(group.length) { trackIndex ->
                val trackFormat = group.getTrackFormat(trackIndex)
                val name = trackNameProvider.getTrackName(trackFormat)
                val selected = group.isTrackSelected(trackIndex)
                val id = "$groupIndex-$trackIndex"
                VideoTrackBean.internal(id, name, type, selected)
            }
        }
    }

    override fun selectTrack(track: VideoTrackBean) {
        val exoTrackType = getExoTrackType(track.type) ?: return

        val trackIds = track.id?.split("-") ?: return
        val groupIndex = trackIds.getOrNull(0)?.toIntOrNull() ?: return
        val trackIndex = trackIds.getOrNull(1)?.toIntOrNull() ?: return

        val override = exoplayer.currentTracks.groups.getOrNull(groupIndex)?.let {
            TrackSelectionOverride(it.mediaTrackGroup, trackIndex)
        } ?: return

        mTrackSelector.parameters = mTrackSelector.buildUponParameters()
            .setTrackTypeDisabled(exoTrackType, false)
            .clearOverridesOfType(exoTrackType)
            .addOverride(override)
            .build()
    }

    override fun deselectTrack(type: TrackType) {
        val exoTrackType = getExoTrackType(type) ?: return
        mTrackSelector.parameters = mTrackSelector.buildUponParameters()
            .clearOverridesOfType(exoTrackType)
            .setTrackTypeDisabled(exoTrackType, true)
            .build()
        if (type == TrackType.SUBTITLE) {
            isAssTrackActive = false
            mAssOverlayView?.setAssActive(false)
            mPlayerEventListener.onSubtitleTextOutput(MixedSubtitle.fromText(""))
            mPlayerEventListener.onSubtitleTextOutput(MixedSubtitle.fromBitmap(emptyList()))
        }
    }

    private fun getExoTrackType(type: TrackType): Int? {
        return when (type) {
            TrackType.AUDIO -> C.TRACK_TYPE_AUDIO
            TrackType.SUBTITLE -> C.TRACK_TYPE_TEXT
            else -> null
        }
    }

    override fun onVideoSizeChanged(videoSize: VideoSize) {
        if (videoSize.width > 0 && videoSize.height > 0) {
            assHandler.setVideoSize(videoSize.width, videoSize.height)
            assHandler.render?.setStorageSize(videoSize.width, videoSize.height)
        }
        val (displayWidth, displayHeight) = ExoVideoDisplaySizeHelper.computeDisplaySize(
            videoSize.width,
            videoSize.height,
            videoSize.pixelWidthHeightRatio
        )
        mPlayerEventListener.onVideoSizeChange(displayWidth, displayHeight)
        if (videoSize.unappliedRotationDegrees > 0) {
            mPlayerEventListener.onInfo(
                PlayerConstant.MEDIA_INFO_VIDEO_ROTATION_CHANGED,
                videoSize.unappliedRotationDegrees
            )
        }
    }

    override fun onRenderedFirstFrame() {
        hasRenderedFirstFrame = true
        if (firstFrameReadyElapsedMs == 0L) {
            firstFrameReadyElapsedMs = SystemClock.elapsedRealtime()
        }
        startupDiagnostics.onFirstFrameRendered()
        cancelFirstFrameWatchdog()
        if (mIsPreparing) {
            finishPreparingAndDispatch()
        } else {
            dispatchPlaybackState(exoplayer)
        }
    }

    override fun onEvents(player: Player, events: Player.Events) {
        if (events.contains(Player.EVENT_TIMELINE_CHANGED)) {
            startupDiagnostics.onSeekableUpdated(player.isCurrentMediaItemSeekable)
        }
        if (player.playbackState == Player.STATE_READY) {
            startupDiagnostics.onStateReady()
        }
        if (mIsPreparing) {
            if (player.playbackState == Player.STATE_ENDED) {
                cancelFirstFrameWatchdog()
                mIsPreparing = false
                mPlayerEventListener.onCompletion()
                return
            }
            if (player.playbackState == Player.STATE_READY) {
                if (!hasSelectedVideoTrack(player.currentTracks)) {
                    cancelFirstFrameWatchdog()
                    finishPreparingAndDispatch()
                } else if (player.playWhenReady) {
                    scheduleFirstFrameWatchdog()
                } else {
                    cancelFirstFrameWatchdog()
                }
            } else {
                cancelFirstFrameWatchdog()
            }
            return
        }

        // 播放自然结束只在状态真实切换时通知一次
        if (events.contains(Player.EVENT_PLAYBACK_STATE_CHANGED) &&
            player.playbackState == Player.STATE_ENDED
        ) {
            mPlayerEventListener.onCompletion()
            return
        }

        val hasPlaybackStateEvent = events.contains(Player.EVENT_PLAYBACK_STATE_CHANGED) ||
            events.contains(Player.EVENT_PLAY_WHEN_READY_CHANGED) ||
            events.contains(Player.EVENT_PLAYBACK_SUPPRESSION_REASON_CHANGED) ||
            events.contains(Player.EVENT_IS_PLAYING_CHANGED)
        // 轨道、画面尺寸等事件不会改变控制层播放状态
        if (!hasPlaybackStateEvent) {
            return
        }
        dispatchPlaybackState(player)
    }

    override fun onTracksChanged(tracks: Tracks) {
        subtitleType = SubtitleType.UN_KNOW

        startupDiagnostics.onTracksReady(
            subtitleSummary = ExoStartupDiagnostics.summarizeTextTracks(tracks),
            seekable = if (this::exoplayer.isInitialized) exoplayer.isCurrentMediaItemSeekable else null
        )

        // Capture selected video track format early so debug HUD and Hi10P checks work before first frame.
        findSelectedVideoFormat(tracks)?.let { fmt ->
            updateVideoFormatMetadata(fmt)
        }

        // If an external subtitle was just added, auto-select it once Media3 exposes the track.
        val pendingId = pendingSelectExternalId
        if (pendingId != null) {
            val match = findTrackByFormatId(tracks, C.TRACK_TYPE_TEXT, pendingId)
            if (match != null) {
                pendingSelectExternalId = null
                val (group, trackIndex) = match
                val alreadySelected = group.isTrackSelected(trackIndex)
                mTrackSelector.parameters = mTrackSelector.buildUponParameters()
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                    .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                    .addOverride(TrackSelectionOverride(group.mediaTrackGroup, trackIndex))
                    .build()
                if (!alreadySelected) {
                    return
                }
            }
        }

        val assActive = tracks.groups.any { group ->
            group.type == C.TRACK_TYPE_TEXT && group.isSelected &&
                (0 until group.length).any { index ->
                    val format = group.getTrackFormat(index)
                    group.isTrackSelected(index) &&
                        (format.sampleMimeType == MimeTypes.TEXT_SSA || format.codecs == MimeTypes.TEXT_SSA)
                }
        }
        isAssTrackActive = assActive
        mAssOverlayView?.setAssActive(assActive)
        if (assActive) {
            if (this::exoplayer.isInitialized &&
                exoplayer.videoSize.width > 0 &&
                exoplayer.videoSize.height > 0
            ) {
                assHandler.render?.setStorageSize(
                    exoplayer.videoSize.width,
                    exoplayer.videoSize.height
                )
            }
            if (this::exoplayer.isInitialized) {
                mAssOverlayView?.requestRender(
                    (exoplayer.contentPosition * 1000L + mSubtitleOffsetUs).coerceAtLeast(0L),
                    force = true
                )
            }
            mPlayerEventListener.onSubtitleTextOutput(MixedSubtitle.fromText(""))
            mPlayerEventListener.onSubtitleTextOutput(MixedSubtitle.fromBitmap(emptyList()))
        }
    }

    private fun updateVideoFormatMetadata(format: Format) {
        selectedVideoFormat = format
        rawVideoCodecs = format.codecs
        videoFrameRate = format.frameRate
        videoCodecLabel = ExoDebugInfoFormatter.formatCodecLabel(
            sampleMimeType = format.sampleMimeType,
            codecs = format.codecs,
            lumaBitdepth = format.colorInfo?.lumaBitdepth ?: Format.NO_VALUE
        )
        videoDecoderName?.let { dec ->
            videoFormatSupportedBySelectedCodec =
                ExoCodecCapabilityHelper.isFormatSupportedByCodec(format, dec)
        }
    }

    private fun findSelectedVideoFormat(tracks: Tracks): Format? {
        for (group in tracks.groups) {
            if (group.type == C.TRACK_TYPE_VIDEO && group.isSelected) {
                for (index in 0 until group.length) {
                    if (group.isTrackSelected(index)) {
                        return group.getTrackFormat(index)
                    }
                }
            }
        }
        return null
    }

    private fun hasSelectedVideoTrack(tracks: Tracks): Boolean {
        return findSelectedVideoFormat(tracks) != null
    }

    private fun isCurrentVideoUnsupportedHi10P(): Boolean {
        val fmt = selectedVideoFormat ?: return false
        val lumaBitdepth = fmt.colorInfo?.lumaBitdepth ?: Format.NO_VALUE
        val isTenBitAvc = ExoCodecCapabilityHelper.isUnsupportedTenBitAvcProfile(
            sampleMimeType = fmt.sampleMimeType,
            codecs = fmt.codecs,
            lumaBitdepth = lumaBitdepth
        )
        return isTenBitAvc && !ExoCodecCapabilityHelper.hasAnyFunctionallySupportingDecoder(fmt)
    }

    private fun isVideoDecodingFailure(error: PlaybackException): Boolean {
        val isDecoderError = error.errorCode == PlaybackException.ERROR_CODE_DECODER_INIT_FAILED ||
            error.errorCode == PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED ||
            error.errorCode == PlaybackException.ERROR_CODE_DECODING_FAILED ||
            error.errorCode == PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES ||
            error.errorCode == PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED
        if (!isDecoderError) {
            return false
        }
        if (error is ExoPlaybackException) {
            val formatMime = error.rendererFormat?.sampleMimeType
            if (formatMime != null) {
                return MimeTypes.isVideo(formatMime)
            }
            if (error.rendererName?.contains("Video", ignoreCase = true) == true) {
                return true
            }
            if (error.rendererFormatSupport != C.FORMAT_HANDLED && error.rendererFormat == null) {
                return false
            }
        }
        val msg = error.message.orEmpty()
        return msg.contains("video", ignoreCase = true) ||
            msg.contains("avc", ignoreCase = true) ||
            msg.contains("hevc", ignoreCase = true) ||
            msg.contains("vp9", ignoreCase = true) ||
            msg.contains("av1", ignoreCase = true)
    }

    private fun scheduleFirstFrameWatchdog() {
        if (isWatchdogScheduled || hasRenderedFirstFrame) {
            return
        }
        isWatchdogScheduled = true
        mainHandler.postDelayed(firstFrameWatchdogRunnable, FIRST_FRAME_WATCHDOG_MS)
    }

    private fun cancelFirstFrameWatchdog() {
        if (isWatchdogScheduled) {
            isWatchdogScheduled = false
        }
        mainHandler.removeCallbacks(firstFrameWatchdogRunnable)
    }

    private fun handleFirstFrameTimeout() {
        if (!mIsPreparing || hasRenderedFirstFrame || !this::exoplayer.isInitialized) {
            return
        }
        if (exoplayer.playbackState != Player.STATE_READY || !exoplayer.playWhenReady) {
            return
        }
        if (isCurrentVideoUnsupportedHi10P()) {
            lastErrorSummary = "H.264 10-bit (Hi10P) 系统 MediaCodec 不支持"
            mIsPreparing = false
            exoplayer.stop()
            mPlayerEventListener.onError(IllegalStateException(HI10P_ERROR_MESSAGE))
            return
        }
        val currentDec = videoDecoderName
        val isHwOrUninit = currentDec == null || !ExoDebugInfoFormatter.isSoftwareDecoder(currentDec)
        if (isHwOrUninit && fallbackToSoftwareVideoDecoder("首帧超时")) {
            return
        }
        finishPreparingAndDispatch()
    }

    private fun finishPreparingAndDispatch() {
        if (!mIsPreparing) {
            return
        }
        mIsPreparing = false
        mPlayerEventListener.onPrepared()
        if (this::exoplayer.isInitialized) {
            dispatchPlaybackState(exoplayer)
        }
    }

    private fun fallbackToSoftwareVideoDecoder(reason: String): Boolean {
        if (hasAttemptedSwFallback || !this::exoplayer.isInitialized || !this::mMediaSource.isInitialized) {
            return false
        }
        val videoMime = selectedVideoFormat?.sampleMimeType ?: MimeTypes.VIDEO_H264
        val currentDec = videoDecoderName
        if (currentDec != null && !ExoDebugInfoFormatter.isSoftwareDecoder(currentDec)) {
            excludedVideoDecoders.add(currentDec.lowercase(Locale.US))
        } else {
            ExoCodecCapabilityHelper.getHardwareDecoderNames(videoMime).forEach { hwName ->
                excludedVideoDecoders.add(hwName.lowercase(Locale.US))
            }
        }
        if (!ExoCodecCapabilityHelper.hasSoftwareDecoderCandidate(videoMime, excludedVideoDecoders)) {
            return false
        }

        hasAttemptedSwFallback = true
        videoDiagnosticNote = "$reason->已切软解"
        cancelFirstFrameWatchdog()
        val savedPosition = exoplayer.currentPosition.coerceAtLeast(0L)
        val wasPlayWhenReady = exoplayer.playWhenReady
        videoDecoderName = null
        hasRenderedFirstFrame = false
        firstFrameReadyElapsedMs = 0L
        totalDroppedFrames.set(0L)
        playbackStateMapper.reset()
        mIsPreparing = true

        exoplayer.stop()
        startupDiagnostics.onPrepareStart(mExternalSubtitles.size)
        exoplayer.setMediaSource(mMediaSource, if (savedPosition > 0L) savedPosition else C.TIME_UNSET)
        exoplayer.prepare()
        if (this::mSpeedPlaybackParameters.isInitialized) {
            exoplayer.playbackParameters = mSpeedPlaybackParameters
        }
        exoplayer.playWhenReady = wasPlayWhenReady
        return true
    }

    private fun findTrackByFormatId(
        tracks: Tracks,
        trackType: Int,
        targetId: String
    ): Pair<Tracks.Group, Int>? {
        for (group in tracks.groups) {
            if (group.type != trackType) continue
            for (index in 0 until group.length) {
                val formatId = group.getTrackFormat(index).id ?: continue
                if (formatId == targetId || formatId.substringAfter(":") == targetId) {
                    return group to index
                }
            }
        }
        return null
    }

    override fun onPlayerError(error: PlaybackException) {
        super.onPlayerError(error)
        cancelFirstFrameWatchdog()
        lastErrorSummary = "${error.errorCodeName}: ${error.cause?.javaClass?.simpleName ?: error.message.orEmpty()}".take(120)
        if (isVideoDecodingFailure(error)) {
            if (isCurrentVideoUnsupportedHi10P()) {
                lastErrorSummary = "H.264 10-bit (Hi10P) 系统 MediaCodec 不支持"
                mIsPreparing = false
                mPlayerEventListener.onError(IllegalStateException(HI10P_ERROR_MESSAGE, error))
                return
            }
            if (!hasAttemptedSwFallback && fallbackToSoftwareVideoDecoder("硬解报错")) {
                return
            }
        }
        mIsPreparing = false
        mPlayerEventListener.onError(error)
    }

    override fun onCues(cueGroup: CueGroup) {
        super.onCues(cueGroup)
        val cues = cueGroup.cues
        if (isAssTrackActive && cues.isEmpty()) {
            return
        }
        if (subtitleType == SubtitleType.UN_KNOW && cues.isEmpty()) {
            return
        }

        // 字幕类型仅在第一次输出时初始化
        if (subtitleType == SubtitleType.UN_KNOW) {
            subtitleType = if (cues[0].bitmap != null) {
                SubtitleType.BITMAP
            } else {
                SubtitleType.TEXT
            }
        }

        if (subtitleType == SubtitleType.BITMAP) {
            // 以图片输出字幕
            mPlayerEventListener.onSubtitleTextOutput(MixedSubtitle.fromBitmap(cues))
        } else {
            // 以文字输出字幕
            val textBuilder = StringBuilder()
            for (cue in cues) {
                val text = cue.text ?: continue
                textBuilder.append(text).append("\n")
            }
            val subtitleText = if (textBuilder.isNotEmpty()) {
                textBuilder.substring(0, textBuilder.length - 1)
            } else {
                ""
            }
            mPlayerEventListener.onSubtitleTextOutput(
                MixedSubtitle.fromText(subtitleText)
            )
        }
    }

    /**
     * 将 Media3 当前状态同步到播放器控制层。
     *
     * @param player 提供最新聚合状态的 Media3 播放器
     */
    private fun dispatchPlaybackState(player: Player) {
        val playState = playbackStateMapper.map(
            playbackState = player.playbackState,
            isPlaying = player.isPlaying
        ) ?: return
        mPlayerEventListener.onPlayStateChanged(playState)
    }

    private fun initListener() {
        mMediaSourceEventListener = object : MediaSourceEventListener {
            override fun onLoadStarted(
                windowIndex: Int,
                mediaPeriodId: MediaSource.MediaPeriodId?,
                loadEventInfo: LoadEventInfo,
                mediaLoadData: MediaLoadData,
                retryCount: Int
            ) {
                super.onLoadStarted(windowIndex, mediaPeriodId, loadEventInfo, mediaLoadData, retryCount)
                if (retryCount > 0) {
                    startupDiagnostics.onLoadStartedRetry(retryCount)
                }
            }

            override fun onLoadError(
                windowIndex: Int,
                mediaPeriodId: MediaSource.MediaPeriodId?,
                loadEventInfo: LoadEventInfo,
                mediaLoadData: MediaLoadData,
                error: IOException,
                wasCanceled: Boolean
            ) {
                super.onLoadError(windowIndex, mediaPeriodId, loadEventInfo, mediaLoadData, error, wasCanceled)
                if (!wasCanceled) {
                    startupDiagnostics.onLoadError(error)
                }
            }
        }
        exoplayer.addListener(this)
    }
}
