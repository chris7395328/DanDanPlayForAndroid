package com.xyoye.common_component.utils.danmu.source.impl

import com.xyoye.common_component.network.repository.ResourceRepository
import com.xyoye.common_component.utils.danmu.helper.DanmuHashCalculator
import com.xyoye.common_component.utils.danmu.source.AbstractDanmuSource
import java.io.InputStream

/**
 * Created by xyoye on 2024/1/14.
 */

class NetworkDanmuSource(
    private val url: String,
    private val headers: Map<String, String> = emptyMap()
) : AbstractDanmuSource() {

    override suspend fun getStream(): InputStream? {
        val rangeHeaders = buildHashRangeHeaders(headers)
        val rangedStream = ResourceRepository.getResourceResponseBody(url, rangeHeaders)
            .getOrNull()
            ?.byteStream()
        if (rangedStream != null) {
            return rangedStream
        }
        if (rangeHeaders !== headers) {
            return ResourceRepository.getResourceResponseBody(url, headers)
                .getOrNull()
                ?.byteStream()
        }
        return null
    }

    companion object {
        fun buildHashRangeHeaders(
            headers: Map<String, String>,
            hashSize: Int = DanmuHashCalculator.HASH_CALCULATE_SIZE
        ): Map<String, String> {
            if (hashSize <= 0 || headers.keys.any { it.equals("Range", ignoreCase = true) }) {
                return headers
            }
            return headers + ("Range" to "bytes=0-${hashSize - 1}")
        }
    }
}