package com.xyoye.player.surface

import android.content.Context
import android.graphics.SurfaceTexture
import android.view.Surface
import android.view.TextureView
import android.view.View
import com.xyoye.data_component.enums.VideoScreenScale
import com.xyoye.player.kernel.impl.mpv.MpvVideoPlayer
import com.xyoye.player.kernel.inter.AbstractVideoPlayer

/**
 * Full-bleed TextureView alternative for MPV rendering.
 */
class MpvTextureView(context: Context) : TextureView(context), InterSurfaceView {

    private var mVideoPlayer: MpvVideoPlayer? = null
    private var mSurface: Surface? = null

    private val listener = object : SurfaceTextureListener {
        override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
            releaseCurrentSurface()
            val newSurface = Surface(surface)
            mSurface = newSurface
            mVideoPlayer?.attachMpvSurface(newSurface, width, height)
        }

        override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {
            val currentSurface = mSurface ?: return
            mVideoPlayer?.onSurfaceSizeChanged(currentSurface, width, height)
        }

        override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
            releaseCurrentSurface()
            return true
        }

        override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = Unit
    }

    init {
        surfaceTextureListener = listener
    }

    override fun attachPlayer(player: AbstractVideoPlayer) {
        mVideoPlayer = player as? MpvVideoPlayer
        val texture = surfaceTexture
        if (texture != null && isAvailable) {
            releaseCurrentSurface()
            val newSurface = Surface(texture)
            mSurface = newSurface
            mVideoPlayer?.attachMpvSurface(newSurface, width, height)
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
        val currentSurface = mSurface
        if (currentSurface != null && currentSurface.isValid && width > 0 && height > 0) {
            mVideoPlayer?.onSurfaceSizeChanged(currentSurface, width, height)
        }
    }

    override fun onHostResume() {
        val player = mVideoPlayer ?: return
        val surface = mSurface ?: surfaceTexture?.takeIf { isAvailable }?.let { texture ->
            Surface(texture).also { mSurface = it }
        }
        if (surface != null && surface.isValid) {
            player.attachMpvSurface(surface, width, height)
        } else {
            player.onHostResume()
        }
    }

    override fun onHostPause(keepPlaying: Boolean) {
        mVideoPlayer?.onHostPause(keepPlaying)
    }

    override fun release() {
        surfaceTextureListener = null
        releaseCurrentSurface()
        mVideoPlayer = null
    }

    private fun releaseCurrentSurface() {
        val currentSurface = mSurface ?: return
        mSurface = null
        // Must detach from MPV before releasing the Surface/BufferQueue.
        mVideoPlayer?.detachMpvSurface(currentSurface)
        currentSurface.release()
    }
}
