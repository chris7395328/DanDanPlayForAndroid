package com.xyoye.player.surface

import android.content.Context
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import com.xyoye.data_component.enums.VideoScreenScale
import com.xyoye.player.kernel.impl.mpv.MpvVideoPlayer
import com.xyoye.player.kernel.inter.AbstractVideoPlayer

/**
 * Full-bleed SurfaceView dedicated to MPV rendering.
 *
 * Keeps MATCH_PARENT bounds so libass can render ASS/SSA subtitles across the
 * entire display (including letterbox areas) while DanmuView stays layered cleanly above.
 */
class MpvSurfaceView(context: Context) : SurfaceView(context), InterSurfaceView {

    private var mVideoPlayer: MpvVideoPlayer? = null
    private var isCallbackRegistered = false
    private var isReleased = false

    private val surfaceCallback = object : SurfaceHolder.Callback {
        override fun surfaceCreated(holder: SurfaceHolder) {
            val player = mVideoPlayer ?: return
            val w = if (width > 0) width else holder.surfaceFrame.width()
            val h = if (height > 0) height else holder.surfaceFrame.height()
            player.attachMpvSurface(holder.surface, w, h)
        }

        override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            val player = mVideoPlayer ?: return
            player.onSurfaceSizeChanged(holder.surface, width, height)
        }

        override fun surfaceDestroyed(holder: SurfaceHolder) {
            mVideoPlayer?.detachMpvSurface(holder.surface)
        }
    }

    init {
        registerCallback()
    }

    override fun attachPlayer(player: AbstractVideoPlayer) {
        isReleased = false
        mVideoPlayer = player as? MpvVideoPlayer
        registerCallback()

        val surface = holder.surface
        if (surface != null && surface.isValid) {
            val w = if (width > 0) width else holder.surfaceFrame.width()
            val h = if (height > 0) height else holder.surfaceFrame.height()
            mVideoPlayer?.attachMpvSurface(surface, w, h)
        }
    }

    override fun setVideoSize(videoWidth: Int, videoHeight: Int) {
        // MPV manages aspect ratio and full-bleed ASS canvas internally.
    }

    override fun setVideoRotation(degree: Int) {
        mVideoPlayer?.setVideoRotation(degree)
    }

    override fun setScaleType(screenScale: VideoScreenScale) {
        mVideoPlayer?.setScreenScale(screenScale)
    }

    override fun getView(): View = this

    override fun refresh() {
        val surface = holder.surface
        if (surface != null && surface.isValid && width > 0 && height > 0) {
            mVideoPlayer?.onSurfaceSizeChanged(surface, width, height)
        }
    }

    override fun onHostResume() {
        val player = mVideoPlayer ?: return
        val surface = holder.surface
        if (surface != null && surface.isValid) {
            val w = if (width > 0) width else holder.surfaceFrame.width()
            val h = if (height > 0) height else holder.surfaceFrame.height()
            player.attachMpvSurface(surface, w, h)
        } else {
            player.onHostResume()
        }
    }

    override fun onHostPause(keepPlaying: Boolean) {
        mVideoPlayer?.onHostPause(keepPlaying)
    }

    override fun release() {
        isReleased = true
        unregisterCallback()
        holder.surface?.let { surface ->
            mVideoPlayer?.detachMpvSurface(surface)
        }
        mVideoPlayer = null
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        registerCallback()
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        unregisterCallback()
    }

    private fun registerCallback() {
        if (isReleased || isCallbackRegistered) {
            return
        }
        holder.addCallback(surfaceCallback)
        isCallbackRegistered = true
    }

    private fun unregisterCallback() {
        if (!isCallbackRegistered) {
            return
        }
        holder.removeCallback(surfaceCallback)
        isCallbackRegistered = false
    }
}
