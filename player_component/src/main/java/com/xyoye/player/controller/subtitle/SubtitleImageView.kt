package com.xyoye.player.controller.subtitle

import android.content.Context
import android.graphics.Point
import android.util.AttributeSet
import android.view.Gravity
import android.widget.FrameLayout
import androidx.annotation.OptIn
import androidx.media3.common.text.Cue
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.SubtitleView
import com.xyoye.data_component.enums.PlayState
import com.xyoye.data_component.enums.VideoScreenScale
import com.xyoye.player.controller.video.InterControllerView
import com.xyoye.player.info.PlayerInitializer
import com.xyoye.player.utils.RenderMeasureHelper
import com.xyoye.player.wrapper.ControlWrapper

/**
 * Created by xyoye on 2020/12/21.
 *
 * 仅用于显示Media3/ExoPlayer内置字幕中的图片字幕（PGS/VobSub等）
 */

@OptIn(UnstableApi::class)
class SubtitleImageView(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : FrameLayout(context, attrs, defStyleAttr), InterControllerView {

    private lateinit var mControlWrapper: ControlWrapper
    private val mMeasureHelper = RenderMeasureHelper().apply {
        mScreenScale = PlayerInitializer.screenScale
    }
    private val fittedContainer = object : FrameLayout(context) {
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val measured = mMeasureHelper.doMeasure(widthMeasureSpec, heightMeasureSpec)
            val childWidthSpec = MeasureSpec.makeMeasureSpec(measured[0].coerceAtLeast(0), MeasureSpec.EXACTLY)
            val childHeightSpec = MeasureSpec.makeMeasureSpec(measured[1].coerceAtLeast(0), MeasureSpec.EXACTLY)
            measureChildren(childWidthSpec, childHeightSpec)
            setMeasuredDimension(measured[0].coerceAtLeast(0), measured[1].coerceAtLeast(0))
        }
    }
    private val subtitleView = SubtitleView(context)

    private var lastCues: List<Cue>? = null

    init {
        subtitleView.setUserDefaultStyle()
        subtitleView.setUserDefaultTextSize()
        fittedContainer.addView(
            subtitleView,
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
        )
        addView(
            fittedContainer,
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT, Gravity.CENTER)
        )
    }

    override fun attach(controlWrapper: ControlWrapper) {
        mControlWrapper = controlWrapper
    }

    override fun getView() = this

    override fun onVisibilityChanged(isVisible: Boolean) {

    }

    override fun onPlayStateChanged(playState: PlayState) {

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

    fun setScreenScale(screenScale: VideoScreenScale) {
        mMeasureHelper.mScreenScale = screenScale
        fittedContainer.requestLayout()
    }

    fun setVideoRotation(degree: Int) {
        mMeasureHelper.mVideoDegree = degree
        fittedContainer.requestLayout()
    }

    override fun onPopupModeChanged(isPopup: Boolean) {
        fittedContainer.post { fittedContainer.requestLayout() }
    }

    fun isEmptySubtitle() = lastCues.isNullOrEmpty()

    fun setSubtitle(cues: List<Cue>?) {
        lastCues = cues
        subtitleView.setCues(cues)
    }
}