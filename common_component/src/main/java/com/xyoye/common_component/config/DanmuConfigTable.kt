package com.xyoye.common_component.config

import com.xyoye.data_component.enums.DanmakuLanguage
import com.xyoye.mmkv_annotation.MMKVFiled
import com.xyoye.mmkv_annotation.MMKVKotlinClass

/**
 * Created by xyoye on 2020/9/21.
 */

@MMKVKotlinClass(className = "DanmuConfig")
object DanmuConfigTable {

    //弹幕文字大小百分比
    @MMKVFiled
    const val danmuSize = 40

    //弹幕文字速度百分比
    @MMKVFiled
    const val danmuSpeed = 35

    //倍速播放时弹幕滚动速度跟随视频倍速
    @MMKVFiled
    const val danmuSpeedFollowVideo = true

    //弹幕文字透明度百分比
    @MMKVFiled
    const val danmuAlpha = 100

    //弹幕描边百分比
    @MMKVFiled
    const val danmuStoke = 20

    //弹幕字体加粗
    @MMKVFiled
    const val danmuBold = false

    //弹幕文字阴影百分比
    @MMKVFiled
    const val danmuShadow = 0

    //弹幕显示区域百分比 (25..100)
    @MMKVFiled
    const val danmuArea = 100

    //弹幕行间距百分比 (0..100)
    @MMKVFiled
    const val danmuLineSpacing = 20

    //弹幕顶部边距百分比 (0..100)
    @MMKVFiled
    const val danmuTopMargin = 0

    //是否允许弹幕重叠
    @MMKVFiled
    const val danmuAllowOverlap = false

    //是否合并重复弹幕
    @MMKVFiled
    const val danmuMergeDuplicate = true

    //是否屏蔽彩色弹幕
    @MMKVFiled
    const val danmuBlockColorful = false

    //是否显示滚动弹幕
    @MMKVFiled
    const val showMobileDanmu = true

    //是否显示底部弹幕
    @MMKVFiled
    const val showBottomDanmu = true

    //是否显示顶部弹幕
    @MMKVFiled
    const val showTopDanmu = true

    //弹幕最大同屏数量
    @MMKVFiled
    const val danmuMaxCount = 0

    //弹幕最大显示行数
    @MMKVFiled
    const val danmuMaxLine = -1

    //滚动弹幕最大显示行数
    @MMKVFiled
    const val danmuScrollMaxLine = -1

    //顶部弹幕最大显示行数
    @MMKVFiled
    const val danmuTopMaxLine = -1

    //底部弹幕最大显示行数
    @MMKVFiled
    const val danmuBottomMaxLine = -1

    //开启弹幕云屏蔽
    @MMKVFiled
    const val cloudDanmuBlock = true

    //弹幕语言
    @MMKVFiled
    val danmuLanguage: Int = DanmakuLanguage.ORIGINAL.value

    /**
     * -------------播放器设置-----------
     */
    //自动加载同名弹幕
    @MMKVFiled
    const val autoLoadSameNameDanmu = true

    //自动匹配同名弹幕
    @MMKVFiled
    const val autoMatchDanmu = true

    //根据屏幕刷新率绘制弹幕
    @MMKVFiled
    const val danmuUpdateInChoreographer = true

    @MMKVFiled
    const val danmuDebug = false
}