package com.xyoye.player.controller.setting

import android.content.Context
import android.util.AttributeSet
import android.view.KeyEvent
import android.view.View
import androidx.core.view.isGone
import androidx.core.view.isVisible
import com.google.android.material.slider.LabelFormatter
import com.xyoye.common_component.config.PlayerConfig
import com.xyoye.data_component.enums.SettingViewType
import com.xyoye.player.controller.video.VideoSpeedLabelHelper
import com.xyoye.player.info.PlayerInitializer
import com.xyoye.player_component.R
import com.xyoye.player_component.databinding.LayoutSettingVideoSpeedBinding
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Created by xyoye on 2022/10/12
 */

class SettingVideoSpeedView(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : BaseSettingView<LayoutSettingVideoSpeedBinding>(context, attrs, defStyleAttr) {

    private val presetChips by lazy {
        listOf(
            viewBinding.tvSpeed050 to 0.5f,
            viewBinding.tvSpeed075 to 0.75f,
            viewBinding.tvSpeed100 to 1.0f,
            viewBinding.tvSpeed125 to 1.25f,
            viewBinding.tvSpeed150 to 1.5f,
            viewBinding.tvSpeed175 to 1.75f,
            viewBinding.tvSpeed200 to 2.0f,
            viewBinding.tvSpeed300 to 3.0f
        )
    }

    private val focusableViews by lazy {
        arrayOf(
            viewBinding.resetTv,
            viewBinding.tvSpeed050,
            viewBinding.tvSpeed075,
            viewBinding.tvSpeed100,
            viewBinding.tvSpeed125,
            viewBinding.tvSpeed150,
            viewBinding.tvSpeed175,
            viewBinding.tvSpeed200,
            viewBinding.tvSpeed300,
            viewBinding.speedSlider,
            viewBinding.tvResetPressSpeed,
            viewBinding.sliderPressSpeed
        )
    }

    private val defaultFocusView by lazy { viewBinding.speedSlider }

    init {
        initVideoSpeed()
    }

    override fun getLayoutId() = R.layout.layout_setting_video_speed

    override fun getSettingViewType() = SettingViewType.VIDEO_SPEED

    override fun onViewShowed() {
        val currentSpeed = VideoSpeedLabelHelper.snapToSliderRange(PlayerInitializer.Player.videoSpeed)
        val currentPressSpeed = VideoSpeedLabelHelper.snapToSliderRange(PlayerInitializer.Player.pressVideoSpeed)

        viewBinding.speedSlider.value = currentSpeed
        viewBinding.speedSlider.labelBehavior = LabelFormatter.LABEL_VISIBLE
        viewBinding.resetTv.isGone = VideoSpeedLabelHelper.isDefaultSpeed(currentSpeed)

        viewBinding.sliderPressSpeed.value = currentPressSpeed
        viewBinding.sliderPressSpeed.labelBehavior = LabelFormatter.LABEL_VISIBLE
        viewBinding.tvResetPressSpeed.isGone = currentPressSpeed == PlayerInitializer.Player.DEFAULT_PRESS_SPEED

        updatePresetSelection(currentSpeed)

        val selectedChip = presetChips.firstOrNull { abs(it.second - currentSpeed) < 0.005f }?.first
        (selectedChip ?: viewBinding.speedSlider).requestFocus()
    }

    override fun onViewHide() {
        viewBinding.speedSlider.labelBehavior = LabelFormatter.LABEL_WITHIN_BOUNDS
        viewBinding.speedSlider.clearFocus()

        viewBinding.sliderPressSpeed.labelBehavior = LabelFormatter.LABEL_WITHIN_BOUNDS
        viewBinding.sliderPressSpeed.clearFocus()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (isSettingShowing().not()) {
            return false
        }

        val isSliderFocused = viewBinding.speedSlider.isFocused || viewBinding.sliderPressSpeed.isFocused
        if (isSliderFocused && (keyCode == KeyEvent.KEYCODE_DPAD_LEFT || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT)) {
            return true
        }

        if (keyCode == KeyEvent.KEYCODE_DPAD_UP || keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
            findPreviousFocus().requestFocus()
        } else if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
            findNextFocus().requestFocus()
        } else if (keyCode != KeyEvent.KEYCODE_DPAD_CENTER) {
            defaultFocusView.requestFocus()
        }
        return true
    }

    private fun initVideoSpeed() {
        for ((chipView, speed) in presetChips) {
            chipView.setOnClickListener {
                viewBinding.speedSlider.value = speed
            }
        }

        viewBinding.speedSlider.addOnChangeListener { _, approximation, _ ->
            val value = (approximation * 100).roundToInt() / 100f
            viewBinding.resetTv.isGone = VideoSpeedLabelHelper.isDefaultSpeed(value)
            updatePresetSelection(value)

            PlayerConfig.putNewVideoSpeed(value)
            PlayerInitializer.Player.videoSpeed = value
            mControlWrapper.setSpeed(value)
        }

        viewBinding.resetTv.setOnClickListener {
            viewBinding.speedSlider.value = PlayerInitializer.Player.DEFAULT_SPEED
            viewBinding.tvSpeed100.requestFocus()
        }

        viewBinding.sliderPressSpeed.addOnChangeListener { _, approximation, _ ->
            val value = (approximation * 100).roundToInt() / 100f
            viewBinding.tvResetPressSpeed.isGone = value == PlayerInitializer.Player.DEFAULT_PRESS_SPEED

            PlayerConfig.putPressVideoSpeed(value)
            PlayerInitializer.Player.pressVideoSpeed = value
        }

        viewBinding.tvResetPressSpeed.setOnClickListener {
            viewBinding.sliderPressSpeed.value = PlayerInitializer.Player.DEFAULT_PRESS_SPEED
            viewBinding.sliderPressSpeed.requestFocus()
        }
    }

    private fun updatePresetSelection(speed: Float) {
        for ((chipView, preset) in presetChips) {
            chipView.isSelected = abs(preset - speed) < 0.005f
        }
    }

    private fun findNextFocus(): View {
        val currentFocusView = focusableViews.firstOrNull { it.isFocused }
            ?: return defaultFocusView

        val nextFocusAbleViews = focusableViews.filter { it.isVisible }
        val index = nextFocusAbleViews.indexOf(currentFocusView)
        if (index == -1) {
            return defaultFocusView
        }

        if (index == nextFocusAbleViews.size - 1) {
            return nextFocusAbleViews.first()
        }
        return nextFocusAbleViews[index + 1]
    }

    private fun findPreviousFocus(): View {
        val currentFocusView = focusableViews.firstOrNull { it.isFocused }
            ?: return defaultFocusView

        val previousFocusAbleViews = focusableViews.filter { it.isVisible }
        val index = previousFocusAbleViews.indexOf(currentFocusView)
        if (index == -1) {
            return defaultFocusView
        }

        if (index == 0) {
            return previousFocusAbleViews.last()
        }
        return previousFocusAbleViews[index - 1]
    }
}