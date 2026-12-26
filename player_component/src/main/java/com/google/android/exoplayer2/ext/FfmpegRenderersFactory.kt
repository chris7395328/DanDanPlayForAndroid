package com.google.android.exoplayer2.ext

import android.content.Context
import android.os.Build
import android.os.Handler
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import com.google.android.exoplayer2.ext.ffmpeg.FfmpegAudioRenderer
import java.util.*

/**
 * Created by xyoye on 2020/12/25.
 */

@UnstableApi
open class FfmpegRenderersFactory(context: Context) : DefaultRenderersFactory(context) {

    init {
        setExtensionRendererMode(EXTENSION_RENDERER_MODE_ON)
        setEnableDecoderFallback(true)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            forceEnableMediaCodecAsynchronousQueueing()
        }
    }

    override fun buildAudioRenderers(
        context: Context,
        extensionRendererMode: Int,
        mediaCodecSelector: MediaCodecSelector,
        enableDecoderFallback: Boolean,
        audioSink: AudioSink,
        eventHandler: Handler,
        eventListener: AudioRendererEventListener,
        out: ArrayList<Renderer>
    ) {
        super.buildAudioRenderers(
            context,
            extensionRendererMode,
            mediaCodecSelector,
            enableDecoderFallback,
            audioSink,
            eventHandler,
            eventListener,
            out
        )
        out.add(FfmpegAudioRenderer(eventHandler, eventListener, audioSink))
    }
}