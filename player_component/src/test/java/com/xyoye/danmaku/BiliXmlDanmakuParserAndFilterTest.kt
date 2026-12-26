package com.xyoye.danmaku

import com.kuaishou.akdanmaku.DanmakuConfig
import com.kuaishou.akdanmaku.data.DanmakuItemData
import com.xyoye.danmaku.filter.AkDensityAndLineFilter
import com.xyoye.danmaku.filter.AkDuplicateMergeFilter
import com.xyoye.danmaku.filter.AkKeywordAndRegexFilter
import com.xyoye.danmaku.filter.AkTypeAndColorFilter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BiliXmlDanmakuParserAndFilterTest {

    private val config = DanmakuConfig(durationMs = 4000L, rollingDurationMs = 7000L)

    private fun itemData(
        id: Long,
        pos: Long,
        content: String,
        mode: Int = DanmakuItemData.DANMAKU_MODE_ROLLING,
        color: Int = 0xFFFFFFFF.toInt(),
        style: Int = DanmakuItemData.DANMAKU_STYLE_NONE
    ): DanmakuItemData {
        return DanmakuItemData(
            danmakuId = id,
            position = pos,
            content = content,
            mode = mode,
            textSize = 25,
            textColor = color,
            danmakuStyle = style
        )
    }

    @Test
    fun parseXmlAssignsUniqueIdsSortsChronologicallyAndUnescapesEntities() {
        val xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <i>
                <d p="12.5,5,25,16711680,1700000000,0,user1,0">Top &amp; Red</d>
                <d p="3.2,1,25,16777215,1700000000,0,user2,0">Hello &lt;World&gt;</d>
                <d p="5.0,4,22,65280,1700000000,0,user3,0">Bottom</d>
                <d p="1.0,6,25,16777215,1700000000,0,user4,0">LR Scroll</d>
                <d p="2.0,7,25,16777215,1700000000,0,user5,0">["advanced"]</d>
                <d p="2.5,8,25,16777215,1700000000,0,user6,0">script()</d>
            </i>
        """.trimIndent()

        val parsed = BiliXmlDanmakuParser.parseXmlString(xml)
        assertEquals(4, parsed.size)
        assertEquals("LR Scroll", parsed[0].content)
        assertEquals(DanmakuItemData.DANMAKU_MODE_ROLLING, parsed[0].mode)
        assertEquals(1000L, parsed[0].position)

        assertEquals("Hello <World>", parsed[1].content)
        assertEquals(3200L, parsed[1].position)

        assertEquals("Bottom", parsed[2].content)
        assertEquals(DanmakuItemData.DANMAKU_MODE_CENTER_BOTTOM, parsed[2].mode)

        assertEquals("Top & Red", parsed[3].content)
        assertEquals(DanmakuItemData.DANMAKU_MODE_CENTER_TOP, parsed[3].mode)
        assertEquals(0xFFFF0000.toInt(), parsed[3].textColor)

        val uniqueIds = parsed.map { it.danmakuId }.toSet()
        assertEquals(4, uniqueIds.size)
    }

    @Test
    fun typeAndColorFilterEnforcesModesColorAndSelfSendExemption() {
        val filter = AkTypeAndColorFilter()
        filter.showTop = false
        filter.blockColorful = true

        assertTrue(filter.filterData(itemData(1, 0, "top", DanmakuItemData.DANMAKU_MODE_CENTER_TOP)))
        assertTrue(filter.filterData(itemData(2, 0, "red", color = 0xFFFF0000.toInt())))
        assertFalse(filter.filterData(itemData(3, 0, "white", color = 0xFFFFFFFF.toInt())))
        assertFalse(
            filter.filterData(
                itemData(4, 0, "mine", DanmakuItemData.DANMAKU_MODE_CENTER_TOP, 0xFFFF0000.toInt(), DanmakuItemData.DANMAKU_STYLE_SELF_SEND)
            )
        )
    }

    @Test
    fun keywordAndRegexFilterHandlesInvalidRegexAndSelfSent() {
        val filter = AkKeywordAndRegexFilter()
        filter.addKeyword("剧透")
        filter.addRegex("^\\d{4,}$")
        filter.addRegex("[invalid")

        assertTrue(filter.filterData(itemData(1, 0, "这里有剧透警告")))
        assertTrue(filter.filterData(itemData(2, 0, "12345")))
        assertFalse(filter.filterData(itemData(3, 0, "正常弹幕")))
        assertFalse(filter.filterData(itemData(4, 0, "剧透", style = DanmakuItemData.DANMAKU_STYLE_SELF_SEND)))
    }

    @Test
    fun duplicateMergeFilterDeduplicatesWithinWindowAndResetsOnSeek() {
        val filter = AkDuplicateMergeFilter(windowMs = 4000L)
        assertFalse(filter.filterData(itemData(1, 1000L, "哈哈哈")))
        assertTrue(filter.filterData(itemData(2, 3000L, "哈哈哈")))
        assertFalse(filter.filterData(itemData(3, 6000L, "哈哈哈")))
        // Backward seek clears recent map.
        assertFalse(filter.filterData(itemData(4, 1500L, "哈哈哈")))
    }

    @Test
    fun densityAndLineFilterCapsTopBottomAndScreenCount() {
        val filter = AkDensityAndLineFilter()
        filter.maxTopLine = 1
        filter.maxBottomLine = 1
        filter.maxScreenNum = 3

        assertFalse(filter.filterData(itemData(1, 1000L, "t1", DanmakuItemData.DANMAKU_MODE_CENTER_TOP), config))
        assertTrue(filter.filterData(itemData(2, 1500L, "t2", DanmakuItemData.DANMAKU_MODE_CENTER_TOP), config))
        assertFalse(filter.filterData(itemData(3, 1500L, "b1", DanmakuItemData.DANMAKU_MODE_CENTER_BOTTOM), config))
        assertTrue(filter.filterData(itemData(4, 1600L, "b2", DanmakuItemData.DANMAKU_MODE_CENTER_BOTTOM), config))
        assertFalse(filter.filterData(itemData(5, 1700L, "r1", DanmakuItemData.DANMAKU_MODE_ROLLING), config))
        // Screen count reached (3 active: t1, b1, r1).
        assertTrue(filter.filterData(itemData(6, 1800L, "r2", DanmakuItemData.DANMAKU_MODE_ROLLING), config))
        // After t1 and b1 expire (duration 4000ms -> 5500ms).
        assertFalse(filter.filterData(itemData(7, 5600L, "t3", DanmakuItemData.DANMAKU_MODE_CENTER_TOP), config))
    }
}
