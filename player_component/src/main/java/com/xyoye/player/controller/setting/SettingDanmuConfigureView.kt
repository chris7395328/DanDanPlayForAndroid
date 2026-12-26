package com.xyoye.player.controller.setting

import android.content.Context
import android.util.AttributeSet
import android.view.KeyEvent
import android.view.inputmethod.EditorInfo
import androidx.core.view.isVisible
import com.kuaishou.akdanmaku.data.DanmakuItemData
import com.xyoye.common_component.config.DanmuConfig
import com.xyoye.common_component.utils.hideKeyboard
import com.xyoye.data_component.enums.DanmakuLanguage
import com.xyoye.data_component.enums.SettingViewType
import com.xyoye.player.info.PlayerInitializer
import com.xyoye.player_component.R
import com.xyoye.player_component.databinding.LayoutSettingDanmuConfigureBinding

/**
 * Created by xyoye on 2022/10/18
 */

class SettingDanmuConfigureView(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : BaseSettingView<LayoutSettingDanmuConfigureBinding>(context, attrs, defStyleAttr) {

    private var settingMode = DanmakuItemData.DANMAKU_MODE_ROLLING

    init {
        initView()
    }

    override fun getLayoutId() = R.layout.layout_setting_danmu_configure

    override fun getSettingViewType() = SettingViewType.DANMU_CONFIGURE

    override fun onViewShow() {
        updateLanguage(PlayerInitializer.Danmu.language)
        viewBinding.switchAllowOverlap.isChecked = PlayerInitializer.Danmu.allowOverlap
        viewBinding.switchMergeDuplicate.isChecked = PlayerInitializer.Danmu.mergeDuplicate
        viewBinding.switchBlockColorful.isChecked = PlayerInitializer.Danmu.blockColorful
        applyDanmuConfigureStatus()
    }

    override fun onViewHide() {
        hideKeyboard(viewBinding.etScreenMaxNum)
        hideKeyboard(viewBinding.etMaxLine)
        viewBinding.playerSettingNsv.focusedChild?.clearFocus()
    }

    override fun onViewShowed() {
        viewBinding.llScrollDanmu.requestFocus()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (isSettingShowing().not()) {
            return false
        }

        handleKeyCode(keyCode)
        return true
    }

    private fun initView() {
        viewBinding.tvLanguageOrigin.setOnClickListener {
            updateLanguage(DanmakuLanguage.ORIGINAL)
            mControlWrapper.setLanguage(DanmakuLanguage.ORIGINAL)
        }

        viewBinding.tvLanguageSc.setOnClickListener {
            updateLanguage(DanmakuLanguage.SC)
            mControlWrapper.setLanguage(DanmakuLanguage.SC)
        }

        viewBinding.tvLanguageTc.setOnClickListener {
            updateLanguage(DanmakuLanguage.TC)
            mControlWrapper.setLanguage(DanmakuLanguage.TC)
        }

        viewBinding.tvKeywordBlock.setOnClickListener {
            onSettingVisibilityChanged(false)
            mControlWrapper.showSettingView(SettingViewType.KEYWORD_BLOCK)
        }

        viewBinding.llScrollDanmu.setOnFocusChangeListener { _, hasFocus ->
            if (hasFocus) {
                settingMode = DanmakuItemData.DANMAKU_MODE_ROLLING
                applyDanmuConfigureStatus()
            }
        }

        viewBinding.llTopDanmu.setOnFocusChangeListener { _, hasFocus ->
            if (hasFocus) {
                settingMode = DanmakuItemData.DANMAKU_MODE_CENTER_TOP
                applyDanmuConfigureStatus()
            }
        }

        viewBinding.llBottomDanmu.setOnFocusChangeListener { _, hasFocus ->
            if (hasFocus) {
                settingMode = DanmakuItemData.DANMAKU_MODE_CENTER_BOTTOM
                applyDanmuConfigureStatus()
            }
        }

        viewBinding.switchDanmuEnable.setOnCheckedChangeListener { _, isChecked ->
            updateDanmuEnable(isChecked)
        }

        viewBinding.switchAllowOverlap.setOnCheckedChangeListener { _, isChecked ->
            if (PlayerInitializer.Danmu.allowOverlap != isChecked) {
                PlayerInitializer.Danmu.allowOverlap = isChecked
                DanmuConfig.putDanmuAllowOverlap(isChecked)
                mControlWrapper.updateDanmuAllowOverlap()
            }
        }

        viewBinding.switchMergeDuplicate.setOnCheckedChangeListener { _, isChecked ->
            if (PlayerInitializer.Danmu.mergeDuplicate != isChecked) {
                PlayerInitializer.Danmu.mergeDuplicate = isChecked
                DanmuConfig.putDanmuMergeDuplicate(isChecked)
                mControlWrapper.updateDanmuMergeDuplicate()
            }
        }

        viewBinding.switchBlockColorful.setOnCheckedChangeListener { _, isChecked ->
            if (PlayerInitializer.Danmu.blockColorful != isChecked) {
                PlayerInitializer.Danmu.blockColorful = isChecked
                DanmuConfig.putDanmuBlockColorful(isChecked)
                mControlWrapper.updateDanmuBlockColorful()
            }
        }

        viewBinding.tvLineNoLimit.setOnClickListener {
            viewBinding.etMaxLine.clearFocus()
            updateMaxLine(PlayerInitializer.Danmu.DEFAULT_MAX_LINE)
        }

        viewBinding.etMaxLine.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                val maxLineText = viewBinding.etMaxLine.text.toString()
                var newMaxLine = maxLineText.toIntOrNull()
                    ?: PlayerInitializer.Danmu.DEFAULT_MAX_LINE
                newMaxLine =
                    if (newMaxLine <= 0) PlayerInitializer.Danmu.DEFAULT_MAX_LINE else newMaxLine

                updateMaxLine(newMaxLine)
                hideKeyboard(viewBinding.etMaxLine)
                return@setOnEditorActionListener true
            }
            return@setOnEditorActionListener false
        }

        viewBinding.tvScreenNoLimit.setOnClickListener {
            viewBinding.etScreenMaxNum.clearFocus()
            updateScreenLimit(PlayerInitializer.Danmu.DEFAULT_MAX_NUM)
        }

        viewBinding.tvScreenAutoLimit.setOnClickListener {
            viewBinding.etScreenMaxNum.clearFocus()
            updateScreenLimit(-1)
        }

        viewBinding.etScreenMaxNum.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                val maxNumText = viewBinding.etScreenMaxNum.text.toString()
                val newMaxNum = maxNumText.toIntOrNull() ?: PlayerInitializer.Danmu.DEFAULT_MAX_NUM

                updateScreenLimit(newMaxNum)
                hideKeyboard(viewBinding.etScreenMaxNum)
                return@setOnEditorActionListener true
            }
            return@setOnEditorActionListener false
        }
    }

    private fun applyDanmuConfigureStatus() {
        when (settingMode) {
            DanmakuItemData.DANMAKU_MODE_ROLLING -> applyScrollDanmuConfigure()
            DanmakuItemData.DANMAKU_MODE_CENTER_TOP -> applyTopDanmuConfigure()
            DanmakuItemData.DANMAKU_MODE_CENTER_BOTTOM -> applyBottomDanmuConfigure()
        }
    }

    private fun applyScrollDanmuConfigure() {
        viewBinding.tvLineLimitTips.text = "滚动弹幕行数限制"
        viewBinding.tvDanmuEnableTips.text = "启用滚动弹幕"
        viewBinding.groupScreenLimit.isVisible = true
        viewBinding.switchDanmuEnable.isChecked = PlayerInitializer.Danmu.mobileDanmu
        if (PlayerInitializer.Danmu.maxScrollLine == PlayerInitializer.Danmu.DEFAULT_MAX_LINE) {
            viewBinding.tvLineNoLimit.isSelected = true
            viewBinding.etMaxLine.setText("")
        } else {
            viewBinding.tvLineNoLimit.isSelected = false
            viewBinding.etMaxLine.setText(PlayerInitializer.Danmu.maxScrollLine.toString())
        }

        when (PlayerInitializer.Danmu.maxNum) {
            PlayerInitializer.Danmu.DEFAULT_MAX_NUM -> {
                viewBinding.tvScreenNoLimit.isSelected = true
                viewBinding.tvScreenAutoLimit.isSelected = false
                viewBinding.etScreenMaxNum.setText("")
            }
            -1 -> {
                viewBinding.tvScreenNoLimit.isSelected = false
                viewBinding.tvScreenAutoLimit.isSelected = true
                viewBinding.etScreenMaxNum.setText("")
            }
            else -> {
                viewBinding.tvScreenNoLimit.isSelected = false
                viewBinding.tvScreenAutoLimit.isSelected = false
                viewBinding.etScreenMaxNum.setText(PlayerInitializer.Danmu.maxNum.toString())
            }
        }
    }

    private fun applyTopDanmuConfigure() {
        viewBinding.tvLineLimitTips.text = "顶部弹幕行数限制"
        viewBinding.tvDanmuEnableTips.text = "启用顶部弹幕"
        viewBinding.groupScreenLimit.isVisible = false
        viewBinding.switchDanmuEnable.isChecked = PlayerInitializer.Danmu.topDanmu
        if (PlayerInitializer.Danmu.maxTopLine == PlayerInitializer.Danmu.DEFAULT_MAX_LINE) {
            viewBinding.tvLineNoLimit.isSelected = true
            viewBinding.etMaxLine.setText("")
        } else {
            viewBinding.tvLineNoLimit.isSelected = false
            viewBinding.etMaxLine.setText(PlayerInitializer.Danmu.maxTopLine.toString())
        }
    }

    private fun applyBottomDanmuConfigure() {
        viewBinding.tvLineLimitTips.text = "底部弹幕行数限制"
        viewBinding.tvDanmuEnableTips.text = "启用底部弹幕"
        viewBinding.groupScreenLimit.isVisible = false
        viewBinding.switchDanmuEnable.isChecked = PlayerInitializer.Danmu.bottomDanmu
        if (PlayerInitializer.Danmu.maxBottomLine == PlayerInitializer.Danmu.DEFAULT_MAX_LINE) {
            viewBinding.tvLineNoLimit.isSelected = true
            viewBinding.etMaxLine.setText("")
        } else {
            viewBinding.tvLineNoLimit.isSelected = false
            viewBinding.etMaxLine.setText(PlayerInitializer.Danmu.maxBottomLine.toString())
        }
    }

    private fun updateDanmuEnable(enable: Boolean) {
        when (settingMode) {
            DanmakuItemData.DANMAKU_MODE_ROLLING -> {
                PlayerInitializer.Danmu.mobileDanmu = enable
                DanmuConfig.putShowMobileDanmu(enable)
                mControlWrapper.updateMobileDanmuState()
            }
            DanmakuItemData.DANMAKU_MODE_CENTER_TOP -> {
                PlayerInitializer.Danmu.topDanmu = enable
                DanmuConfig.putShowTopDanmu(enable)
                mControlWrapper.updateTopDanmuState()
            }
            DanmakuItemData.DANMAKU_MODE_CENTER_BOTTOM -> {
                PlayerInitializer.Danmu.bottomDanmu = enable
                DanmuConfig.putShowBottomDanmu(enable)
                mControlWrapper.updateBottomDanmuState()
            }
        }
    }

    private fun updateMaxLine(line: Int) {
        when (settingMode) {
            DanmakuItemData.DANMAKU_MODE_ROLLING -> {
                PlayerInitializer.Danmu.maxScrollLine = line
                DanmuConfig.putDanmuScrollMaxLine(line)
            }
            DanmakuItemData.DANMAKU_MODE_CENTER_TOP -> {
                PlayerInitializer.Danmu.maxTopLine = line
                DanmuConfig.putDanmuTopMaxLine(line)
            }
            DanmakuItemData.DANMAKU_MODE_CENTER_BOTTOM -> {
                PlayerInitializer.Danmu.maxBottomLine = line
                DanmuConfig.putDanmuBottomMaxLine(line)
            }
        }
        mControlWrapper.updateMaxLine()
        applyDanmuConfigureStatus()
    }

    private fun updateScreenLimit(limit: Int) {
        PlayerInitializer.Danmu.maxNum = limit
        DanmuConfig.putDanmuMaxCount(limit)
        mControlWrapper.updateMaxScreenNum()
        applyDanmuConfigureStatus()
    }

    private fun focusCurrentModeTab() {
        when (settingMode) {
            DanmakuItemData.DANMAKU_MODE_ROLLING -> viewBinding.llScrollDanmu.requestFocus()
            DanmakuItemData.DANMAKU_MODE_CENTER_TOP -> viewBinding.llTopDanmu.requestFocus()
            DanmakuItemData.DANMAKU_MODE_CENTER_BOTTOM -> viewBinding.llBottomDanmu.requestFocus()
        }
    }

    private fun handleKeyCode(keyCode: Int) {
        when {
            // 语言选择
            viewBinding.tvLanguageOrigin.hasFocus() -> when (keyCode) {
                KeyEvent.KEYCODE_DPAD_UP -> viewBinding.switchBlockColorful.requestFocus()
                KeyEvent.KEYCODE_DPAD_DOWN -> viewBinding.tvKeywordBlock.requestFocus()
                KeyEvent.KEYCODE_DPAD_LEFT -> viewBinding.tvLanguageTc.requestFocus()
                KeyEvent.KEYCODE_DPAD_RIGHT -> viewBinding.tvLanguageSc.requestFocus()
            }
            viewBinding.tvLanguageSc.hasFocus() -> when (keyCode) {
                KeyEvent.KEYCODE_DPAD_UP -> viewBinding.switchBlockColorful.requestFocus()
                KeyEvent.KEYCODE_DPAD_DOWN -> viewBinding.tvKeywordBlock.requestFocus()
                KeyEvent.KEYCODE_DPAD_LEFT -> viewBinding.tvLanguageOrigin.requestFocus()
                KeyEvent.KEYCODE_DPAD_RIGHT -> viewBinding.tvLanguageTc.requestFocus()
            }
            viewBinding.tvLanguageTc.hasFocus() -> when (keyCode) {
                KeyEvent.KEYCODE_DPAD_UP -> viewBinding.switchBlockColorful.requestFocus()
                KeyEvent.KEYCODE_DPAD_DOWN -> viewBinding.tvKeywordBlock.requestFocus()
                KeyEvent.KEYCODE_DPAD_LEFT -> viewBinding.tvLanguageSc.requestFocus()
                KeyEvent.KEYCODE_DPAD_RIGHT -> viewBinding.tvLanguageOrigin.requestFocus()
            }

            // 关键字屏蔽
            viewBinding.tvKeywordBlock.hasFocus() -> when (keyCode) {
                KeyEvent.KEYCODE_DPAD_UP -> viewBinding.tvLanguageOrigin.requestFocus()
                KeyEvent.KEYCODE_DPAD_DOWN -> focusCurrentModeTab()
            }

            // 弹幕类型切换
            viewBinding.llScrollDanmu.hasFocus() -> when (keyCode) {
                KeyEvent.KEYCODE_DPAD_UP -> viewBinding.tvKeywordBlock.requestFocus()
                KeyEvent.KEYCODE_DPAD_LEFT -> viewBinding.llTopDanmu.requestFocus()
                KeyEvent.KEYCODE_DPAD_RIGHT -> viewBinding.llBottomDanmu.requestFocus()
                KeyEvent.KEYCODE_DPAD_DOWN -> viewBinding.switchDanmuEnable.requestFocus()
            }
            viewBinding.llBottomDanmu.hasFocus() -> when (keyCode) {
                KeyEvent.KEYCODE_DPAD_UP -> viewBinding.tvKeywordBlock.requestFocus()
                KeyEvent.KEYCODE_DPAD_LEFT -> viewBinding.llScrollDanmu.requestFocus()
                KeyEvent.KEYCODE_DPAD_RIGHT -> viewBinding.llTopDanmu.requestFocus()
                KeyEvent.KEYCODE_DPAD_DOWN -> viewBinding.switchDanmuEnable.requestFocus()
            }
            viewBinding.llTopDanmu.hasFocus() -> when (keyCode) {
                KeyEvent.KEYCODE_DPAD_UP -> viewBinding.tvKeywordBlock.requestFocus()
                KeyEvent.KEYCODE_DPAD_LEFT -> viewBinding.llBottomDanmu.requestFocus()
                KeyEvent.KEYCODE_DPAD_RIGHT -> viewBinding.llScrollDanmu.requestFocus()
                KeyEvent.KEYCODE_DPAD_DOWN -> viewBinding.switchDanmuEnable.requestFocus()
            }

            // 当前类型开关
            viewBinding.switchDanmuEnable.hasFocus() -> when (keyCode) {
                KeyEvent.KEYCODE_DPAD_UP -> focusCurrentModeTab()
                KeyEvent.KEYCODE_DPAD_DOWN -> viewBinding.tvLineNoLimit.requestFocus()
            }

            // 行数限制
            viewBinding.tvLineNoLimit.hasFocus() -> when (keyCode) {
                KeyEvent.KEYCODE_DPAD_UP -> viewBinding.switchDanmuEnable.requestFocus()
                KeyEvent.KEYCODE_DPAD_RIGHT -> viewBinding.etMaxLine.requestFocus()
                KeyEvent.KEYCODE_DPAD_DOWN -> {
                    if (settingMode == DanmakuItemData.DANMAKU_MODE_ROLLING) {
                        viewBinding.tvScreenNoLimit.requestFocus()
                    } else {
                        viewBinding.switchAllowOverlap.requestFocus()
                    }
                }
            }
            viewBinding.etMaxLine.hasFocus() -> when (keyCode) {
                KeyEvent.KEYCODE_DPAD_UP -> viewBinding.switchDanmuEnable.requestFocus()
                KeyEvent.KEYCODE_DPAD_LEFT -> viewBinding.tvLineNoLimit.requestFocus()
                KeyEvent.KEYCODE_DPAD_DOWN -> {
                    if (settingMode == DanmakuItemData.DANMAKU_MODE_ROLLING) {
                        viewBinding.tvScreenNoLimit.requestFocus()
                    } else {
                        viewBinding.switchAllowOverlap.requestFocus()
                    }
                }
            }

            // 同屏数量限制
            viewBinding.tvScreenNoLimit.hasFocus() -> when (keyCode) {
                KeyEvent.KEYCODE_DPAD_UP -> viewBinding.tvLineNoLimit.requestFocus()
                KeyEvent.KEYCODE_DPAD_RIGHT -> viewBinding.tvScreenAutoLimit.requestFocus()
                KeyEvent.KEYCODE_DPAD_DOWN -> viewBinding.switchAllowOverlap.requestFocus()
            }
            viewBinding.tvScreenAutoLimit.hasFocus() -> when (keyCode) {
                KeyEvent.KEYCODE_DPAD_UP -> viewBinding.tvLineNoLimit.requestFocus()
                KeyEvent.KEYCODE_DPAD_LEFT -> viewBinding.tvScreenNoLimit.requestFocus()
                KeyEvent.KEYCODE_DPAD_RIGHT -> viewBinding.etScreenMaxNum.requestFocus()
                KeyEvent.KEYCODE_DPAD_DOWN -> viewBinding.switchAllowOverlap.requestFocus()
            }
            viewBinding.etScreenMaxNum.hasFocus() -> when (keyCode) {
                KeyEvent.KEYCODE_DPAD_UP -> viewBinding.tvLineNoLimit.requestFocus()
                KeyEvent.KEYCODE_DPAD_LEFT -> viewBinding.tvScreenAutoLimit.requestFocus()
                KeyEvent.KEYCODE_DPAD_DOWN -> viewBinding.switchAllowOverlap.requestFocus()
            }

            // 渲染与过滤开关
            viewBinding.switchAllowOverlap.hasFocus() -> when (keyCode) {
                KeyEvent.KEYCODE_DPAD_UP -> {
                    if (settingMode == DanmakuItemData.DANMAKU_MODE_ROLLING) {
                        viewBinding.tvScreenNoLimit.requestFocus()
                    } else {
                        viewBinding.tvLineNoLimit.requestFocus()
                    }
                }
                KeyEvent.KEYCODE_DPAD_DOWN -> viewBinding.switchMergeDuplicate.requestFocus()
            }
            viewBinding.switchMergeDuplicate.hasFocus() -> when (keyCode) {
                KeyEvent.KEYCODE_DPAD_UP -> viewBinding.switchAllowOverlap.requestFocus()
                KeyEvent.KEYCODE_DPAD_DOWN -> viewBinding.switchBlockColorful.requestFocus()
            }
            viewBinding.switchBlockColorful.hasFocus() -> when (keyCode) {
                KeyEvent.KEYCODE_DPAD_UP -> viewBinding.switchMergeDuplicate.requestFocus()
                KeyEvent.KEYCODE_DPAD_DOWN -> viewBinding.tvLanguageOrigin.requestFocus()
            }

            else -> viewBinding.llScrollDanmu.requestFocus()
        }
    }

    private fun updateLanguage(language: DanmakuLanguage) {
        PlayerInitializer.Danmu.language = language
        DanmuConfig.putDanmuLanguage(language.value)

        viewBinding.tvLanguageOrigin.isSelected = language == DanmakuLanguage.ORIGINAL
        viewBinding.tvLanguageSc.isSelected = language == DanmakuLanguage.SC
        viewBinding.tvLanguageTc.isSelected = language == DanmakuLanguage.TC
    }
}