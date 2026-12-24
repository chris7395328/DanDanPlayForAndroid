package com.xyoye.player.surface

import android.content.Context

/**
 * Creates the optimal MPV rendering view.
 *
 * Always prefers MpvSurfaceView for zero-copy HWC presentation and minimal
 * overhead alongside the Danmaku overlay.
 */
class MpvViewFactory : SurfaceFactory() {
    override fun createRenderView(context: Context): InterSurfaceView {
        return MpvSurfaceView(context)
    }
}
