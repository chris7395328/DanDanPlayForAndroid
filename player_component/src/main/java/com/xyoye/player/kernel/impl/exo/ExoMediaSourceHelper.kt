package com.xyoye.player.kernel.impl.exo

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.rtmp.RtmpDataSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.text.SubtitleParser
import com.xyoye.common_component.base.app.BaseApplication
import com.xyoye.common_component.utils.PathHelper
import java.util.Locale

/**
 * Created by xyoye on 2020/10/30.
 */

@UnstableApi
object ExoMediaSourceHelper {

    private lateinit var mCache: Cache

    private val mUserAgent: String = Util.getUserAgent(
        BaseApplication.getAppContext(),
        BaseApplication.getAppContext().applicationInfo.name ?: "DanDanPlay"
    )

    fun getMediaSource(uri: String): MediaSource {
        return getMediaSource(uri, null, false)
    }

    fun getMediaSource(uri: String, headers: Map<String, String>?): MediaSource {
        return getMediaSource(uri, headers, false)
    }

    fun getMediaSource(uri: String, isCache: Boolean): MediaSource {
        return getMediaSource(uri, null, isCache)
    }

    fun getMediaSource(
        uri: String,
        headers: Map<String, String>? = null,
        isCache: Boolean = false,
        extractorsFactory: ExtractorsFactory? = null,
        subtitleParserFactory: SubtitleParser.Factory? = null,
        subtitleConfigurations: List<MediaItem.SubtitleConfiguration> = emptyList(),
        transferListener: TransferListener? = null
    ): MediaSource {
        val contentUri = Uri.parse(uri)
        val mediaItemBuilder = MediaItem.Builder().setUri(contentUri)
        inferMimeType(uri)?.let { mediaItemBuilder.setMimeType(it) }
        if (subtitleConfigurations.isNotEmpty()) {
            mediaItemBuilder.setSubtitleConfigurations(subtitleConfigurations)
        }
        val mediaItem = mediaItemBuilder.build()

        if ("rtmp".equals(contentUri.scheme, ignoreCase = true)) {
            return if (subtitleConfigurations.isNotEmpty()) {
                DefaultMediaSourceFactory(
                    RtmpDataSource.Factory(),
                    extractorsFactory ?: DefaultExtractorsFactory()
                ).apply {
                    subtitleParserFactory?.let { setSubtitleParserFactory(it) }
                }.createMediaSource(mediaItem)
            } else {
                ProgressiveMediaSource.Factory(RtmpDataSource.Factory())
                    .createMediaSource(mediaItem)
            }
        }

        // Build a fresh HttpDataSource.Factory per source so headers from one stream never leak into the next.
        val httpDataSourceFactory = createHttpDataSourceFactory(headers, transferListener)
        val dataSourceFactory = if (isCache) {
            getCacheDataSourceFactory(httpDataSourceFactory)
        } else {
            DefaultDataSource.Factory(BaseApplication.getAppContext(), httpDataSourceFactory)
        }

        val mediaSourceFactory = DefaultMediaSourceFactory(
            dataSourceFactory,
            extractorsFactory ?: DefaultExtractorsFactory()
        )
        subtitleParserFactory?.let {
            mediaSourceFactory.setSubtitleParserFactory(it)
        }
        return mediaSourceFactory.createMediaSource(mediaItem)
    }

    private fun createHttpDataSourceFactory(
        headers: Map<String, String>?,
        transferListener: TransferListener?
    ): DefaultHttpDataSource.Factory {
        val factory = DefaultHttpDataSource.Factory()
            .setUserAgent(mUserAgent)
            .setConnectTimeoutMs(ExoPlaybackConfig.HTTP_CONNECT_TIMEOUT_MS)
            .setReadTimeoutMs(ExoPlaybackConfig.HTTP_READ_TIMEOUT_MS)
            .setAllowCrossProtocolRedirects(true)
        transferListener?.let {
            factory.setTransferListener(it)
        }
        if (!headers.isNullOrEmpty()) {
            headers.entries.find { it.key.equals("User-Agent", ignoreCase = true) }?.let {
                factory.setUserAgent(it.value)
            }
            factory.setDefaultRequestProperties(headers)
        }
        return factory
    }

    private fun getCacheDataSourceFactory(httpDataSourceFactory: DefaultHttpDataSource.Factory): DataSource.Factory {
        if (!this::mCache.isInitialized) {
            mCache = newCache()
        }

        return CacheDataSource.Factory()
            .setCache(mCache)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
            .setUpstreamDataSourceFactory(
                DefaultDataSource.Factory(
                    BaseApplication.getAppContext(),
                    httpDataSourceFactory
                )
            )
    }

    private fun newCache(): Cache {
        return SimpleCache(
            PathHelper.getPlayCacheDirectory(),
            LeastRecentlyUsedCacheEvictor(512L * 1024 * 1024),
            StandaloneDatabaseProvider(BaseApplication.getAppContext())
        )
    }

    private fun inferMimeType(fileName: String): String? {
        val name = fileName.lowercase(Locale.ROOT)
        return when {
            name.contains(".mpd") -> MimeTypes.APPLICATION_MPD
            name.contains(".m3u8") -> MimeTypes.APPLICATION_M3U8
            name.matches(".*\\.ism(l)?(/manifest(\\(.+\\))?)?.*".toRegex()) -> MimeTypes.APPLICATION_SS
            else -> null
        }
    }

    fun setCache(cache: Cache) {
        mCache = cache
    }
}