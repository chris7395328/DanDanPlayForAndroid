package com.xyoye.danmaku

import com.kuaishou.akdanmaku.data.DanmakuItemData
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.helpers.DefaultHandler
import java.io.File
import java.io.InputStream
import java.io.StringReader
import javax.xml.parsers.SAXParserFactory

/**
 * Pure-Kotlin Bilibili / DanDanPlay XML danmaku parser backed by standard streaming SAX,
 * producing chronologically sorted [DanmakuItemData] entries with guaranteed-unique monotonic IDs.
 * Works identically on Android runtime and plain JVM unit tests.
 */
object BiliXmlDanmakuParser {

    private const val DEFAULT_TEXT_SIZE = 25
    private const val MIN_TEXT_SIZE = 12
    private const val MAX_TEXT_SIZE = 36
    private const val OPAQUE_ALPHA = 0xFF000000.toInt()
    private const val DEFAULT_WHITE = 0xFFFFFFFF.toInt()

    fun parse(file: File): List<DanmakuItemData> {
        if (!file.exists() || !file.isFile) {
            return emptyList()
        }
        return file.inputStream().buffered().use { parse(it) }
    }

    fun parse(inputStream: InputStream): List<DanmakuItemData> {
        val source = InputSource(inputStream).apply {
            encoding = "UTF-8"
        }
        return parseInternal(source)
    }

    fun parseXmlString(xml: String): List<DanmakuItemData> {
        if (xml.isBlank()) {
            return emptyList()
        }
        return parseInternal(InputSource(StringReader(xml)))
    }

    private fun parseInternal(inputSource: InputSource): List<DanmakuItemData> {
        val result = ArrayList<DanmakuItemData>(256)
        val saxFactory = SAXParserFactory.newInstance().apply {
            isNamespaceAware = false
        }
        val saxParser = saxFactory.newSAXParser()
        val handler = object : DefaultHandler() {
            private var nextId = 1L
            private var currentTimeMs = 0L
            private var currentMode = -1
            private var currentTextSize = DEFAULT_TEXT_SIZE
            private var currentColor = DEFAULT_WHITE
            private var currentUserHash = 0L
            private var inDanmakuTag = false
            private val textBuilder = StringBuilder()

            override fun startElement(
                uri: String?,
                localName: String?,
                qName: String?,
                attributes: Attributes?
            ) {
                val tagName = if (!localName.isNullOrEmpty()) localName else qName.orEmpty()
                if (!tagName.equals("d", ignoreCase = true) || attributes == null) {
                    return
                }
                val pAttr = attributes.getValue("p")
                if (pAttr.isNullOrBlank()) {
                    return
                }
                val values = pAttr.split(',')
                if (values.size < 4) {
                    return
                }
                val rawMode = values[1].trim().toIntOrNull() ?: 0
                val mappedMode = mapMode(rawMode)
                if (mappedMode <= 0) {
                    return
                }
                val timeSec = values[0].trim().toFloatOrNull() ?: 0f
                currentTimeMs = (timeSec * 1000f).toLong().coerceAtLeast(0L)
                currentMode = mappedMode
                currentTextSize = (values[2].trim().toFloatOrNull()?.toInt() ?: DEFAULT_TEXT_SIZE)
                    .coerceIn(MIN_TEXT_SIZE, MAX_TEXT_SIZE)
                val rawColor = values[3].trim().toLongOrNull() ?: 0xFFFFFFL
                currentColor = OPAQUE_ALPHA or (rawColor.toInt() and 0x00FFFFFF)
                currentUserHash = values.getOrNull(6)?.trim()?.hashCode()?.toLong() ?: 0L
                inDanmakuTag = true
                textBuilder.setLength(0)
            }

            override fun characters(ch: CharArray?, start: Int, length: Int) {
                if (inDanmakuTag && ch != null && length > 0) {
                    textBuilder.append(ch, start, length)
                }
            }

            override fun endElement(uri: String?, localName: String?, qName: String?) {
                val tagName = if (!localName.isNullOrEmpty()) localName else qName.orEmpty()
                if (inDanmakuTag && tagName.equals("d", ignoreCase = true)) {
                    val content = decodeXmlEntities(textBuilder.toString()).trim()
                    if (content.isNotEmpty()) {
                        // Always assign a unique monotonic ID because AkDanmaku deduplicates by danmakuId.
                        result.add(
                            DanmakuItemData(
                                danmakuId = nextId++,
                                position = currentTimeMs,
                                content = content,
                                mode = currentMode,
                                textSize = currentTextSize,
                                textColor = currentColor,
                                userId = currentUserHash
                            )
                        )
                    }
                    inDanmakuTag = false
                    currentMode = -1
                    textBuilder.setLength(0)
                }
            }
        }
        saxParser.parse(inputSource, handler)
        if (result.size > 1) {
            result.sortBy { it.position }
        }
        return result
    }

    private fun mapMode(rawMode: Int): Int {
        return when (rawMode) {
            1, 6 -> DanmakuItemData.DANMAKU_MODE_ROLLING
            4 -> DanmakuItemData.DANMAKU_MODE_CENTER_BOTTOM
            5 -> DanmakuItemData.DANMAKU_MODE_CENTER_TOP
            else -> -1 // Ignore mode 7 (advanced JSON) and mode 8 (script).
        }
    }

    internal fun decodeXmlEntities(raw: String): String {
        if (!raw.contains('&')) {
            return raw
        }
        return raw
            .replace("&quot;", "\"")
            .replace("&apos;", "'")
            .replace("&gt;", ">")
            .replace("&lt;", "<")
            .replace("&amp;", "&")
    }
}
