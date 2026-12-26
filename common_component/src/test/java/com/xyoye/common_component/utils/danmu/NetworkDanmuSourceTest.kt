package com.xyoye.common_component.utils.danmu

import com.xyoye.common_component.utils.danmu.helper.DanmuHashCalculator
import com.xyoye.common_component.utils.danmu.source.impl.NetworkDanmuSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class NetworkDanmuSourceTest {

    @Test
    fun buildHashRangeHeadersAddsBoundedRangeWhenAbsent() {
        val headers = mapOf("Authorization" to "Basic abc123")
        val ranged = NetworkDanmuSource.buildHashRangeHeaders(headers)

        assertEquals("Basic abc123", ranged["Authorization"])
        assertEquals("bytes=0-${DanmuHashCalculator.HASH_CALCULATE_SIZE - 1}", ranged["Range"])
    }

    @Test
    fun buildHashRangeHeadersPreservesExistingRangeCaseInsensitive() {
        val headers = mapOf("range" to "bytes=0-1023", "Authorization" to "Basic abc123")
        val ranged = NetworkDanmuSource.buildHashRangeHeaders(headers)

        assertSame(headers, ranged)
        assertEquals("bytes=0-1023", ranged["range"])
    }

    @Test
    fun buildHashRangeHeadersIgnoresNonPositiveHashSize() {
        val headers = mapOf("Authorization" to "Basic abc123")
        assertSame(headers, NetworkDanmuSource.buildHashRangeHeaders(headers, 0))
        assertSame(headers, NetworkDanmuSource.buildHashRangeHeaders(headers, -10))
    }
}
