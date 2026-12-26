package com.xyoye.player_component.ui.activities.player

import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import com.xyoye.common_component.base.BaseViewModel
import com.xyoye.common_component.source.base.BaseVideoSource
import com.xyoye.common_component.utils.danmu.DanmuFinder
import com.xyoye.common_component.utils.danmu.source.DanmuSourceFactory
import com.xyoye.common_component.weight.ToastCenter
import com.xyoye.data_component.bean.LocalDanmuBean
import com.xyoye.data_component.data.DanmuEpisodeData
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Created by xyoye on 2022/1/2.
 */

class PlayerDanmuViewModel : BaseViewModel() {
    val loadDanmuLiveData = MutableLiveData<Pair<String, LocalDanmuBean>>()
    val danmuSearchLiveData = MutableLiveData<List<DanmuEpisodeData>>()
    val downloadDanmuLiveData = MutableLiveData<LocalDanmuBean>()

    private var matchDanmuJob: Job? = null

    fun matchDanmu(
        videoSource: BaseVideoSource,
        waitBeforeNetworkMatch: (suspend () -> Unit)? = null
    ) {
        matchDanmuJob?.cancel()
        val videoUrl = videoSource.getVideoUrl()
        val isHttpSource = videoUrl.startsWith("http://", ignoreCase = true) ||
            videoUrl.startsWith("https://", ignoreCase = true)
        matchDanmuJob = viewModelScope.launch(Dispatchers.IO) {
            if (isHttpSource) {
                waitBeforeNetworkMatch?.invoke()
            }
            DanmuSourceFactory.build(videoSource)
                ?.let {
                    DanmuFinder.instance.downloadMatched(it)
                }?.let {
                    loadDanmuLiveData.postValue(videoUrl to it)
                }
        }
    }

    fun cancelMatchDanmu() {
        matchDanmuJob?.cancel()
        matchDanmuJob = null
    }

    fun searchDanmu(searchText: String) {
        if (searchText.isEmpty())
            return

        viewModelScope.launch {
            val result = DanmuFinder.instance.search(searchText).flatMap { it.episodes }
            danmuSearchLiveData.postValue(result)
        }
    }

    fun downloadDanmu(episode: DanmuEpisodeData) {
        viewModelScope.launch {
            showLoading()
            val result = DanmuFinder.instance.downloadEpisode(episode)
            hideLoading()

            if (result == null) {
                ToastCenter.showError("弹幕保存失败")
                return@launch
            }

            downloadDanmuLiveData.postValue(result)
        }
    }
}