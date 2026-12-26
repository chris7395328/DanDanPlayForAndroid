package com.xyoye.player.kernel.impl.exo

import android.content.Context
import android.os.Handler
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
 * Combines [FfmpegRenderersFactory] with an ASS clock renderer that applies subtitle time offsets.
 */
@UnstableApi
class AssOffsetRenderersFactory(
    context: Context,
    private val assHandler: AssHandler,
    private val subtitleOffsetUsProvider: () -> Long
) : RenderersFactory {

    private val delegate = FfmpegRenderersFactory(context)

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
        return (base.toMutableList() + AssOffsetRenderer(assHandler, subtitleOffsetUsProvider)).toTypedArray()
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
    private val subtitleOffsetUsProvider: () -> Long
) : NoSampleRenderer() {

    override fun getName(): String = "AssOffsetRenderer"

    override fun render(positionUs: Long, elapsedRealtimeUs: Long) {
        // Media3 NoSampleRenderer positions are offset by 1_000_000_000_000L (matching libass-android AssRenderer).
        val mediaTimeUs = (positionUs - INITIAL_RENDERER_POSITION_OFFSET_US + subtitleOffsetUsProvider())
            .coerceAtLeast(0L)
        assHandler.videoTime = mediaTimeUs
    }

    companion object {
        private const val INITIAL_RENDERER_POSITION_OFFSET_US = 1_000_000_000_000L
    }
}
