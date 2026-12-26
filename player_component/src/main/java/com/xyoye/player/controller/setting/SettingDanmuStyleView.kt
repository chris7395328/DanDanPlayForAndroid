package com.xyoye.player.controller.setting

import android.content.Context
import android.util.AttributeSet
import android.view.KeyEvent
import android.view.View
import androidx.core.view.isVisible
import com.xyoye.common_component.config.DanmuConfig
import com.xyoye.common_component.extension.observeProgressChange
import com.xyoye.data_component.enums.SettingViewType
import com.xyoye.player.controller.danmu.DanmuStyleHelper
import com.xyoye.player.info.PlayerInitializer
import com.xyoye.player_component.R
import com.xyoye.player_component.databinding.LayoutSettingDanmuStyleBinding

/**
 * Created by xyoye on 2022/1/10
 */

class SettingDanmuStyleView(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : BaseSettingView<LayoutSettingDanmuStyleBinding>(context, attrs, defStyleAttr) {

    private val areaPresetViews by lazy {
        listOf(
            viewBinding.tvAreaQuarter to 25,
            viewBinding.tvAreaHalf to 50,
            viewBinding.tvAreaThreeQuarter to 75,
            viewBinding.tvAreaSubtitleSafe to 85,
            viewBinding.tvAreaFull to 100
        )
    }

    init {
        initSettingListener()
    }

    override fun getLayoutId() = R.layout.layout_setting_danmu_style

    override fun getSettingViewType() = SettingViewType.DANMU_STYLE

    override fun onViewShow() {
        applyDanmuStyleStatus()
    }

    override fun onViewHide() {
        viewBinding.playerSettingNsv.focusedChild?.clearFocus()
    }

    override fun onViewShowed() {
        viewBinding.danmuAreaSb.requestFocus()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (isSettingShowing().not()) {
            return false
        }

        handleKeyCode(keyCode)
        return true
    }

    private fun applyDanmuStyleStatus() {
        // 显示区域
        val danmuAreaPercent = PlayerInitializer.Danmu.area.coerceIn(
            DanmuStyleHelper.MIN_AREA_PERCENT,
            DanmuStyleHelper.MAX_AREA_PERCENT
        )
        viewBinding.danmuAreaTv.text = "$danmuAreaPercent%"
        viewBinding.danmuAreaSb.progress = danmuAreaPercent - DanmuStyleHelper.MIN_AREA_PERCENT
        updateAreaPresetSelection(danmuAreaPercent)

        // 文字大小
        val danmuSizePercent = PlayerInitializer.Danmu.size
        viewBinding.danmuSizeTv.text = "$danmuSizePercent%"
        viewBinding.danmuSizeSb.progress = danmuSizePercent

        // 弹幕速度
        val danmuSpeedPercent = PlayerInitializer.Danmu.speed
        viewBinding.danmuSpeedTv.text = "$danmuSpeedPercent%"
        viewBinding.danmuSpeedSb.progress = danmuSpeedPercent

        // 弹幕透明度
        val danmuAlphaPercent = PlayerInitializer.Danmu.alpha
        viewBinding.danmuAlphaTv.text = "$danmuAlphaPercent%"
        viewBinding.danmuAlphaSb.progress = danmuAlphaPercent

        // 弹幕描边宽度
        val danmuStokePercent = PlayerInitializer.Danmu.stoke
        viewBinding.danmuStokeTv.text = "$danmuStokePercent%"
        viewBinding.danmuStokeSb.progress = danmuStokePercent

        // 弹幕阴影强度
        val danmuShadowPercent = PlayerInitializer.Danmu.shadow
        viewBinding.danmuShadowTv.text = "$danmuShadowPercent%"
        viewBinding.danmuShadowSb.progress = danmuShadowPercent

        // 行间距
        val danmuLineSpacingPercent = PlayerInitializer.Danmu.lineSpacing
        viewBinding.danmuLineSpacingTv.text = "$danmuLineSpacingPercent%"
        viewBinding.danmuLineSpacingSb.progress = danmuLineSpacingPercent

        // 顶部边距
        val danmuTopMarginPercent = PlayerInitializer.Danmu.topMargin
        viewBinding.danmuTopMarginTv.text = "$danmuTopMarginPercent%"
        viewBinding.danmuTopMarginSb.progress = danmuTopMarginPercent

        // 弹幕字体加粗
        viewBinding.danmuBoldSw.isChecked = PlayerInitializer.Danmu.bold

        // 倍速播放时弹幕滚动速度跟随倍速
        viewBinding.danmuSpeedFollowSw.isChecked = PlayerInitializer.Danmu.speedFollowVideo

        viewBinding.tvResetDanmuConfig.isVisible = isConfigChanged()
    }

    private fun initSettingListener() {
        viewBinding.tvResetDanmuConfig.setOnClickListener {
            resetConfig()
        }

        areaPresetViews.forEach { (view, percent) ->
            view.setOnClickListener {
                updateArea(percent)
            }
        }

        viewBinding.danmuAreaSb.observeProgressChange { progress ->
            updateArea(progress + DanmuStyleHelper.MIN_AREA_PERCENT)
        }

        viewBinding.danmuSizeSb.observeProgressChange { updateSize(it) }
        viewBinding.danmuSpeedSb.observeProgressChange { updateSpeed(it) }
        viewBinding.danmuAlphaSb.observeProgressChange { updateAlpha(it) }
        viewBinding.danmuStokeSb.observeProgressChange { updateStroke(it) }
        viewBinding.danmuShadowSb.observeProgressChange { updateShadow(it) }
        viewBinding.danmuLineSpacingSb.observeProgressChange { updateLineSpacing(it) }
        viewBinding.danmuTopMarginSb.observeProgressChange { updateTopMargin(it) }

        viewBinding.danmuBoldSw.setOnCheckedChangeListener { _, isChecked ->
            updateBold(isChecked)
        }

        viewBinding.danmuSpeedFollowSw.setOnCheckedChangeListener { _, isChecked ->
            updateSpeedFollowVideo(isChecked)
        }
    }

    private fun updateAreaPresetSelection(percent: Int) {
        areaPresetViews.forEach { (view, value) ->
            view.isSelected = value == percent
        }
    }

    private fun updateArea(percent: Int) {
        val clamped = percent.coerceIn(
            DanmuStyleHelper.MIN_AREA_PERCENT,
            DanmuStyleHelper.MAX_AREA_PERCENT
        )
        if (PlayerInitializer.Danmu.area == clamped) {
            updateAreaPresetSelection(clamped)
            return
        }

        viewBinding.danmuAreaTv.text = "$clamped%"
        viewBinding.danmuAreaSb.progress = clamped - DanmuStyleHelper.MIN_AREA_PERCENT
        updateAreaPresetSelection(clamped)

        DanmuConfig.putDanmuArea(clamped)
        PlayerInitializer.Danmu.area = clamped
        mControlWrapper.updateDanmuArea()
        onConfigChanged()
    }

    private fun updateSize(progress: Int) {
        if (PlayerInitializer.Danmu.size == progress) return
        viewBinding.danmuSizeTv.text = "$progress%"
        viewBinding.danmuSizeSb.progress = progress

        DanmuConfig.putDanmuSize(progress)
        PlayerInitializer.Danmu.size = progress
        mControlWrapper.updateDanmuSize()
        onConfigChanged()
    }

    private fun updateSpeed(progress: Int) {
        if (PlayerInitializer.Danmu.speed == progress) return
        viewBinding.danmuSpeedTv.text = "$progress%"
        viewBinding.danmuSpeedSb.progress = progress

        DanmuConfig.putDanmuSpeed(progress)
        PlayerInitializer.Danmu.speed = progress
        mControlWrapper.updateDanmuSpeed()
        onConfigChanged()
    }

    private fun updateAlpha(progress: Int) {
        if (PlayerInitializer.Danmu.alpha == progress) return
        viewBinding.danmuAlphaTv.text = "$progress%"
        viewBinding.danmuAlphaSb.progress = progress

        DanmuConfig.putDanmuAlpha(progress)
        PlayerInitializer.Danmu.alpha = progress
        mControlWrapper.updateDanmuAlpha()
        onConfigChanged()
    }

    private fun updateStroke(progress: Int) {
        if (PlayerInitializer.Danmu.stoke == progress) return
        viewBinding.danmuStokeTv.text = "$progress%"
        viewBinding.danmuStokeSb.progress = progress

        DanmuConfig.putDanmuStoke(progress)
        PlayerInitializer.Danmu.stoke = progress
        mControlWrapper.updateDanmuStoke()
        onConfigChanged()
    }

    private fun updateShadow(progress: Int) {
        if (PlayerInitializer.Danmu.shadow == progress) return
        viewBinding.danmuShadowTv.text = "$progress%"
        viewBinding.danmuShadowSb.progress = progress

        DanmuConfig.putDanmuShadow(progress)
        PlayerInitializer.Danmu.shadow = progress
        mControlWrapper.updateDanmuShadow()
        onConfigChanged()
    }

    private fun updateLineSpacing(progress: Int) {
        if (PlayerInitializer.Danmu.lineSpacing == progress) return
        viewBinding.danmuLineSpacingTv.text = "$progress%"
        viewBinding.danmuLineSpacingSb.progress = progress

        DanmuConfig.putDanmuLineSpacing(progress)
        PlayerInitializer.Danmu.lineSpacing = progress
        mControlWrapper.updateDanmuLineSpacing()
        onConfigChanged()
    }

    private fun updateTopMargin(progress: Int) {
        if (PlayerInitializer.Danmu.topMargin == progress) return
        viewBinding.danmuTopMarginTv.text = "$progress%"
        viewBinding.danmuTopMarginSb.progress = progress

        DanmuConfig.putDanmuTopMargin(progress)
        PlayerInitializer.Danmu.topMargin = progress
        mControlWrapper.updateDanmuTopMargin()
        onConfigChanged()
    }

    private fun updateBold(isBold: Boolean) {
        if (PlayerInitializer.Danmu.bold == isBold) return
        viewBinding.danmuBoldSw.isChecked = isBold
        DanmuConfig.putDanmuBold(isBold)
        PlayerInitializer.Danmu.bold = isBold
        mControlWrapper.updateDanmuBold()
        onConfigChanged()
    }

    private fun updateSpeedFollowVideo(follow: Boolean) {
        if (PlayerInitializer.Danmu.speedFollowVideo == follow) return
        viewBinding.danmuSpeedFollowSw.isChecked = follow
        DanmuConfig.putDanmuSpeedFollowVideo(follow)
        PlayerInitializer.Danmu.speedFollowVideo = follow
        mControlWrapper.updateDanmuSpeed()
        onConfigChanged()
    }

    private fun resetConfig() {
        updateArea(PlayerInitializer.Danmu.DEFAULT_AREA)
        updateSize(PlayerInitializer.Danmu.DEFAULT_SIZE)
        updateSpeed(PlayerInitializer.Danmu.DEFAULT_SPEED)
        updateAlpha(PlayerInitializer.Danmu.DEFAULT_ALPHA)
        updateStroke(PlayerInitializer.Danmu.DEFAULT_STOKE)
        updateShadow(PlayerInitializer.Danmu.DEFAULT_SHADOW)
        updateLineSpacing(PlayerInitializer.Danmu.DEFAULT_LINE_SPACING)
        updateTopMargin(PlayerInitializer.Danmu.DEFAULT_TOP_MARGIN)
        updateBold(PlayerInitializer.Danmu.DEFAULT_BOLD)
        updateSpeedFollowVideo(PlayerInitializer.Danmu.DEFAULT_SPEED_FOLLOW_VIDEO)
    }

    private fun onConfigChanged() {
        viewBinding.tvResetDanmuConfig.isVisible = isConfigChanged()
    }

    private fun isConfigChanged(): Boolean {
        return PlayerInitializer.Danmu.offsetPosition != PlayerInitializer.Danmu.DEFAULT_POSITION
            || PlayerInitializer.Danmu.area != PlayerInitializer.Danmu.DEFAULT_AREA
            || PlayerInitializer.Danmu.size != PlayerInitializer.Danmu.DEFAULT_SIZE
            || PlayerInitializer.Danmu.alpha != PlayerInitializer.Danmu.DEFAULT_ALPHA
            || PlayerInitializer.Danmu.stoke != PlayerInitializer.Danmu.DEFAULT_STOKE
            || PlayerInitializer.Danmu.speed != PlayerInitializer.Danmu.DEFAULT_SPEED
            || PlayerInitializer.Danmu.shadow != PlayerInitializer.Danmu.DEFAULT_SHADOW
            || PlayerInitializer.Danmu.lineSpacing != PlayerInitializer.Danmu.DEFAULT_LINE_SPACING
            || PlayerInitializer.Danmu.topMargin != PlayerInitializer.Danmu.DEFAULT_TOP_MARGIN
            || PlayerInitializer.Danmu.bold != PlayerInitializer.Danmu.DEFAULT_BOLD
            || PlayerInitializer.Danmu.speedFollowVideo != PlayerInitializer.Danmu.DEFAULT_SPEED_FOLLOW_VIDEO
    }

    private fun handleKeyCode(keyCode: Int) {
        val chips = areaPresetViews.map { it.first }
        val focusedChipIndex = chips.indexOfFirst { it.hasFocus() }
        if (focusedChipIndex >= 0) {
            when (keyCode) {
                KeyEvent.KEYCODE_DPAD_LEFT -> {
                    val prev = if (focusedChipIndex == 0) chips.lastIndex else focusedChipIndex - 1
                    chips[prev].requestFocus()
                }
                KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    val next = (focusedChipIndex + 1) % chips.size
                    chips[next].requestFocus()
                }
                KeyEvent.KEYCODE_DPAD_UP -> {
                    if (isConfigChanged()) {
                        viewBinding.tvResetDanmuConfig.requestFocus()
                    } else {
                        viewBinding.danmuSpeedFollowSw.requestFocus()
                    }
                }
                KeyEvent.KEYCODE_DPAD_DOWN -> viewBinding.danmuAreaSb.requestFocus()
            }
            return
        }

        val orderedRows = mutableListOf<View>().apply {
            if (isConfigChanged()) {
                add(viewBinding.tvResetDanmuConfig)
            }
            add(viewBinding.tvAreaQuarter)
            add(viewBinding.danmuAreaSb)
            add(viewBinding.danmuSizeSb)
            add(viewBinding.danmuSpeedSb)
            add(viewBinding.danmuAlphaSb)
            add(viewBinding.danmuStokeSb)
            add(viewBinding.danmuShadowSb)
            add(viewBinding.danmuLineSpacingSb)
            add(viewBinding.danmuTopMarginSb)
            add(viewBinding.danmuBoldSw)
            add(viewBinding.danmuSpeedFollowSw)
        }

        val currentIndex = orderedRows.indexOfFirst { it.hasFocus() }
        if (currentIndex < 0) {
            viewBinding.danmuAreaSb.requestFocus()
            return
        }
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> {
                val prev = if (currentIndex == 0) orderedRows.lastIndex else currentIndex - 1
                orderedRows[prev].requestFocus()
            }
            KeyEvent.KEYCODE_DPAD_DOWN -> {
                val next = (currentIndex + 1) % orderedRows.size
                orderedRows[next].requestFocus()
            }
        }
    }
}