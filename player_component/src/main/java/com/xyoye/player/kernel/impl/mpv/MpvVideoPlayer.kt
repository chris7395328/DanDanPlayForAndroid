package com.xyoye.player.kernel.impl.mpv

import android.content.Context
import android.graphics.Point
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.view.Surface
import com.xyoye.common_component.utils.SupervisorScope
import com.xyoye.data_component.bean.VideoTrackBean
import com.xyoye.data_component.enums.MpvVideoOutput
import com.xyoye.data_component.enums.TrackType
import com.xyoye.data_component.enums.VideoScreenScale
import com.xyoye.player.info.PlayerInitializer
import com.xyoye.player.kernel.inter.AbstractVideoPlayer
import com.xyoye.player.utils.PlayerConstant
import com.xyoye.player.utils.VideoLog
import dev.jdtech.mpv.MPVLib
import kotlinx.coroutines.launch
import java.io.File

/**
 * High-performance MPV playback kernel powered by dev.jdtech.mpv:libmpv:1.1.0.
 *
 * Uses libass + Fontconfig for faithful ASS/SSA effects subtitle rendering while
 * rendering directly to a full-bleed SurfaceView so Danmaku overlays stay smooth.
 */
class MpvVideoPlayer(private val mContext: Context) : AbstractVideoPlayer() {

    companion object {
        private const val TAG = "MpvVideoPlayer"
        private const val DEFAULT_SLANG = "zh,chi,zho,chs,cht,zh-Hans,zh-Hant,zh-CN,zh-TW,sc,tc"
        private const val DEFAULT_ALANG = "jpn,ja,jp,zh,chi,zho"
    }

    private data class PendingExternalTrack(
        val type: TrackType,
        val path: String,
        val displayTitle: String
    )

    private val mainHandler = Handler(Looper.getMainLooper())
    private val stateTracker = MpvPlaybackStateTracker()
    private val surfaceLock = Any()
    private val trackLock = Any()

    @Volatile
    private var mpv: MPVLib? = null

    @Volatile
    private var isInitialized = false

    @Volatile
    private var isFileLoaded = false

    @Volatile
    private var mediaGeneration = 0

    @Volatile
    private var configuredVo = MpvVideoOutput.GPU.value

    @Volatile
    private var currentSurface: Surface? = null

    @Volatile
    private var surfaceWidth = 0

    @Volatile
    private var surfaceHeight = 0

    @Volatile
    private var isVideoDisabledForBackground = false

    @Volatile
    private var currentScreenScale = PlayerInitializer.screenScale

    @Volatile
    private var currentVideoRotation = 0

    @Volatile
    private var currentLooping = false

    @Volatile
    private var currentSpeed = PlayerInitializer.Player.videoSpeed.takeIf { it.isFinite() && it > 0f } ?: 1.0f

    @Volatile
    private var currentVolumePercent = 100.0

    @Volatile
    private var currentPositionMs = 0L

    @Volatile
    private var currentDurationMs = 0L

    @Volatile
    private var demuxerCacheTimeSec = 0.0

    @Volatile
    private var bufferedPercent = 0

    @Volatile
    private var tcpSpeed = 0L

    @Volatile
    private var videoWidth = 0

    @Volatile
    private var videoHeight = 0

    @Volatile
    private var cachedSubtitleTracks: List<VideoTrackBean> = emptyList()

    @Volatile
    private var cachedAudioTracks: List<VideoTrackBean> = emptyList()

    @Volatile
    private var dataSourcePath: String = ""

    @Volatile
    private var dataSourceHeaders: Map<String, String>? = null

    @Volatile
    private var lastErrorLog: String? = null

    private val pendingExternalTracks = mutableListOf<PendingExternalTrack>()
    private val attachedExternalPaths = mutableSetOf<String>()

    private val eventObserver = object : MPVLib.EventObserver {
        override fun event(eventId: Int) {
            if (stateTracker.isReleased) {
                return
            }
            when (eventId) {
                MPVLib.MpvEvent.MPV_EVENT_FILE_LOADED -> {
                    isFileLoaded = true
                    flushPendingExternalTracks(mediaGeneration)
                    applyCurrentSubtitleOffset()
                    refreshCachedTracks()
                    dispatchActions(stateTracker.onFileLoaded())
                }

                MPVLib.MpvEvent.MPV_EVENT_PLAYBACK_RESTART -> {
                    dispatchActions(stateTracker.onPlaybackRestart())
                }

                MPVLib.MpvEvent.MPV_EVENT_VIDEO_RECONFIG -> {
                    refreshVideoSize()
                }

                MPVLib.MpvEvent.MPV_EVENT_SHUTDOWN -> {
                    isFileLoaded = false
                }
            }
        }

        override fun eventEndFile(reason: Int, error: Int) {
            if (stateTracker.isReleased) {
                return
            }
            isFileLoaded = false
            dispatchActions(stateTracker.onEndFile(reason, error))
        }

        override fun eventProperty(property: String, value: Long) {
            if (stateTracker.isReleased) {
                return
            }
            when (property) {
                "cache-speed" -> tcpSpeed = value.coerceAtLeast(0L)
                "dwidth", "video-params/w" -> {
                    if (value > 0L) {
                        val w = value.toInt()
                        if (w != videoWidth) {
                            videoWidth = w
                            notifyVideoSizeIfValid()
                        }
                    }
                }

                "dheight", "video-params/h" -> {
                    if (value > 0L) {
                        val h = value.toInt()
                        if (h != videoHeight) {
                            videoHeight = h
                            notifyVideoSizeIfValid()
                        }
                    }
                }

                "track-list/count" -> refreshCachedTracks()
            }
        }

        override fun eventProperty(property: String, value: Double) {
            if (stateTracker.isReleased) {
                return
            }
            when (property) {
                "time-pos" -> {
                    if (value >= 0.0) {
                        currentPositionMs = (value * 1000.0).toLong()
                    }
                }

                "duration" -> {
                    if (value > 0.0) {
                        currentDurationMs = (value * 1000.0).toLong()
                        updateBufferedPercent()
                    }
                }

                "demuxer-cache-time" -> {
                    demuxerCacheTimeSec = value.coerceAtLeast(0.0)
                    updateBufferedPercent()
                }

                "speed" -> {
                    if (value > 0.0) {
                        currentSpeed = value.toFloat()
                    }
                }
            }
        }

        override fun eventProperty(property: String, value: Boolean) {
            if (stateTracker.isReleased) {
                return
            }
            when (property) {
                "pause" -> dispatchActions(stateTracker.onPauseChanged(value))
                "paused-for-cache" -> dispatchActions(stateTracker.onBufferingChanged(value))
            }
        }

        override fun eventProperty(property: String, value: String) {
            if (stateTracker.isReleased) {
                return
            }
            when (property) {
                "sid", "aid" -> refreshCachedTracks()
            }
        }
    }

    private val logObserver = object : MPVLib.LogObserver {
        override fun logMessage(prefix: String, level: Int, text: String) {
            if (stateTracker.isReleased) {
                return
            }
            val cleanText = text.trimEnd()
            val msg = "$TAG [$prefix] $cleanText"
            if (level <= MPVLib.MpvLogLevel.MPV_LOG_LEVEL_ERROR) {
                if (cleanText.isNotBlank()) {
                    lastErrorLog = "[$prefix] ${cleanText.trim()}"
                }
                VideoLog.e(msg)
            } else {
                VideoLog.d(msg)
            }
        }
    }

    override fun initPlayer() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) {
            VideoLog.e("$TAG--initPlayer--> MPV requires Android 7.0 (API 24) or higher")
            postToMain {
                mPlayerEventListener.onError(
                    UnsupportedOperationException("MPV 内核需要 Android 7.0 及以上系统")
                )
            }
            return
        }

        val instance = try {
            MPVLib.create(mContext)
        } catch (t: Throwable) {
            VideoLog.e("$TAG--initPlayer--> Failed to create MPVLib: ${t.message}")
            postToMain { mPlayerEventListener.onError(RuntimeException("MPV 初始化失败", t)) }
            return
        }

        if (instance == null) {
            val error = MPVLib.getLoadError()
            VideoLog.e("$TAG--initPlayer--> MPVLib.create returned null: ${error?.message}")
            postToMain {
                mPlayerEventListener.onError(
                    RuntimeException("MPV 原生库加载失败", error)
                )
            }
            return
        }

        mpv = instance
        setOptions()
        instance.addObserver(eventObserver)
        // Always capture error logs so playback error dialogs can report the real root cause.
        instance.addLogObserver(logObserver)
        instance.requestLogMessages(if (PlayerInitializer.isPrintLog) "warn" else "error")

        try {
            instance.init()
            isInitialized = true
        } catch (t: Throwable) {
            VideoLog.e("$TAG--initPlayer--> mpv.init failed: ${t.message}")
            mpv = null
            instance.removeObserver(eventObserver)
            instance.removeLogObserver(logObserver)
            instance.destroy()
            postToMain { mPlayerEventListener.onError(RuntimeException("MPV 启动失败", t)) }
            return
        }

        registerObservedProperties(instance)
        updateSubtitleStyle()
        applyCurrentSubtitleOffset()
    }

    override fun setOptions() {
        val instance = mpv ?: return
        val fontConfig = MpvSubtitleHelper.prepareFontConfig(mContext)
        configuredVo = PlayerInitializer.Player.mpvVideoOutput.value

        // Core & config isolation
        instance.setOptionString("config", "no")
        instance.setOptionString("config-dir", fontConfig.configDir.absolutePath)
        instance.setOptionString("gpu-shader-cache-dir", mContext.cacheDir.absolutePath)
        instance.setOptionString("icc-cache-dir", mContext.cacheDir.absolutePath)

        // Start with vo=null until a valid Surface is attached to avoid EGL init errors.
        instance.setOptionString("vo", "null")
        instance.setOptionString("gpu-context", "android")
        instance.setOptionString("opengl-es", "yes")

        val is64Bit = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) Process.is64Bit() else false

        // Hardware decoding (32-bit AUTO_COPY prefers mediacodec-copy for Android TV stability)
        instance.setOptionString(
            "hwdec",
            MpvOptionHelper.resolveHwDec(PlayerInitializer.Player.mpvHwDec, is64Bit)
        )
        instance.setOptionString("hwdec-codecs", "all")
        instance.setOptionString("hwdec-software-fallback", "2")
        instance.setOptionString("vd-lavc-threads", "0")
        instance.setOptionString("vd-lavc-fast", "yes")

        // Fast scaling defaults for vo=gpu to minimize frame time & keep Danmaku smooth
        if (configuredVo == MpvVideoOutput.GPU.value) {
            instance.setOptionString("scale", "bilinear")
            instance.setOptionString("dscale", "bilinear")
            instance.setOptionString("cscale", "bilinear")
            instance.setOptionString("dither-depth", "no")
            instance.setOptionString("deband", "no")
            instance.setOptionString("correct-downscaling", "no")
        }

        // Audio output
        instance.setOptionString("ao", PlayerInitializer.Player.mpvAudioOutput.value)

        // Embedded player lifecycle
        instance.setOptionString("keep-open", "no")
        instance.setOptionString("idle", "yes")
        instance.setOptionString("force-window", "no")
        instance.setOptionString("osc", "no")
        instance.setOptionString("osd-level", "0")
        instance.setOptionString("input-default-bindings", "no")
        instance.setOptionString("input-vo-keyboard", "no")
        instance.setOptionString("save-position-on-quit", "no")
        instance.setOptionString("ytdl", "no")

        // Network & WebDAV caching: use FFmpeg stream_lavf instead of mpv 0.42's stream_curl
        // to avoid regressions on Android WebDAV/HTTPS (unescaped URLs, retries, mbedTLS CA options).
        val (maxBytes, maxBackBytes) = MpvOptionHelper.resolveDemuxerCacheLimits(is64Bit)
        instance.setOptionString("curl-enabled", "no")
        instance.setOptionString("cache", "yes")
        instance.setOptionString("demuxer-max-bytes", maxBytes)
        instance.setOptionString("demuxer-max-back-bytes", maxBackBytes)
        instance.setOptionString("demuxer-readahead-secs", "20")
        instance.setOptionString("network-timeout", "30")
        instance.setOptionString("tls-verify", "no")

        // ASS/SSA effects subtitle rendering via libass + Fontconfig
        instance.setOptionString("sub-ass", "yes")
        instance.setOptionString("embeddedfonts", "yes")
        instance.setOptionString("sub-font-provider", "fontconfig")
        instance.setOptionString("sub-fonts-dir", fontConfig.customFontsDir.absolutePath)
        instance.setOptionString("sub-font", "sans-serif")
        instance.setOptionString("sub-ass-override", PlayerInitializer.Player.mpvAssOverride.value)
        instance.setOptionString("sub-ass-force-margins", "no")
        instance.setOptionString("sub-use-margins", "yes")
        instance.setOptionString("sub-fix-timing", "no")
        instance.setOptionString("sub-ass-vsfilter-aspect-compat", "yes")
        instance.setOptionString("blend-subtitles", "no")
        instance.setOptionString("demuxer-mkv-subtitle-preroll", "yes")

        // External subtitle discovery is managed by DanDanPlay's StorageVideoSourceFactory
        instance.setOptionString("sub-auto", "no")
        instance.setOptionString("slang", DEFAULT_SLANG)
        instance.setOptionString("alang", DEFAULT_ALANG)
    }

    private fun registerObservedProperties(instance: MPVLib) {
        instance.observeProperty("time-pos", MPVLib.MpvFormat.MPV_FORMAT_DOUBLE)
        instance.observeProperty("duration", MPVLib.MpvFormat.MPV_FORMAT_DOUBLE)
        instance.observeProperty("pause", MPVLib.MpvFormat.MPV_FORMAT_FLAG)
        instance.observeProperty("paused-for-cache", MPVLib.MpvFormat.MPV_FORMAT_FLAG)
        instance.observeProperty("demuxer-cache-time", MPVLib.MpvFormat.MPV_FORMAT_DOUBLE)
        instance.observeProperty("cache-speed", MPVLib.MpvFormat.MPV_FORMAT_INT64)
        instance.observeProperty("speed", MPVLib.MpvFormat.MPV_FORMAT_DOUBLE)
        instance.observeProperty("dwidth", MPVLib.MpvFormat.MPV_FORMAT_INT64)
        instance.observeProperty("dheight", MPVLib.MpvFormat.MPV_FORMAT_INT64)
        instance.observeProperty("video-params/w", MPVLib.MpvFormat.MPV_FORMAT_INT64)
        instance.observeProperty("video-params/h", MPVLib.MpvFormat.MPV_FORMAT_INT64)
        instance.observeProperty("track-list/count", MPVLib.MpvFormat.MPV_FORMAT_INT64)
        instance.observeProperty("sid", MPVLib.MpvFormat.MPV_FORMAT_STRING)
        instance.observeProperty("aid", MPVLib.MpvFormat.MPV_FORMAT_STRING)
    }

    override fun setDataSource(path: String, headers: Map<String, String>?) {
        if (path.isEmpty()) {
            mPlayerEventListener.onInfo(PlayerConstant.MEDIA_INFO_URL_EMPTY, 0)
            return
        }
        dataSourcePath = path
        dataSourceHeaders = headers?.toMap()
        synchronized(trackLock) {
            pendingExternalTracks.clear()
            attachedExternalPaths.clear()
            cachedSubtitleTracks = emptyList()
            cachedAudioTracks = emptyList()
        }
    }

    override fun setSurface(surface: Surface) {
        attachMpvSurface(surface, surfaceWidth, surfaceHeight)
    }

    override fun clearSurface(surface: Surface) {
        detachMpvSurface(surface)
    }

    fun attachMpvSurface(surface: Surface, width: Int, height: Int) {
        if (!surface.isValid) {
            return
        }
        synchronized(surfaceLock) {
            val instance = mpv ?: return
            if (!isInitialized || stateTracker.isReleased) {
                return
            }
            currentSurface = surface
            instance.attachSurface(surface)
            if (width > 0 && height > 0) {
                surfaceWidth = width
                surfaceHeight = height
                instance.setPropertyString("android-surface-size", "${width}x${height}")
            }
            if (isVideoDisabledForBackground) {
                isVideoDisabledForBackground = false
                instance.setPropertyString("vid", "auto")
            }
            instance.setOptionString("force-window", "yes")
            instance.setPropertyString("vo", configuredVo)
            applyScreenScaleInternal(instance, currentScreenScale)
            instance.setPropertyInt("video-rotate", currentVideoRotation)
        }
    }

    fun onSurfaceSizeChanged(surface: Surface, width: Int, height: Int) {
        if (!surface.isValid || width <= 0 || height <= 0) {
            return
        }
        synchronized(surfaceLock) {
            val instance = mpv ?: return
            if (!isInitialized || stateTracker.isReleased) {
                return
            }
            surfaceWidth = width
            surfaceHeight = height
            if (currentSurface !== surface) {
                currentSurface = surface
                instance.attachSurface(surface)
                if (isVideoDisabledForBackground) {
                    isVideoDisabledForBackground = false
                    instance.setPropertyString("vid", "auto")
                }
                instance.setOptionString("force-window", "yes")
                instance.setPropertyString("vo", configuredVo)
                applyScreenScaleInternal(instance, currentScreenScale)
                instance.setPropertyInt("video-rotate", currentVideoRotation)
            }
            instance.setPropertyString("android-surface-size", "${width}x${height}")
        }
    }

    fun detachMpvSurface(surface: Surface?) {
        synchronized(surfaceLock) {
            val instance = mpv ?: return
            if (surface != null && currentSurface !== surface) {
                return
            }
            if (currentSurface == null) {
                return
            }
            currentSurface = null
            // Disable VO before detaching the ANativeWindow to avoid EGL hangs or crashes.
            if (isInitialized) {
                instance.setPropertyString("vo", "null")
                instance.setOptionString("force-window", "no")
                instance.detachSurface()
            }
        }
    }

    fun onHostPause(keepPlaying: Boolean) {
        synchronized(surfaceLock) {
            val instance = mpv ?: return
            if (!isInitialized || stateTracker.isReleased) {
                return
            }
            if (keepPlaying) {
                isVideoDisabledForBackground = true
                instance.setPropertyString("vid", "no")
            } else if (isFileLoaded) {
                instance.setPropertyBoolean("pause", true)
            }
            if (currentSurface != null) {
                currentSurface = null
                instance.setPropertyString("vo", "null")
                instance.setOptionString("force-window", "no")
                instance.detachSurface()
            }
        }
    }

    fun onHostResume() {
        synchronized(surfaceLock) {
            val instance = mpv ?: return
            if (!isInitialized || stateTracker.isReleased) {
                return
            }
            val surface = currentSurface
            if (surface != null && surface.isValid) {
                if (isVideoDisabledForBackground) {
                    isVideoDisabledForBackground = false
                    instance.setPropertyString("vid", "auto")
                }
                instance.setOptionString("force-window", "yes")
                instance.setPropertyString("vo", configuredVo)
                if (surfaceWidth > 0 && surfaceHeight > 0) {
                    instance.setPropertyString(
                        "android-surface-size",
                        "${surfaceWidth}x${surfaceHeight}"
                    )
                }
            }
        }
    }

    fun setScreenScale(scaleType: VideoScreenScale) {
        currentScreenScale = scaleType
        val instance = mpv ?: return
        if (!isInitialized || stateTracker.isReleased) {
            return
        }
        applyScreenScaleInternal(instance, scaleType)
    }

    fun setVideoRotation(degree: Int) {
        val normalized = ((degree % 360) + 360) % 360
        currentVideoRotation = normalized
        val instance = mpv ?: return
        if (!isInitialized || stateTracker.isReleased) {
            return
        }
        instance.setPropertyInt("video-rotate", normalized)
    }

    private fun applyScreenScaleInternal(instance: MPVLib, scaleType: VideoScreenScale) {
        val config = MpvOptionHelper.resolveScaleOptions(scaleType)
        instance.setPropertyString("video-aspect-override", config.aspectOverride)
        instance.setPropertyDouble("panscan", config.panscan)
        instance.setPropertyString("keepaspect", config.keepAspect)
        instance.setPropertyString("video-unscaled", config.videoUnscaled)
    }

    override fun prepareAsync() {
        val instance = mpv ?: return
        if (!isInitialized || stateTracker.isReleased) {
            return
        }
        val path = dataSourcePath
        if (path.isEmpty()) {
            mPlayerEventListener.onInfo(PlayerConstant.MEDIA_INFO_URL_EMPTY, 0)
            return
        }

        val resolvedPath = resolvePlayPath(path)
        if (resolvedPath == null) {
            postToMain {
                mPlayerEventListener.onError(RuntimeException("无法打开播放数据源: $path"))
            }
            return
        }

        resetMediaMetrics()
        lastErrorLog = null
        stateTracker.resetForNewMedia()
        isFileLoaded = false
        val generation = ++mediaGeneration

        // Apply per-source HTTP headers (e.g. WebDAV Basic Auth, User-Agent, Cookie)
        // Use change-list instead of setPropertyString so mpv never injects empty entries or misparses values.
        val httpHeaders = MpvOptionHelper.formatHttpHeaders(dataSourceHeaders)
        instance.setPropertyString("user-agent", httpHeaders.userAgent ?: "libmpv")
        instance.command(arrayOf("change-list", "http-header-fields", "clr", ""))
        for (field in httpHeaders.headerFields) {
            instance.command(arrayOf("change-list", "http-header-fields", "append", field))
        }
        instance.setPropertyString("loop-file", if (currentLooping) "inf" else "no")
        instance.setPropertyDouble("speed", currentSpeed.toDouble())
        instance.setPropertyDouble("volume", currentVolumePercent)
        instance.setPropertyBoolean("pause", false)

        VideoLog.d("$TAG--prepareAsync--> gen=$generation, path=$resolvedPath")
        instance.command(arrayOf("loadfile", resolvedPath, "replace"))
    }

    private fun resolvePlayPath(path: String): String? {
        if (!path.startsWith("content://")) {
            return path
        }
        return try {
            val pfd = mContext.contentResolver.openFileDescriptor(Uri.parse(path), "r")
                ?: return null
            val fd = pfd.detachFd()
            "fdclose://$fd"
        } catch (e: Exception) {
            VideoLog.e("$TAG--resolvePlayPath content URI error: ${e.message}")
            null
        }
    }

    override fun start() {
        val instance = mpv ?: return
        if (!isInitialized || stateTracker.isReleased) {
            return
        }
        stateTracker.onStartRequested()
        instance.setPropertyBoolean("pause", false)
    }

    override fun pause() {
        val instance = mpv ?: return
        if (!isInitialized || stateTracker.isReleased) {
            return
        }
        stateTracker.onPauseRequested()
        instance.setPropertyBoolean("pause", true)
    }

    override fun stop() {
        val instance = mpv ?: return
        if (!isInitialized || stateTracker.isReleased) {
            return
        }
        stateTracker.onStopRequested()
        isFileLoaded = false
        instance.command(arrayOf("stop"))
    }

    override fun reset() {
        stop()
        resetMediaMetrics()
        synchronized(trackLock) {
            pendingExternalTracks.clear()
            attachedExternalPaths.clear()
            cachedSubtitleTracks = emptyList()
            cachedAudioTracks = emptyList()
        }
        stateTracker.resetForNewMedia()
    }

    override fun release() {
        if (stateTracker.isReleased) {
            return
        }
        stateTracker.markReleased()
        isFileLoaded = false
        mediaGeneration++
        mainHandler.removeCallbacksAndMessages(null)

        val instance: MPVLib?
        synchronized(surfaceLock) {
            instance = mpv
            if (instance != null) {
                instance.removeObserver(eventObserver)
                instance.removeLogObserver(logObserver)
                if (currentSurface != null && isInitialized) {
                    instance.command(arrayOf("stop"))
                    instance.setPropertyString("vo", "null")
                    instance.setOptionString("force-window", "no")
                    instance.detachSurface()
                }
                currentSurface = null
                mpv = null
            }
            isInitialized = false
        }

        synchronized(trackLock) {
            pendingExternalTracks.clear()
            attachedExternalPaths.clear()
            cachedSubtitleTracks = emptyList()
            cachedAudioTracks = emptyList()
        }

        // Destroy outside surfaceLock to avoid deadlocking with mpv's event_thread.
        instance?.destroy()
    }

    override fun seekTo(timeMs: Long) {
        val instance = mpv ?: return
        if (!isInitialized || stateTracker.isReleased) {
            return
        }
        val clampedMs = timeMs.coerceAtLeast(0L)
        currentPositionMs = clampedMs
        val targetSeconds = clampedMs / 1000.0
        instance.command(arrayOf("seek", targetSeconds.toString(), "absolute"))
    }

    override fun setSpeed(speed: Float) {
        currentSpeed = speed
        val instance = mpv ?: return
        if (!isInitialized || stateTracker.isReleased) {
            return
        }
        instance.setPropertyDouble("speed", speed.toDouble())
    }

    override fun setVolume(leftVolume: Float, rightVolume: Float) {
        val volumePercent = (((leftVolume + rightVolume) / 2.0) * 100.0).coerceIn(0.0, 100.0)
        currentVolumePercent = volumePercent
        val instance = mpv ?: return
        if (!isInitialized || stateTracker.isReleased) {
            return
        }
        instance.setPropertyDouble("volume", volumePercent)
    }

    override fun setLooping(isLooping: Boolean) {
        currentLooping = isLooping
        val instance = mpv ?: return
        if (!isInitialized || stateTracker.isReleased) {
            return
        }
        instance.setPropertyString("loop-file", if (isLooping) "inf" else "no")
    }

    override fun setSubtitleOffset(offsetMs: Long) {
        val instance = mpv ?: return
        if (!isInitialized || stateTracker.isReleased) {
            return
        }
        instance.setPropertyDouble("sub-delay", MpvSubtitleHelper.toMpvSubDelaySeconds(offsetMs))
    }

    override fun updateSubtitleStyle() {
        val instance = mpv ?: return
        if (!isInitialized || stateTracker.isReleased) {
            return
        }
        val sub = PlayerInitializer.Subtitle
        instance.setPropertyString("sub-ass-override", PlayerInitializer.Player.mpvAssOverride.value)
        instance.setPropertyDouble("sub-scale", MpvSubtitleHelper.toMpvSubScale(sub.textSize))
        instance.setPropertyDouble("sub-border-size", MpvSubtitleHelper.toMpvBorderSize(sub.strokeWidth))
        instance.setPropertyString("sub-color", MpvSubtitleHelper.toMpvColor(sub.textColor))
        instance.setPropertyString("sub-border-color", MpvSubtitleHelper.toMpvColor(sub.strokeColor))
    }

    override fun isPlaying(): Boolean = stateTracker.isPlaying()

    override fun getCurrentPosition(): Long = currentPositionMs

    override fun getDuration(): Long = currentDurationMs

    override fun getSpeed(): Float = currentSpeed

    override fun getVideoSize(): Point = Point(videoWidth, videoHeight)

    override fun getBufferedPercentage(): Int = bufferedPercent

    override fun getTcpSpeed(): Long = tcpSpeed

    override fun supportAddTrack(type: TrackType): Boolean {
        return type == TrackType.SUBTITLE || type == TrackType.AUDIO
    }

    override fun addTrack(track: VideoTrackBean): Boolean {
        val rawPath = when (track.type) {
            TrackType.SUBTITLE -> track.type.getSubtitle(track.trackResource)
            TrackType.AUDIO -> track.type.getAudio(track.trackResource)
            else -> null
        }
        if (rawPath.isNullOrEmpty()) {
            return false
        }

        val displayTitle = File(rawPath.replace('\\', '/')).name.ifBlank { rawPath }
        val pending = PendingExternalTrack(track.type, rawPath, displayTitle)
        val shouldAttachNow: Boolean
        val generation: Int

        synchronized(trackLock) {
            if (rawPath in attachedExternalPaths) {
                return false
            }
            attachedExternalPaths.add(rawPath)
            generation = mediaGeneration
            if (!isFileLoaded) {
                pendingExternalTracks.add(pending)
                shouldAttachNow = false
            } else {
                shouldAttachNow = true
            }
        }

        if (shouldAttachNow) {
            attachExternalTrackAsync(pending, generation)
        }
        return true
    }

    private fun flushPendingExternalTracks(generation: Int) {
        val tracksToAttach: List<PendingExternalTrack>
        synchronized(trackLock) {
            if (pendingExternalTracks.isEmpty()) {
                return
            }
            tracksToAttach = pendingExternalTracks.toList()
            pendingExternalTracks.clear()
        }
        for (track in tracksToAttach) {
            attachExternalTrackAsync(track, generation)
        }
    }

    private fun attachExternalTrackAsync(track: PendingExternalTrack, generation: Int) {
        SupervisorScope.IO.launch {
            if (stateTracker.isReleased || generation != mediaGeneration) {
                return@launch
            }
            val resolvedPath = if (track.type == TrackType.SUBTITLE) {
                MpvSubtitleHelper.ensureUtf8SubtitleFile(mContext, track.path)
            } else {
                track.path
            }
            if (stateTracker.isReleased || generation != mediaGeneration) {
                return@launch
            }
            val instance = mpv ?: return@launch
            if (!isInitialized || !isFileLoaded) {
                return@launch
            }
            val cmdName = if (track.type == TrackType.SUBTITLE) "sub-add" else "audio-add"
            instance.command(arrayOf(cmdName, resolvedPath, "select", track.displayTitle))
            if (track.type == TrackType.SUBTITLE) {
                applyCurrentSubtitleOffset()
            }
            refreshCachedTracks()
        }
    }

    override fun getTracks(type: TrackType): List<VideoTrackBean> {
        return when (type) {
            TrackType.SUBTITLE -> cachedSubtitleTracks
            TrackType.AUDIO -> cachedAudioTracks
            else -> emptyList()
        }
    }

    override fun selectTrack(track: VideoTrackBean) {
        val instance = mpv ?: return
        if (!isInitialized || stateTracker.isReleased) {
            return
        }
        val trackId = track.id?.toIntOrNull() ?: return
        if (trackId <= 0) {
            return
        }

        when (track.type) {
            TrackType.SUBTITLE -> {
                instance.setPropertyString("sid", trackId.toString())
                cachedSubtitleTracks = cachedSubtitleTracks.map {
                    it.copy(selected = it.id == track.id)
                }
            }

            TrackType.AUDIO -> {
                instance.setPropertyString("aid", trackId.toString())
                cachedAudioTracks = cachedAudioTracks.map {
                    it.copy(selected = it.id == track.id)
                }
            }

            else -> Unit
        }
    }

    override fun deselectTrack(type: TrackType) {
        val instance = mpv ?: return
        if (!isInitialized || stateTracker.isReleased) {
            return
        }
        when (type) {
            TrackType.SUBTITLE -> {
                instance.setPropertyString("sid", "no")
                cachedSubtitleTracks = cachedSubtitleTracks.map { it.copy(selected = false) }
            }

            TrackType.AUDIO -> {
                instance.setPropertyString("aid", "no")
                cachedAudioTracks = cachedAudioTracks.map { it.copy(selected = false) }
            }

            else -> Unit
        }
    }

    private fun refreshCachedTracks() {
        val instance = mpv ?: return
        if (!isInitialized || stateTracker.isReleased) {
            return
        }
        val count = instance.getPropertyInt("track-list/count") ?: 0
        if (count <= 0) {
            cachedSubtitleTracks = emptyList()
            cachedAudioTracks = emptyList()
            return
        }

        val rawTracks = ArrayList<MpvRawTrack>(count)
        for (i in 0 until count) {
            val type = instance.getPropertyString("track-list/$i/type") ?: continue
            if (type != "sub" && type != "audio") {
                continue
            }
            val id = instance.getPropertyInt("track-list/$i/id") ?: continue
            rawTracks.add(
                MpvRawTrack(
                    id = id,
                    type = type,
                    title = instance.getPropertyString("track-list/$i/title"),
                    lang = instance.getPropertyString("track-list/$i/lang"),
                    codec = instance.getPropertyString("track-list/$i/codec"),
                    selected = instance.getPropertyBoolean("track-list/$i/selected") ?: false,
                    external = instance.getPropertyBoolean("track-list/$i/external") ?: false,
                    externalFilename = instance.getPropertyString("track-list/$i/external-filename"),
                    isDefault = instance.getPropertyBoolean("track-list/$i/default") ?: false,
                    isForced = instance.getPropertyBoolean("track-list/$i/forced") ?: false
                )
            )
        }

        val allBeans = MpvTrackParser.toTrackBeans(rawTracks)
        cachedSubtitleTracks = allBeans.filter { it.type == TrackType.SUBTITLE }
        cachedAudioTracks = allBeans.filter { it.type == TrackType.AUDIO }
    }

    private fun refreshVideoSize() {
        val instance = mpv ?: return
        if (!isInitialized || stateTracker.isReleased) {
            return
        }
        val w = instance.getPropertyInt("dwidth")
            ?.takeIf { it > 0 }
            ?: instance.getPropertyInt("video-params/w")
            ?: 0
        val h = instance.getPropertyInt("dheight")
            ?.takeIf { it > 0 }
            ?: instance.getPropertyInt("video-params/h")
            ?: 0
        if (w > 0 && h > 0 && (w != videoWidth || h != videoHeight)) {
            videoWidth = w
            videoHeight = h
            notifyVideoSizeIfValid()
        }
    }

    private fun notifyVideoSizeIfValid() {
        val w = videoWidth
        val h = videoHeight
        if (w > 0 && h > 0) {
            postToMain {
                mPlayerEventListener.onVideoSizeChange(w, h)
            }
        }
    }

    private fun applyCurrentSubtitleOffset() {
        setSubtitleOffset(PlayerInitializer.Subtitle.offsetPosition)
    }

    private fun updateBufferedPercent() {
        val durationMs = currentDurationMs
        if (durationMs <= 0L) {
            bufferedPercent = 0
            return
        }
        val bufferedMs = (demuxerCacheTimeSec * 1000.0).toLong()
        bufferedPercent = ((bufferedMs.toDouble() / durationMs) * 100.0).toInt().coerceIn(0, 100)
    }

    private fun resetMediaMetrics() {
        currentPositionMs = 0L
        currentDurationMs = 0L
        demuxerCacheTimeSec = 0.0
        bufferedPercent = 0
        tcpSpeed = 0L
        videoWidth = 0
        videoHeight = 0
    }

    private fun dispatchActions(actions: List<MpvStateAction>) {
        if (actions.isEmpty()) {
            return
        }
        postToMain {
            for (action in actions) {
                when (action) {
                    MpvStateAction.NotifyPrepared -> {
                        mPlayerEventListener.onPrepared()
                    }

                    MpvStateAction.NotifyRenderingStart -> {
                        mPlayerEventListener.onInfo(
                            PlayerConstant.MEDIA_INFO_VIDEO_RENDERING_START,
                            0
                        )
                    }

                    is MpvStateAction.NotifyPlayState -> {
                        mPlayerEventListener.onPlayStateChanged(action.playState)
                    }

                    MpvStateAction.NotifyBufferingStart -> {
                        mPlayerEventListener.onInfo(
                            PlayerConstant.MEDIA_INFO_BUFFERING_START,
                            0
                        )
                    }

                    MpvStateAction.NotifyBufferingEnd -> {
                        mPlayerEventListener.onInfo(
                            PlayerConstant.MEDIA_INFO_BUFFERING_END,
                            0
                        )
                    }

                    MpvStateAction.NotifyCompletion -> {
                        mPlayerEventListener.onCompletion()
                    }

                    is MpvStateAction.NotifyError -> {
                        val base = "MPV 播放错误 (${formatMpvError(action.errorCode)})"
                        val detail = lastErrorLog?.takeIf { it.isNotBlank() }
                        val message = if (detail != null) "$base: $detail" else base
                        mPlayerEventListener.onError(RuntimeException(message))
                    }
                }
            }
        }
    }

    private fun formatMpvError(errorCode: Int): String {
        val label = when (errorCode) {
            MPVLib.MpvError.MPV_ERROR_LOADING_FAILED -> "LOADING_FAILED"
            MPVLib.MpvError.MPV_ERROR_AO_INIT_FAILED -> "AO_INIT_FAILED"
            MPVLib.MpvError.MPV_ERROR_VO_INIT_FAILED -> "VO_INIT_FAILED"
            MPVLib.MpvError.MPV_ERROR_NOTHING_TO_PLAY -> "NOTHING_TO_PLAY"
            MPVLib.MpvError.MPV_ERROR_UNKNOWN_FORMAT -> "UNKNOWN_FORMAT"
            MPVLib.MpvError.MPV_ERROR_UNSUPPORTED -> "UNSUPPORTED"
            MPVLib.MpvError.MPV_ERROR_INVALID_PARAMETER -> "INVALID_PARAMETER"
            MPVLib.MpvError.MPV_ERROR_GENERIC -> "GENERIC"
            else -> "ERROR"
        }
        return "$label / $errorCode"
    }

    private fun postToMain(block: () -> Unit) {
        if (stateTracker.isReleased) {
            return
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post {
                if (!stateTracker.isReleased) {
                    block()
                }
            }
        }
    }
}
