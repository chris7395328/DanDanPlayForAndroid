package com.xyoye.player.controller.subtitle

import android.content.Context
import android.graphics.Point
import android.util.AttributeSet
import android.view.Gravity
import android.widget.FrameLayout
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import com.xyoye.data_component.enums.PlayState
import com.xyoye.data_component.enums.VideoScreenScale
import com.xyoye.player.controller.video.InterControllerView
import com.xyoye.player.info.PlayerInitializer
import com.xyoye.player.utils.RenderMeasureHelper
import com.xyoye.player.wrapper.ControlWrapper
import io.github.peerless2012.ass.media.AssHandler
import io.github.peerless2012.ass.media.widget.AssSubtitleView

/**
 * Video-fitted container hosting [AssSubtitleView] for Media3 + libass rendering.
 * Keeps ASS surface dimensions synced with [RenderMeasureHelper] so subtitles align
 * precisely with the video frame across phones and 4K TVs.
 */
class AssSubtitleOverlayView(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : FrameLayout(context, attrs, defStyleAttr), InterControllerView {

    private val mMeasureHelper = RenderMeasureHelper().apply {
        mScreenScale = PlayerInitializer.screenScale
    }

    private var onSurfaceSizeChangedListener: ((width: Int, height: Int) -> Unit)? = null
    private var assSubtitleView: AssSubtitleView? = null
    private var isAssActive = false

    private val fittedContainer = object : FrameLayout(context) {
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val measured = mMeasureHelper.doMeasure(widthMeasureSpec, heightMeasureSpec)
            val childWidthSpec = MeasureSpec.makeMeasureSpec(measured[0].coerceAtLeast(0), MeasureSpec.EXACTLY)
            val childHeightSpec = MeasureSpec.makeMeasureSpec(measured[1].coerceAtLeast(0), MeasureSpec.EXACTLY)
            measureChildren(childWidthSpec, childHeightSpec)
            setMeasuredDimension(measured[0].coerceAtLeast(0), measured[1].coerceAtLeast(0))
        }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            if (w > 0 && h > 0) {
                onSurfaceSizeChangedListener?.invoke(w, h)
            }
        }
    }

    init {
        addView(
            fittedContainer,
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT, Gravity.CENTER)
        )
        visibility = GONE
    }

    @OptIn(UnstableApi::class)
    fun attachAssHandler(
        assHandler: AssHandler,
        onSurfaceSizeChanged: (width: Int, height: Int) -> Unit
    ) {
        detachAssHandler()
        onSurfaceSizeChangedListener = onSurfaceSizeChanged
        val subtitleView = AssSubtitleView(context, assHandler)
        assSubtitleView = subtitleView
        fittedContainer.addView(
            subtitleView,
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
        )
        fittedContainer.requestLayout()
        val w = fittedContainer.width
        val h = fittedContainer.height
        if (w > 0 && h > 0) {
            onSurfaceSizeChanged(w, h)
        }
    }

    fun detachAssHandler() {
        onSurfaceSizeChangedListener = null
        assSubtitleView?.let {
            fittedContainer.removeView(it)
        }
        assSubtitleView = null
        isAssActive = false
        visibility = GONE
    }

    fun setAssActive(active: Boolean) {
        isAssActive = active
        visibility = if (active && assSubtitleView != null) VISIBLE else GONE
        if (active && fittedContainer.width > 0 && fittedContainer.height > 0) {
            onSurfaceSizeChangedListener?.invoke(fittedContainer.width, fittedContainer.height)
        }
    }

    fun setScreenScale(screenScale: VideoScreenScale) {
        mMeasureHelper.mScreenScale = screenScale
        fittedContainer.requestLayout()
    }

    fun setVideoRotation(degree: Int) {
        mMeasureHelper.mVideoDegree = degree
        fittedContainer.requestLayout()
    }

    override fun attach(controlWrapper: ControlWrapper) {
    }

    override fun getView() = this

    override fun onVisibilityChanged(isVisible: Boolean) {
    }

    override fun onPlayStateChanged(playState: PlayState) {
        if (playState == PlayState.STATE_IDLE) {
            detachAssHandler()
        }
    }

    override fun onProgressChanged(duration: Long, position: Long) {
    }

    override fun onLockStateChanged(isLocked: Boolean) {
    }

    override fun onVideoSizeChanged(videoSize: Point) {
        if (videoSize.x > 0 && videoSize.y > 0) {
            mMeasureHelper.mVideoWidth = videoSize.x
            mMeasureHelper.mVideoHeight = videoSize.y
            fittedContainer.requestLayout()
        }
    }

    override fun onPopupModeChanged(isPopup: Boolean) {
        fittedContainer.post { fittedContainer.requestLayout() }
    }
}
