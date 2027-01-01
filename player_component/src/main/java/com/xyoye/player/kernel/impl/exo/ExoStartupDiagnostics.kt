package com.xyoye.player.kernel.impl.exo

import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.TransferListener
import java.io.IOException
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * Tracks live and persisted ExoPlayer startup, HTTP Range/connection, retry/error,
 * MKV EOF metadata seek, and subtitle track diagnostics for the debug HUD.
 */
@OptIn(UnstableApi::class)
internal class ExoStartupDiagnostics(
    private val clockMs: () -> Long = { SystemClock.elapsedRealtime() }
) : TransferListener {

    companion object {
        private const val MB_BYTES = 1024L * 1024L
        private const val SLOW_OPEN_WAIT_MS = 1_000L
        private const val PERSIST_STARTUP_THRESHOLD_MS = 2_500L
        private const val PERSIST_MAX_OPEN_MS = 2_000L
        private const val PERSIST_SKIPPED_ATTACHMENT_BYTES = 4L * MB_BYTES
        private const val SPEED_WINDOW_MS = 1_000L

        fun summarizeTextTracks(tracks: Tracks): String {
            var total = 0
            var selectedFormat: Format? = null
            var firstFormat: Format? = null
            for (group in tracks.groups) {
                if (group.type != C.TRACK_TYPE_TEXT) {
                    continue
                }
                for (index in 0 until group.length) {
                    val format = group.getTrackFormat(index)
                    if (firstFormat == null) {
                        firstFormat = format
                    }
                    if (selectedFormat == null && group.isTrackSelected(index)) {
                        selectedFormat = format
                    }
                    total++
                }
            }
            if (total == 0) {
                return "none(0)"
            }
            return if (selectedFormat != null) {
                "${shortSubtitleLabel(selectedFormat)}(1/$total)"
            } else {
                "off/$total(${shortSubtitleLabel(firstFormat)})"
            }
        }

        private fun shortSubtitleLabel(format: Format?): String {
            val mime = format?.sampleMimeType?.lowercase(Locale.US).orEmpty()
            val codecs = format?.codecs?.lowercase(Locale.US).orEmpty()
            val effective = if (mime == "application/x-media3-cues" && codecs.isNotEmpty()) codecs else mime
            return when {
                effective.contains("ssa") || effective.contains("ass") -> "ssa"
                effective.contains("subrip") || effective.contains("srt") -> "srt"
                effective.contains("pgs") -> "pgs"
                effective.contains("vobsub") -> "vobsub"
                effective.contains("vtt") -> "vtt"
                effective.contains("ttml") -> "ttml"
                effective.contains("/") -> effective.substringAfter('/').take(8).ifBlank { "txt" }
                else -> "txt"
            }
        }

        private fun formatBytes(bytes: Long): String {
            val safe = bytes.coerceAtLeast(0L)
            return if (safe < MB_BYTES) {
                "${safe / 1024L}KB"
            } else {
                String.format(Locale.US, "%.1fMB", safe / MB_BYTES.toDouble())
            }
        }

        private fun formatSpeed(bytesPerSec: Long): String {
            val safe = bytesPerSec.coerceAtLeast(0L)
            return if (safe < MB_BYTES) {
                "${safe / 1024L}KB/s"
            } else {
                String.format(Locale.US, "%.1fMB/s", safe / MB_BYTES.toDouble())
            }
        }

        private fun fmtSec(ms: Long): String {
            return String.format(Locale.US, "%.1fs", ms.coerceAtLeast(0L) / 1000.0)
        }
    }

    private val speedLock = Any()

    @Volatile
    private var prepareStartMs = 0L

    @Volatile
    private var tracksReadyMs = 0L

    @Volatile
    private var stateReadyMs = 0L

    @Volatile
    private var firstFrameMs = 0L

    private val httpOpenCount = AtomicInteger(0)

    @Volatile
    private var lastHttpCode = 0

    @Volatile
    private var sawRangeIgnored200 = false

    @Volatile
    private var maxRange200SkipBytes = 0L

    @Volatile
    private var serverForbidsRange = false

    @Volatile
    private var activeOpenStartMs = 0L

    @Volatile
    private var activeOpenPos = 0L

    @Volatile
    private var lastRequestPos = 0L

    @Volatile
    private var maxOpenMs = 0L

    private val totalOpenMs = AtomicLong(0L)
    private val totalBytesTransferred = AtomicLong(0L)
    private val currentReqBytes = AtomicLong(0L)

    @Volatile
    private var currentReqIsRange200Skip = false

    @Volatile
    private var currentReqTargetSkipBytes = 0L

    private var speedWindowStartMs = 0L
    private var speedWindowBytes = 0L

    @Volatile
    private var lastBytesPerSec = 0L

    private val loadErrorCount = AtomicInteger(0)

    @Volatile
    private var lastLoadError: String? = null

    private val loadRetryCount = AtomicInteger(0)
    private val eofSeekCount = AtomicInteger(0)
    private val skippedAttachmentBytes = AtomicLong(0L)

    @Volatile
    private var seekable: Boolean? = null

    @Volatile
    private var subtitleTrackSummary: String? = null

    @Volatile
    private var externalSubtitleCount = 0

    fun reset() {
        prepareStartMs = 0L
        tracksReadyMs = 0L
        stateReadyMs = 0L
        firstFrameMs = 0L
        httpOpenCount.set(0)
        lastHttpCode = 0
        sawRangeIgnored200 = false
        maxRange200SkipBytes = 0L
        serverForbidsRange = false
        activeOpenStartMs = 0L
        activeOpenPos = 0L
        lastRequestPos = 0L
        maxOpenMs = 0L
        totalOpenMs.set(0L)
        totalBytesTransferred.set(0L)
        currentReqBytes.set(0L)
        currentReqIsRange200Skip = false
        currentReqTargetSkipBytes = 0L
        synchronized(speedLock) {
            speedWindowStartMs = 0L
            speedWindowBytes = 0L
            lastBytesPerSec = 0L
        }
        loadErrorCount.set(0)
        lastLoadError = null
        loadRetryCount.set(0)
        eofSeekCount.set(0)
        skippedAttachmentBytes.set(0L)
        seekable = null
        subtitleTrackSummary = null
        externalSubtitleCount = 0
    }

    fun onPrepareStart(externalSubCount: Int) {
        reset()
        externalSubtitleCount = externalSubCount
        prepareStartMs = clockMs()
    }

    fun onTracksReady(subtitleSummary: String?, seekable: Boolean?) {
        if (prepareStartMs > 0L && tracksReadyMs == 0L) {
            tracksReadyMs = clockMs()
        }
        subtitleTrackSummary = subtitleSummary
        if (seekable != null) {
            this.seekable = seekable
        }
    }

    fun onSeekableUpdated(seekable: Boolean) {
        this.seekable = seekable
    }

    fun onStateReady() {
        if (prepareStartMs > 0L && stateReadyMs == 0L) {
            stateReadyMs = clockMs()
        }
    }

    fun onFirstFrameRendered() {
        if (prepareStartMs > 0L && firstFrameMs == 0L) {
            firstFrameMs = clockMs()
        }
    }

    fun onLoadError(error: IOException) {
        loadErrorCount.incrementAndGet()
        val msg = error.message.orEmpty().trim()
        lastLoadError = if (msg.isNotEmpty()) {
            "${error.javaClass.simpleName}: $msg".take(48)
        } else {
            error.javaClass.simpleName.take(48)
        }
    }

    fun onLoadStartedRetry(retryCount: Int) {
        if (retryCount > 0) {
            loadRetryCount.set(maxOf(loadRetryCount.get(), retryCount))
        }
    }

    fun onEofMetadataSeek() {
        eofSeekCount.incrementAndGet()
    }

    fun onAttachmentSkipped(bytes: Long) {
        if (bytes > 0L) {
            skippedAttachmentBytes.addAndGet(bytes)
        }
    }

    fun shouldAllowEofAttachmentSeek(): Boolean {
        return !(sawRangeIgnored200 || serverForbidsRange)
    }

    fun getSubtitleTrackSummary(): String? = subtitleTrackSummary

    override fun onTransferInitializing(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) {
        if (!isNetwork) {
            return
        }
        httpOpenCount.incrementAndGet()
        activeOpenStartMs = clockMs()
        activeOpenPos = dataSpec.position.coerceAtLeast(0L)
        lastRequestPos = activeOpenPos
        currentReqBytes.set(0L)
        currentReqIsRange200Skip = false
        currentReqTargetSkipBytes = 0L
    }

    override fun onTransferStart(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) {
        if (!isNetwork) {
            return
        }
        val openStart = activeOpenStartMs
        if (openStart > 0L) {
            val openElapsed = (clockMs() - openStart).coerceAtLeast(0L)
            totalOpenMs.addAndGet(openElapsed)
            if (openElapsed > maxOpenMs) {
                maxOpenMs = openElapsed
            }
            activeOpenStartMs = 0L
        }
        if (source is HttpDataSource) {
            val code = source.responseCode
            if (code > 0) {
                lastHttpCode = code
            }
            val headers = source.responseHeaders
            val forbidsRange = headers.entries.any { (key, values) ->
                key != null &&
                    key.equals("Accept-Ranges", ignoreCase = true) &&
                    values.any { it.contains("none", ignoreCase = true) }
            }
            if (forbidsRange) {
                serverForbidsRange = true
            }
            val requestedPos = dataSpec.position.coerceAtLeast(0L)
            if (code == 200 && requestedPos > 0L) {
                sawRangeIgnored200 = true
                currentReqIsRange200Skip = true
                currentReqTargetSkipBytes = requestedPos
                if (requestedPos > maxRange200SkipBytes) {
                    maxRange200SkipBytes = requestedPos
                }
            }
        }
    }

    override fun onBytesTransferred(
        source: DataSource,
        dataSpec: DataSpec,
        isNetwork: Boolean,
        bytesTransferred: Int
    ) {
        if (!isNetwork || bytesTransferred <= 0) {
            return
        }
        val count = bytesTransferred.toLong()
        totalBytesTransferred.addAndGet(count)
        currentReqBytes.addAndGet(count)
        val now = clockMs()
        synchronized(speedLock) {
            if (speedWindowStartMs == 0L) {
                speedWindowStartMs = now
                speedWindowBytes = count
            } else {
                speedWindowBytes += count
                val elapsed = now - speedWindowStartMs
                if (elapsed >= SPEED_WINDOW_MS) {
                    lastBytesPerSec = speedWindowBytes * 1000L / elapsed
                    speedWindowStartMs = now
                    speedWindowBytes = 0L
                }
            }
        }
    }

    override fun onTransferEnd(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) {
        if (!isNetwork) {
            return
        }
        activeOpenStartMs = 0L
        currentReqIsRange200Skip = false
    }

    fun formatLiveOrStartupDiagnostic(isPreparing: Boolean, playbackState: Int): String? {
        val now = clockMs()
        val prepStart = prepareStartMs
        val opens = httpOpenCount.get()
        val code = lastHttpCode
        val downloaded = totalBytesTransferred.get()
        val eofSeeks = eofSeekCount.get()
        val skipped = skippedAttachmentBytes.get()
        val errs = loadErrorCount.get()
        val errText = lastLoadError
        val isSeekable = seekable

        if (isPreparing || playbackState == Player.STATE_BUFFERING) {
            if (prepStart <= 0L && opens == 0) {
                return null
            }
            val openStart = activeOpenStartMs
            val sb = StringBuilder(96)
            when {
                openStart > 0L && now - openStart >= SLOW_OPEN_WAIT_MS -> {
                    sb.append("等待HTTP ").append(fmtSec(now - openStart))
                        .append(" @").append(formatBytes(activeOpenPos))
                }
                currentReqIsRange200Skip -> {
                    sb.append("HTTP200忽略Range 跳过")
                        .append(formatBytes(currentReqBytes.get()))
                        .append('/')
                        .append(formatBytes(currentReqTargetSkipBytes))
                }
                else -> {
                    val label = if (isPreparing) "起播中 " else "缓冲中 "
                    val elapsed = if (prepStart > 0L) now - prepStart else 0L
                    sb.append(label).append(fmtSec(elapsed))
                }
            }
            sb.append(" | HTTP:").append(opens).append("次")
            if (code > 0) {
                sb.append('(').append(code).append(')')
            }
            sb.append(" 下:").append(formatBytes(downloaded))
            val speed = lastBytesPerSec
            if (speed > 0L) {
                sb.append(' ').append(formatSpeed(speed))
            }
            if (lastRequestPos > 0L) {
                sb.append(" @").append(formatBytes(lastRequestPos))
            }
            if (eofSeeks > 0) {
                sb.append(" | EOF跳:").append(eofSeeks)
            }
            if (skipped >= MB_BYTES) {
                sb.append(" | 跳过附件:").append(formatBytes(skipped))
            }
            if (errs > 0) {
                sb.append(" | 错:").append(errs)
                if (!errText.isNullOrBlank()) {
                    sb.append('(').append(errText).append(')')
                }
            }
            if (isSeekable == false) {
                sb.append(" | 不可寻址")
            }
            return sb.toString()
        }

        val totalMs = when {
            prepStart > 0L && firstFrameMs >= prepStart -> firstFrameMs - prepStart
            prepStart > 0L && stateReadyMs >= prepStart -> stateReadyMs - prepStart
            else -> 0L
        }
        val shouldPersist = totalMs >= PERSIST_STARTUP_THRESHOLD_MS ||
            errs > 0 ||
            sawRangeIgnored200 ||
            maxOpenMs >= PERSIST_MAX_OPEN_MS ||
            skipped >= PERSIST_SKIPPED_ATTACHMENT_BYTES
        if (!shouldPersist) {
            return null
        }

        val tracksMs = tracksReadyMs
        val readyMs = stateReadyMs
        val firstMs = firstFrameMs
        val parseMs = if (prepStart > 0L && tracksMs >= prepStart) tracksMs - prepStart else 0L
        val bufBase = if (tracksMs >= prepStart && tracksMs > 0L) tracksMs else prepStart
        val bufMs = if (bufBase > 0L && readyMs >= bufBase) readyMs - bufBase else 0L
        val firstRenderMs = if (readyMs > 0L && firstMs >= readyMs) firstMs - readyMs else 0L

        val sb = StringBuilder(112)
        sb.append("起播").append(fmtSec(totalMs))
            .append("(解析:").append(fmtSec(parseMs))
            .append(" 缓冲:").append(fmtSec(bufMs))
            .append(" 首帧:").append(fmtSec(firstRenderMs))
            .append(") | HTTP:").append(opens).append("次")
        if (code > 0) {
            sb.append('(').append(code).append(')')
        }
        sb.append(" 下:").append(formatBytes(downloaded))
        if (maxOpenMs >= SLOW_OPEN_WAIT_MS) {
            sb.append(" 最大连:").append(fmtSec(maxOpenMs))
        }
        if (sawRangeIgnored200) {
            sb.append(" | HTTP200跳:").append(formatBytes(maxRange200SkipBytes))
        }
        if (eofSeeks > 0) {
            sb.append(" | EOF跳:").append(eofSeeks)
        }
        if (skipped >= MB_BYTES) {
            sb.append(" | 跳过附件:").append(formatBytes(skipped))
        }
        if (errs > 0) {
            sb.append(" | 错:").append(errs)
            if (!errText.isNullOrBlank()) {
                sb.append('(').append(errText).append(')')
            }
        }
        if (isSeekable == false) {
            sb.append(" | 不可寻址")
        }
        return sb.toString()
    }
}
