package com.xyoye.user_component.ui.fragment

import android.os.Bundle
import android.view.View
import androidx.preference.ListPreference
import androidx.preference.Preference
import androidx.preference.PreferenceDataStore
import androidx.preference.PreferenceFragmentCompat
import com.xyoye.common_component.config.PlayerConfig
import com.xyoye.data_component.enums.*
import com.xyoye.user_component.R

/**
 * Created by xyoye on 2021/2/5.
 */

class PlayerSettingFragment : PreferenceFragmentCompat() {
    companion object {
        fun newInstance() = PlayerSettingFragment()

        val playerData = mapOf(
            Pair("IJK Player", PlayerType.TYPE_IJK_PLAYER.value.toString()),
            Pair("EXO Player (Media3 + ASS)", PlayerType.TYPE_EXO_PLAYER.value.toString()),
            Pair("VLC Player", PlayerType.TYPE_VLC_PLAYER.value.toString()),
            Pair("MPV Player", PlayerType.TYPE_MPV_PLAYER.value.toString())
        )

        val pixelData = mapOf(
            Pair("默认格式", PixelFormat.PIXEL_AUTO.value),
            Pair("RGB 565", PixelFormat.PIXEL_RGB565.value),
            Pair("RGB 888", PixelFormat.PIXEL_RGB888.value),
            Pair("RGBX 8888", PixelFormat.PIXEL_RGBX8888.value),
            Pair("YV12", PixelFormat.PIXEL_YV12.value),
            Pair("OpenGL ES2", PixelFormat.PIXEL_OPEN_GL_ES2.value)
        )

        val vlcPixelData = mapOf(
            Pair("RGB 16-bit", VLCPixelFormat.PIXEL_RGB_16.value),
            Pair("RGB 32-bit", VLCPixelFormat.PIXEL_RGB_32.value),
            Pair("YUV", VLCPixelFormat.PIXEL_YUV.value)
        )

        val vlcHWDecode = mapOf(
            Pair("自动", VLCHWDecode.HW_ACCELERATION_AUTO.value.toString()),
            Pair("禁用", VLCHWDecode.HW_ACCELERATION_DISABLE.value.toString()),
            Pair("解码加速", VLCHWDecode.HW_ACCELERATION_DECODING.value.toString()),
            Pair("完全加速", VLCHWDecode.HW_ACCELERATION_FULL.value.toString())
        )

        val vlcAudioOutput = mapOf(
            Pair("自动", VLCAudioOutput.AUTO.value),
            Pair("OpenSL ES", VLCAudioOutput.OPEN_SL_ES.value),
        )

        val mpvHwDecData = mapOf(
            Pair("自动硬解（推荐，32位兼容拷贝）", MpvHwDec.AUTO_COPY.value),
            Pair("硬解无复制（零拷贝，异常自动回退）", MpvHwDec.MEDIACODEC.value),
            Pair("硬解复制（兼容模式）", MpvHwDec.MEDIACODEC_COPY.value),
            Pair("软解", MpvHwDec.SOFTWARE.value)
        )

        val mpvVoData = mapOf(
            Pair("gpu（高性能推荐）", MpvVideoOutput.GPU.value),
            Pair("gpu-next（libplacebo/HDR增强）", MpvVideoOutput.GPU_NEXT.value)
        )

        val mpvAudioOutputData = mapOf(
            Pair("自动（优先AAudio）", MpvAudioOutput.AUTO.value),
            Pair("AudioTrack", MpvAudioOutput.AUDIOTRACK.value),
            Pair("OpenSL ES", MpvAudioOutput.OPENSLES.value)
        )

        val mpvAssOverrideData = mapOf(
            Pair("保留特效（默认）", MpvAssOverride.NO.value),
            Pair("仅缩放字号", MpvAssOverride.SCALE.value),
            Pair("强制自定义样式", MpvAssOverride.FORCE.value)
        )

        val ijkPreference = arrayOf(
            "media_code_c",
            "media_code_c_h265",
            "open_sl_es",
            "pixel_format_type"
        )

        val vlcPreference = arrayOf(
            "vlc_pixel_format_type",
            "vlc_hardware_acceleration",
            "vlc_audio_output"
        )

        val mpvPreference = arrayOf(
            "mpv_hwdec",
            "mpv_vo",
            "mpv_audio_output",
            "mpv_ass_override"
        )
    }

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        preferenceManager.preferenceDataStore = PlayerSettingDataStore()
        addPreferencesFromResource(R.xml.preference_player_setting)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        //播放器类型
        findPreference<ListPreference>("player_type")?.apply {
            entries = playerData.keys.toTypedArray()
            entryValues = playerData.values.toTypedArray()
            summary = entry
            setOnPreferenceChangeListener { _, newValue ->
                playerData.forEach {
                    if (it.value == newValue) {
                        summary = it.key
                        updateVisible(newValue.toString())
                    }
                }
                return@setOnPreferenceChangeListener true
            }

            updateVisible(value)
        }

        //像素格式
        findPreference<ListPreference>("pixel_format_type")?.apply {
            entries = pixelData.keys.toTypedArray()
            entryValues = pixelData.values.toTypedArray()
            summary = entry
            setOnPreferenceChangeListener { _, newValue ->
                pixelData.forEach {
                    if (it.value == newValue) {
                        summary = it.key
                    }
                }
                return@setOnPreferenceChangeListener true
            }
        }

        //VLC像素格式
        findPreference<ListPreference>("vlc_pixel_format_type")?.apply {
            entries = vlcPixelData.keys.toTypedArray()
            entryValues = vlcPixelData.values.toTypedArray()
        }

        //VLC硬件加速
        findPreference<ListPreference>("vlc_hardware_acceleration")?.apply {
            entries = vlcHWDecode.keys.toTypedArray()
            entryValues = vlcHWDecode.values.toTypedArray()
        }

        //VLC音频输出
        findPreference<ListPreference>("vlc_audio_output")?.apply {
            entries = vlcAudioOutput.keys.toTypedArray()
            entryValues = vlcAudioOutput.values.toTypedArray()
        }

        //MPV硬件解码
        bindListPreference("mpv_hwdec", mpvHwDecData)

        //MPV视频渲染器
        bindListPreference("mpv_vo", mpvVoData)

        //MPV音频输出
        bindListPreference("mpv_audio_output", mpvAudioOutputData)

        //MPV ASS字幕样式覆盖
        bindListPreference("mpv_ass_override", mpvAssOverrideData)

        super.onViewCreated(view, savedInstanceState)
    }

    private fun bindListPreference(key: String, data: Map<String, String>) {
        findPreference<ListPreference>(key)?.apply {
            entries = data.keys.toTypedArray()
            entryValues = data.values.toTypedArray()
            summary = data.entries.find { it.value == value }?.key ?: entry
            setOnPreferenceChangeListener { _, newValue ->
                data.forEach {
                    if (it.value == newValue) {
                        summary = it.key
                    }
                }
                return@setOnPreferenceChangeListener true
            }
        }
    }

    private fun updateVisible(playerType: String) {
        when (playerType) {
            PlayerType.TYPE_IJK_PLAYER.value.toString() -> {
                vlcPreference.forEach { findPreference<Preference>(it)?.isVisible = false }
                mpvPreference.forEach { findPreference<Preference>(it)?.isVisible = false }
                ijkPreference.forEach { findPreference<Preference>(it)?.isVisible = true }
            }
            PlayerType.TYPE_VLC_PLAYER.value.toString() -> {
                ijkPreference.forEach { findPreference<Preference>(it)?.isVisible = false }
                mpvPreference.forEach { findPreference<Preference>(it)?.isVisible = false }
                vlcPreference.forEach { findPreference<Preference>(it)?.isVisible = true }
            }
            PlayerType.TYPE_MPV_PLAYER.value.toString() -> {
                ijkPreference.forEach { findPreference<Preference>(it)?.isVisible = false }
                vlcPreference.forEach { findPreference<Preference>(it)?.isVisible = false }
                mpvPreference.forEach { findPreference<Preference>(it)?.isVisible = true }
            }
            else -> {
                vlcPreference.forEach { findPreference<Preference>(it)?.isVisible = false }
                ijkPreference.forEach { findPreference<Preference>(it)?.isVisible = false }
                mpvPreference.forEach { findPreference<Preference>(it)?.isVisible = false }
            }
        }
    }

    inner class PlayerSettingDataStore : PreferenceDataStore() {

        override fun getString(key: String?, defValue: String?): String? {
            return when (key) {
                "player_type" -> PlayerConfig.getUsePlayerType().toString()
                "pixel_format_type" -> PlayerConfig.getUsePixelFormat()
                "vlc_pixel_format_type" -> PlayerConfig.getUseVLCPixelFormat()
                "vlc_hardware_acceleration" -> PlayerConfig.getUseVLCHWDecoder().toString()
                "vlc_audio_output" -> PlayerConfig.getUseVLCAudioOutput()
                "mpv_hwdec" -> PlayerConfig.getMpvHwDec()
                "mpv_vo" -> PlayerConfig.getMpvVideoOutput()
                "mpv_audio_output" -> PlayerConfig.getMpvAudioOutput()
                "mpv_ass_override" -> PlayerConfig.getMpvAssOverride()
                else -> super.getString(key, defValue)
            }
        }

        override fun putString(key: String?, value: String?) {
            if (value != null) {
                when (key) {
                    "player_type" -> PlayerConfig.putUsePlayerType(value.toInt())
                    "pixel_format_type" -> PlayerConfig.putUsePixelFormat(value)
                    "vlc_pixel_format_type" -> PlayerConfig.putUseVLCPixelFormat(value)
                    "vlc_hardware_acceleration" -> PlayerConfig.putUseVLCHWDecoder(value.toInt())
                    "vlc_audio_output" -> PlayerConfig.putUseVLCAudioOutput(value)
                    "mpv_hwdec" -> PlayerConfig.putMpvHwDec(value)
                    "mpv_vo" -> PlayerConfig.putMpvVideoOutput(value)
                    "mpv_audio_output" -> PlayerConfig.putMpvAudioOutput(value)
                    "mpv_ass_override" -> PlayerConfig.putMpvAssOverride(value)
                    else -> super.putString(key, value)
                }
            } else {
                super.putString(key, value)
            }
        }

        override fun getBoolean(key: String?, defValue: Boolean): Boolean {
            return when (key) {
                "media_code_c" -> PlayerConfig.isUseMediaCodeC()
                "media_code_c_h265" -> PlayerConfig.isUseMediaCodeCH265()
                "open_sl_es" -> PlayerConfig.isUseOpenSlEs()
                "surface_renders" -> PlayerConfig.isUseSurfaceView()
                else -> super.getBoolean(key, defValue)
            }
        }

        override fun putBoolean(key: String?, value: Boolean) {
            when (key) {
                "media_code_c" -> PlayerConfig.putUseMediaCodeC(value)
                "media_code_c_h265" -> PlayerConfig.putUseMediaCodeCH265(value)
                "open_sl_es" -> PlayerConfig.putUseOpenSlEs(value)
                "surface_renders" -> PlayerConfig.putUseSurfaceView(value)
                else -> super.putBoolean(key, value)
            }
        }
    }
}