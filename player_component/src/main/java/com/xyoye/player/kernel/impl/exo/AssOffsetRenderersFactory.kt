package com.xyoye.player.kernel.impl.exo

import android.content.Context
import android.os.Handler
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.NoSampleRenderer
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.RenderersFactory
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.metadata.MetadataOutput
import androidx.media3.exoplayer.text.TextOutput
import androidx.media3.exoplayer.video.VideoRendererEventListener
import com.google.android.exoplayer2.ext.FfmpegRenderersFactory
import io.github.peerless2012.ass.media.AssHandler

/**
 * Throttles libass videoTime updates to ~30Hz while reacting immediately to seeks,
 * discontinuities, and subtitle offset changes.
 */
internal class AssRenderThrottle {
    companion object {
        const val MIN_RENDER_INTERVAL_US = 33_000L
        const val DISCONTINUITY_JUMP_US = 150_000L
    }

    private var lastDispatchedMediaTimeUs = C.TIME_UNSET
    private var lastOffsetUs = Long.MIN_VALUE

    fun shouldDispatch(isAssActive: Boolean, mediaTimeUs: Long, offsetUs: Long): Boolean {
        if (!isAssActive) {
            reset()
            return false
        }
        val shouldSend = lastDispatchedMediaTimeUs == C.TIME_UNSET ||
            offsetUs != lastOffsetUs ||
            mediaTimeUs < lastDispatchedMediaTimeUs ||
            mediaTimeUs - lastDispatchedMediaTimeUs >= DISCONTINUITY_JUMP_US ||
            mediaTimeUs - lastDispatchedMediaTimeUs >= MIN_RENDER_INTERVAL_US
        if (shouldSend) {
            lastDispatchedMediaTimeUs = mediaTimeUs
            lastOffsetUs = offsetUs
        }
        return shouldSend
    }

    fun reset() {
        lastDispatchedMediaTimeUs = C.TIME_UNSET
        lastOffsetUs = Long.MIN_VALUE
    }
}

/**
 * Combines [FfmpegRenderersFactory] with a throttled ASS clock renderer that applies subtitle time offsets.
 */
@UnstableApi
class AssOffsetRenderersFactory(
    context: Context,
    private val assHandler: AssHandler,
    private val subtitleOffsetUsProvider: () -> Long,
    private val isAssActiveProvider: () -> Boolean = { true },
    private val onAssTimeUpdate: ((mediaTimeUs: Long, force: Boolean) -> Unit)? = null,
    excludedVideoDecodersProvider: () -> Set<String> = { emptySet() }
) : RenderersFactory {

    private val delegate = FfmpegRenderersFactory(context, excludedVideoDecodersProvider)

    override fun createRenderers(
        eventHandler: Handler,
        videoRendererEventListener: VideoRendererEventListener,
        audioRendererEventListener: AudioRendererEventListener,
        textRendererOutput: TextOutput,
        metadataRendererOutput: MetadataOutput
    ): Array<Renderer> {
        val base = delegate.createRenderers(
            eventHandler,
            videoRendererEventListener,
            audioRendererEventListener,
            textRendererOutput,
            metadataRendererOutput
        )
        return (base.toMutableList() + AssOffsetRenderer(
            assHandler,
            subtitleOffsetUsProvider,
            isAssActiveProvider,
            onAssTimeUpdate
        )).toTypedArray()
    }

    override fun createSecondaryRenderer(
        renderer: Renderer,
        eventHandler: Handler,
        videoRendererEventListener: VideoRendererEventListener,
        audioRendererEventListener: AudioRendererEventListener,
        textRendererOutput: TextOutput,
        metadataRendererOutput: MetadataOutput
    ): Renderer? {
        return delegate.createSecondaryRenderer(
            renderer,
            eventHandler,
            videoRendererEventListener,
            audioRendererEventListener,
            textRendererOutput,
            metadataRendererOutput
        )
    }
}

@UnstableApi
private class AssOffsetRenderer(
    private val assHandler: AssHandler,
    private val subtitleOffsetUsProvider: () -> Long,
    private val isAssActiveProvider: () -> Boolean,
    private val onAssTimeUpdate: ((mediaTimeUs: Long, force: Boolean) -> Unit)?
) : NoSampleRenderer() {

    private val throttle = AssRenderThrottle()
    private var forceNextDispatch = false

    override fun getName(): String = "AssOffsetRenderer"

    override fun render(positionUs: Long, elapsedRealtimeUs: Long) {
        val offsetUs = subtitleOffsetUsProvider()
        // Media3 NoSampleRenderer positions are offset by 1_000_000_000_000L (matching libass-android AssRenderer).
        val mediaTimeUs = (positionUs - INITIAL_RENDERER_POSITION_OFFSET_US + offsetUs)
            .coerceAtLeast(0L)
        if (throttle.shouldDispatch(isAssActiveProvider(), mediaTimeUs, offsetUs)) {
            val force = forceNextDispatch
            forceNextDispatch = false
            val callback = onAssTimeUpdate
            if (callback != null) {
                callback.invoke(mediaTimeUs, force)
            } else {
                assHandler.videoTime = mediaTimeUs
            }
        }
    }

    override fun onPositionReset(positionUs: Long, joining: Boolean) {
        super.onPositionReset(positionUs, joining)
        throttle.reset()
        forceNextDispatch = true
    }

    override fun onDisabled() {
        throttle.reset()
        forceNextDispatch = false
        super.onDisabled()
    }

    companion object {
        private const val INITIAL_RENDERER_POSITION_OFFSET_US = 1_000_000_000_000L
    }
}
