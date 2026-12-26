package com.xyoye.danmaku.filter

import com.kuaishou.akdanmaku.DanmakuConfig
import com.kuaishou.akdanmaku.data.DanmakuItem
import com.kuaishou.akdanmaku.data.DanmakuItemData
import com.kuaishou.akdanmaku.ecs.component.filter.DanmakuDataFilter
import com.kuaishou.akdanmaku.ecs.component.filter.DanmakuFilters
import com.kuaishou.akdanmaku.utils.DanmakuTimer
import java.util.ArrayDeque
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArraySet
import java.util.regex.Pattern

private fun DanmakuItemData.isSelfSent(): Boolean =
    danmakuStyle == DanmakuItemData.DANMAKU_STYLE_SELF_SEND

/**
 * Filters danmaku by mode (rolling/top/bottom) and optionally blocks colorful (non-white) danmaku.
 */
class AkTypeAndColorFilter : DanmakuDataFilter(DanmakuFilters.FILTER_TYPE_TYPE) {

    @Volatile
    var showRolling: Boolean = true

    @Volatile
    var showTop: Boolean = true

    @Volatile
    var showBottom: Boolean = true

    @Volatile
    var blockColorful: Boolean = false

    override fun filter(item: DanmakuItem, timer: DanmakuTimer, config: DanmakuConfig): Boolean {
        return filterData(item.data)
    }

    internal fun filterData(data: DanmakuItemData): Boolean {
        if (data.isSelfSent()) {
            return false
        }
        val modeAllowed = when (data.mode) {
            DanmakuItemData.DANMAKU_MODE_ROLLING -> showRolling
            DanmakuItemData.DANMAKU_MODE_CENTER_TOP -> showTop
            DanmakuItemData.DANMAKU_MODE_CENTER_BOTTOM -> showBottom
            else -> showRolling
        }
        if (!modeAllowed) {
            return true
        }
        if (blockColorful) {
            val rgb = data.textColor and 0x00FFFFFF
            if (rgb != 0x00FFFFFF) {
                return true
            }
        }
        return false
    }
}

/**
 * Thread-safe keyword and regex danmaku filter.
 */
class AkKeywordAndRegexFilter : DanmakuDataFilter(DanmakuFilters.FILTER_TYPE_BLOCKED_TEXT) {

    private val keywords = CopyOnWriteArraySet<String>()
    private val regexPatterns = ConcurrentHashMap<String, Pattern>()

    fun addKeyword(keyword: String) {
        val trimmed = keyword.trim()
        if (trimmed.isNotEmpty()) {
            keywords.add(trimmed)
        }
    }

    fun removeKeyword(keyword: String) {
        keywords.remove(keyword.trim())
    }

    fun addRegex(regex: String) {
        val trimmed = regex.trim()
        if (trimmed.isEmpty()) {
            return
        }
        runCatching { Pattern.compile(trimmed) }.getOrNull()?.let {
            regexPatterns[trimmed] = it
        }
    }

    fun removeRegex(regex: String) {
        regexPatterns.remove(regex.trim())
    }

    fun clearAll() {
        keywords.clear()
        regexPatterns.clear()
    }

    override fun filter(item: DanmakuItem, timer: DanmakuTimer, config: DanmakuConfig): Boolean {
        return filterData(item.data)
    }

    internal fun filterData(data: DanmakuItemData): Boolean {
        if (data.isSelfSent()) {
            return false
        }
        val content = data.content
        if (content.isEmpty()) {
            return false
        }
        for (keyword in keywords) {
            if (content.contains(keyword)) {
                return true
            }
        }
        for (pattern in regexPatterns.values) {
            if (pattern.matcher(content).find()) {
                return true
            }
        }
        return false
    }
}

/**
 * Suppresses duplicate danmaku text within a sliding time window.
 */
class AkDuplicateMergeFilter(
    private val windowMs: Long = DEFAULT_WINDOW_MS
) : DanmakuDataFilter(DanmakuFilters.FILTER_TYPE_DUPLICATE_MERGE) {

    @Volatile
    var enabled: Boolean = true

    private val recentTexts = HashMap<String, Long>()
    private var lastObservedTimeMs: Long = -1L

    @Synchronized
    fun reset() {
        recentTexts.clear()
        lastObservedTimeMs = -1L
    }

    override fun filter(item: DanmakuItem, timer: DanmakuTimer, config: DanmakuConfig): Boolean {
        return filterData(item.data)
    }

    @Synchronized
    internal fun filterData(data: DanmakuItemData): Boolean {
        if (!enabled || data.isSelfSent()) {
            return false
        }
        val pos = data.position
        if (lastObservedTimeMs >= 0L && pos < lastObservedTimeMs - SEEK_RESET_DELTA_MS) {
            recentTexts.clear()
        }
        lastObservedTimeMs = pos

        if (recentTexts.size > MAX_TRACKED_ENTRIES) {
            val cutoff = pos - windowMs
            recentTexts.entries.removeAll { it.value < cutoff }
        }

        val key = data.content.trim()
        if (key.isEmpty()) {
            return false
        }
        val prevPos = recentTexts[key]
        if (prevPos != null && pos - prevPos in 0L..windowMs) {
            return true
        }
        recentTexts[key] = pos
        return false
    }

    companion object {
        const val DEFAULT_WINDOW_MS = 4_000L
        private const val SEEK_RESET_DELTA_MS = 2_000L
        private const val MAX_TRACKED_ENTRIES = 512
    }
}

/**
 * Enforces max active top/bottom line counts and total on-screen density limits.
 */
class AkDensityAndLineFilter : DanmakuDataFilter(DanmakuFilters.FILTER_TYPE_QUANTITY) {

    @Volatile
    var maxTopLine: Int = 0

    @Volatile
    var maxBottomLine: Int = 0

    /**
     * 0 = unlimited, >0 = explicit cap, -1 = auto cap using [autoMaxCount].
     */
    @Volatile
    var maxScreenNum: Int = 0

    @Volatile
    var autoMaxCount: Int = DEFAULT_AUTO_MAX_COUNT

    private val allActiveExpiry = ArrayDeque<Long>()
    private val topActiveExpiry = ArrayDeque<Long>()
    private val bottomActiveExpiry = ArrayDeque<Long>()
    private var lastObservedTimeMs: Long = -1L

    @Synchronized
    fun reset() {
        allActiveExpiry.clear()
        topActiveExpiry.clear()
        bottomActiveExpiry.clear()
        lastObservedTimeMs = -1L
    }

    override fun filter(item: DanmakuItem, timer: DanmakuTimer, config: DanmakuConfig): Boolean {
        return filterData(item.data, config)
    }

    @Synchronized
    internal fun filterData(data: DanmakuItemData, config: DanmakuConfig): Boolean {
        if (data.isSelfSent()) {
            return false
        }
        val pos = data.position
        if (lastObservedTimeMs >= 0L && pos < lastObservedTimeMs - SEEK_RESET_DELTA_MS) {
            allActiveExpiry.clear()
            topActiveExpiry.clear()
            bottomActiveExpiry.clear()
        }
        lastObservedTimeMs = pos

        evictExpired(allActiveExpiry, pos)
        evictExpired(topActiveExpiry, pos)
        evictExpired(bottomActiveExpiry, pos)

        val effectiveMaxScreen = when {
            maxScreenNum > 0 -> maxScreenNum
            maxScreenNum == -1 -> autoMaxCount.coerceAtLeast(10)
            else -> 0
        }
        if (effectiveMaxScreen > 0 && allActiveExpiry.size >= effectiveMaxScreen) {
            return true
        }

        val mode = data.mode
        val itemDuration = if (mode == DanmakuItemData.DANMAKU_MODE_ROLLING) {
            config.rollingDurationMs
        } else {
            config.durationMs
        }
        val expiry = pos + itemDuration.coerceAtLeast(1_000L)

        if (mode == DanmakuItemData.DANMAKU_MODE_CENTER_TOP && maxTopLine > 0) {
            if (topActiveExpiry.size >= maxTopLine) {
                return true
            }
            topActiveExpiry.addLast(expiry)
        } else if (mode == DanmakuItemData.DANMAKU_MODE_CENTER_BOTTOM && maxBottomLine > 0) {
            if (bottomActiveExpiry.size >= maxBottomLine) {
                return true
            }
            bottomActiveExpiry.addLast(expiry)
        }

        allActiveExpiry.addLast(expiry)
        return false
    }

    private fun evictExpired(queue: ArrayDeque<Long>, nowPos: Long) {
        val iterator = queue.iterator()
        while (iterator.hasNext()) {
            if (iterator.next() <= nowPos) {
                iterator.remove()
            }
        }
    }

    companion object {
        const val DEFAULT_AUTO_MAX_COUNT = 40
        private const val SEEK_RESET_DELTA_MS = 2_000L
    }
}
