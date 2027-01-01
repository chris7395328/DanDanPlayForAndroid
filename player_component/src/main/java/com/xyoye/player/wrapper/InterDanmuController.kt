package com.xyoye.player.wrapper

import com.xyoye.data_component.bean.SendDanmuBean
import com.xyoye.data_component.enums.DanmakuLanguage

/**
 * Created by xyoye on 2021/4/14.
 */

interface InterDanmuController : InterVideoTrack {

    /**
     * 更新弹幕文字大小
     */
    fun updateDanmuSize()

    /**
     * 更新弹幕速度
     */
    fun updateDanmuSpeed()

    /**
     * 更新弹幕文字透明度
     */
    fun updateDanmuAlpha()

    /**
     * 更新弹幕文字描边宽度
     */
    fun updateDanmuStoke()

    /**
     * 更新弹幕文字加粗状态
     */
    fun updateDanmuBold()

    /**
     * 更新弹幕文字阴影强度
     */
    fun updateDanmuShadow()

    /**
     * 更新弹幕显示区域
     */
    fun updateDanmuArea()

    /**
     * 更新弹幕行间距
     */
    fun updateDanmuLineSpacing()

    /**
     * 更新弹幕顶部边距
     */
    fun updateDanmuTopMargin()

    /**
     * 更新是否允许弹幕重叠
     */
    fun updateDanmuAllowOverlap()

    /**
     * 更新是否合并重复弹幕
     */
    fun updateDanmuMergeDuplicate()

    /**
     * 更新是否屏蔽彩色弹幕
     */
    fun updateDanmuBlockColorful()

    /**
     * 更新弹幕偏移时间
     */
    fun updateDanmuOffsetTime()

    /**
     * 更新滚动弹幕状态
     */
    fun updateMobileDanmuState()

    /**
     * 更新顶部弹幕状态
     */
    fun updateTopDanmuState()

    /**
     * 更新底部弹幕状态
     */
    fun updateBottomDanmuState()

    /**
     * 更新弹幕最大行数限制
     */
    fun updateMaxLine()

    /**
     * 更新屏幕最大弹幕数量限制
     */
    fun updateMaxScreenNum()

    /**
     * 改变弹幕的显示状态
     */
    fun toggleDanmuVisible()

    /**
     * 是否允许发送弹幕
     */
    fun allowSendDanmu(): Boolean

    /**
     * 添加弹幕到弹幕视图
     */
    fun addDanmuToView(danmuBean: SendDanmuBean)

    /**
     * 添加弹幕屏蔽
     */
    fun addBlackList(isRegex: Boolean, vararg keyword: String)

    /**
     * 移除弹幕屏蔽
     */
    fun removeBlackList(isRegex: Boolean, keyword: String)

    /**
     * 设置弹幕速度
     */
    fun setSpeed(speed: Float)

    /**
     * 弹幕进度跳转
     */
    fun seekTo(timeMs: Long, isPlaying: Boolean)

    /**
     * 弹幕简繁
     */
    fun setLanguage(language: DanmakuLanguage)

    /**
     * 刷新弹幕调试面板开关
     */
    fun updateDanmuDebug()

    fun danmuRelease()
}