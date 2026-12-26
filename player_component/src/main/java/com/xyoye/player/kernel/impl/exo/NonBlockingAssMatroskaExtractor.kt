package com.xyoye.player.kernel.impl.exo

import androidx.media3.common.C
import androidx.media3.common.DataReader
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.ExtractorInput
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.TrackOutput
import androidx.media3.extractor.mkv.EbmlProcessor
import androidx.media3.extractor.mkv.MatroskaExtractor
import androidx.media3.extractor.text.SubtitleParser
import io.github.peerless2012.ass.media.AssHandler
import io.github.peerless2012.ass.media.type.AssRenderType
import java.lang.reflect.Field
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import java.util.regex.Pattern

internal data class AssDialoguePayload(
    val endTimeUs: Long,
    val data: ByteArray
)

/**
 * Extracts SSA/ASS duration/end timecode and dialogue slice without blocking the loader thread.
 */
internal object AssDialoguePacketParser {
    private val SSA_TIMECODE_PATTERN: Pattern = Pattern.compile("(?:(\\d+):)?(\\d+):(\\d+)[:.](\\d+)")

    fun parse(rawData: ByteArray, limit: Int): AssDialoguePayload? {
        val safeLimit = limit.coerceAtMost(rawData.size)
        if (safeLimit <= 0) {
            return null
        }
        val firstCommaEnd = findTokenIndex(rawData, safeLimit, 1)
        val secondCommaEnd = findTokenIndex(rawData, safeLimit, 2)
        if (firstCommaEnd <= 0 || secondCommaEnd <= firstCommaEnd || secondCommaEnd >= safeLimit) {
            return null
        }
        val timecodeText = rawData.decodeToString(
            startIndex = firstCommaEnd,
            endIndex = secondCommaEnd - 1
        ).trim()
        val endTimeUs = parseTimecodeUs(timecodeText)
        if (endTimeUs == C.TIME_UNSET) {
            return null
        }
        val payload = rawData.copyOfRange(secondCommaEnd, safeLimit)
        if (payload.isEmpty()) {
            return null
        }
        return AssDialoguePayload(endTimeUs = endTimeUs, data = payload)
    }

    private fun parseTimecodeUs(text: String): Long {
        val matcher = SSA_TIMECODE_PATTERN.matcher(text)
        if (!matcher.matches()) {
            return C.TIME_UNSET
        }
        val hours = matcher.group(1)?.toLongOrNull() ?: 0L
        val minutes = matcher.group(2)?.toLongOrNull() ?: return C.TIME_UNSET
        val seconds = matcher.group(3)?.toLongOrNull() ?: return C.TIME_UNSET
        val centiseconds = matcher.group(4)?.toLongOrNull() ?: return C.TIME_UNSET
        return hours * 3_600_000_000L +
            minutes * 60_000_000L +
            seconds * 1_000_000L +
            centiseconds * 10_000L
    }

    private fun findTokenIndex(data: ByteArray, limit: Int, commaCount: Int): Int {
        if (commaCount == 0) {
            return 0
        }
        var seen = 0
        for (index in 0 until limit) {
            if (data[index] == ','.code.toByte()) {
                seen++
                if (seen == commaCount) {
                    return index + 1
                }
            }
        }
        return 0
    }
}

/**
 * Caps embedded MKV font allocations so large attachments cannot exhaust memory or stall loading.
 */
internal class AssFontBudget(
    private val maxSingleBytes: Int,
    private val maxTotalBytes: Long
) {
    private var consumedBytes = 0L

    @Synchronized
    fun tryConsume(sizeBytes: Int): Boolean {
        if (sizeBytes <= 0 || sizeBytes > maxSingleBytes) {
            return false
        }
        val nextTotal = consumedBytes + sizeBytes
        if (nextTotal > maxTotalBytes) {
            return false
        }
        consumedBytes = nextTotal
        return true
    }
}

/**
 * Feeds ASS dialogue chunks to libass on a dedicated background thread so ExoPlayer's MKV
 * Loader thread never blocks on Ass.lock while a subtitle frame is being rendered.
 */
internal class AssDialogueDispatcher(
    private val assHandler: AssHandler
) {
    companion object {
        private const val MAX_PENDING_TASKS = 4096
    }

    private val generation = AtomicInteger(0)
    private val pendingCount = AtomicInteger(0)
    @Volatile
    private var isShutdown = false

    private val executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "ExoAssDialogueFeed").apply {
            isDaemon = true
        }
    }

    fun currentGeneration(): Int = generation.get()

    fun enqueue(
        gen: Int,
        trackId: String,
        startMs: Long,
        durationMs: Long,
        payload: ByteArray
    ) {
        if (isShutdown || gen != generation.get() || pendingCount.get() >= MAX_PENDING_TASKS) {
            return
        }
        pendingCount.incrementAndGet()
        val submitted = runCatching {
            executor.execute {
                try {
                    if (!isShutdown && gen == generation.get()) {
                        runCatching {
                            assHandler.readTrackDialogue(
                                trackId,
                                startMs,
                                durationMs,
                                payload,
                                0,
                                payload.size
                            )
                        }
                    }
                } finally {
                    pendingCount.decrementAndGet()
                }
            }
        }.isSuccess
        if (!submitted) {
            pendingCount.decrementAndGet()
        }
    }

    fun invalidatePending() {
        generation.incrementAndGet()
    }

    fun shutdown() {
        isShutdown = true
        generation.incrementAndGet()
        executor.shutdownNow()
    }
}

@UnstableApi
internal fun ExtractorsFactory.withNonBlockingAssMkvSupport(
    subtitleParserFactory: SubtitleParser.Factory,
    assHandler: AssHandler,
    dialogueDispatcher: AssDialogueDispatcher,
    maxSingleFontBytes: Int,
    maxTotalFontBytes: Long
): ExtractorsFactory {
    return ExtractorsFactory {
        val extractors = this@withNonBlockingAssMkvSupport.createExtractors()
        for (i in extractors.indices) {
            if (extractors[i] is MatroskaExtractor) {
                extractors[i] = NonBlockingAssMatroskaExtractor(
                    subtitleParserFactory = subtitleParserFactory,
                    assHandler = assHandler,
                    dialogueDispatcher = dialogueDispatcher,
                    fontBudget = AssFontBudget(maxSingleFontBytes, maxTotalFontBytes)
                )
            }
        }
        extractors
    }
}

/**
 * Drop-in replacement for ass-media's AssMatroskaExtractor that offloads dialogue ingestion to
 * [AssDialogueDispatcher] and enforces an [AssFontBudget] for embedded font attachments.
 */
@UnstableApi
internal class NonBlockingAssMatroskaExtractor(
    subtitleParserFactory: SubtitleParser.Factory,
    private val assHandler: AssHandler,
    private val dialogueDispatcher: AssDialogueDispatcher,
    private val fontBudget: AssFontBudget,
    flags: Int = 0
) : MatroskaExtractor(subtitleParserFactory, flags) {

    private var currentAttachmentName: String? = null
    private var currentAttachmentMime: String? = null
    private val subtitleSample: ParsableByteArray? = subtitleSampleField?.let {
        runCatching { it.get(this) as? ParsableByteArray }.getOrNull()
    }

    fun getSubtitleSample(): ParsableByteArray? = subtitleSample

    override fun getElementType(id: Int): Int {
        return when (id) {
            ID_ATTACHMENTS, ID_ATTACHED_FILE -> EbmlProcessor.ELEMENT_TYPE_MASTER
            ID_FILE_NAME, ID_FILE_MIME_TYPE -> EbmlProcessor.ELEMENT_TYPE_STRING
            ID_FILE_DATA -> EbmlProcessor.ELEMENT_TYPE_BINARY
            else -> super.getElementType(id)
        }
    }

    override fun isLevel1Element(id: Int): Boolean {
        return super.isLevel1Element(id) || id == ID_ATTACHMENTS
    }

    override fun startMasterElement(id: Int, contentPosition: Long, contentSize: Long) {
        when (id) {
            ID_EBML -> {
                if (assHandler.renderType != AssRenderType.CUES) {
                    val outputField = extractorOutputField
                    val currentOutput = outputField?.let {
                        runCatching { it.get(this) as? ExtractorOutput }.getOrNull()
                    }
                    if (outputField != null && currentOutput != null && currentOutput !is NonBlockingAssExtractorOutput) {
                        runCatching {
                            outputField.set(
                                this,
                                NonBlockingAssExtractorOutput(
                                    delegate = currentOutput,
                                    dialogueDispatcher = dialogueDispatcher,
                                    extractor = this
                                )
                            )
                        }
                    }
                }
                super.startMasterElement(id, contentPosition, contentSize)
            }

            ID_ATTACHED_FILE -> clearAttachment()
            else -> super.startMasterElement(id, contentPosition, contentSize)
        }
    }

    override fun endMasterElement(id: Int) {
        when (id) {
            ID_VIDEO -> {
                val track = getCurrentTrack(id)
                assHandler.setVideoSize(track.width, track.height)
                super.endMasterElement(id)
            }

            ID_ATTACHED_FILE -> clearAttachment()
            else -> super.endMasterElement(id)
        }
    }

    override fun stringElement(id: Int, value: String) {
        when (id) {
            ID_FILE_NAME -> currentAttachmentName = value
            ID_FILE_MIME_TYPE -> currentAttachmentMime = value
            else -> super.stringElement(id, value)
        }
    }

    override fun binaryElement(id: Int, contentSize: Int, input: ExtractorInput) {
        if (id == ID_FILE_DATA) {
            val name = currentAttachmentName
            val mime = currentAttachmentMime
            if (name != null && mime != null && fontMimeTypes.contains(mime) && fontBudget.tryConsume(contentSize)) {
                val bytes = ByteArray(contentSize)
                input.readFully(bytes, 0, contentSize)
                assHandler.addFont(name, bytes)
            } else {
                input.skipFully(contentSize)
            }
            return
        }
        super.binaryElement(id, contentSize, input)
    }

    private fun clearAttachment() {
        currentAttachmentName = null
        currentAttachmentMime = null
    }

    companion object {
        private const val ID_EBML = 0x1A45DFA3
        private const val ID_VIDEO = 0xE0
        private const val ID_ATTACHMENTS = 0x1941A469
        private const val ID_ATTACHED_FILE = 0x61A7
        private const val ID_FILE_NAME = 0x466E
        private const val ID_FILE_MIME_TYPE = 0x4660
        private const val ID_FILE_DATA = 0x465C

        private val fontMimeTypes = listOf(
            "font/ttf",
            "font/otf",
            "font/sfnt",
            "font/woff",
            "font/woff2",
            "application/font-sfnt",
            "application/font-woff",
            "application/x-truetype-font",
            "application/vnd.ms-opentype",
            "application/x-font-ttf"
        )

        private val extractorOutputField: Field? = runCatching {
            MatroskaExtractor::class.java.getDeclaredField("extractorOutput").apply {
                isAccessible = true
            }
        }.getOrNull()

        private val subtitleSampleField: Field? = runCatching {
            MatroskaExtractor::class.java.getDeclaredField("subtitleSample").apply {
                isAccessible = true
            }
        }.getOrNull()
    }
}

@UnstableApi
private class NonBlockingAssExtractorOutput(
    private val delegate: ExtractorOutput,
    private val dialogueDispatcher: AssDialogueDispatcher,
    private val extractor: NonBlockingAssMatroskaExtractor
) : ExtractorOutput {

    override fun track(id: Int, type: Int): TrackOutput {
        val trackOutput = delegate.track(id, type)
        return if (type == C.TRACK_TYPE_TEXT) {
            NonBlockingAssTrackOutput(trackOutput, dialogueDispatcher, extractor)
        } else {
            trackOutput
        }
    }

    override fun endTracks() {
        delegate.endTracks()
    }

    override fun seekMap(seekMap: SeekMap) {
        delegate.seekMap(seekMap)
    }
}

@UnstableApi
private class NonBlockingAssTrackOutput(
    private val delegate: TrackOutput,
    private val dialogueDispatcher: AssDialogueDispatcher,
    private val extractor: NonBlockingAssMatroskaExtractor
) : TrackOutput {

    private var isAss = false
    private var trackId: String? = null

    override fun format(format: Format) {
        if (format.sampleMimeType == MimeTypes.TEXT_SSA || format.codecs == MimeTypes.TEXT_SSA) {
            isAss = true
            trackId = format.id
        } else {
            isAss = false
            trackId = null
        }
        delegate.format(format)
    }

    override fun sampleData(
        input: DataReader,
        length: Int,
        allowEndOfInput: Boolean,
        sampleDataPart: Int
    ): Int {
        return delegate.sampleData(input, length, allowEndOfInput, sampleDataPart)
    }

    override fun sampleData(data: ParsableByteArray, length: Int, sampleDataPart: Int) {
        delegate.sampleData(data, length, sampleDataPart)
    }

    override fun sampleMetadata(
        timeUs: Long,
        flags: Int,
        size: Int,
        offset: Int,
        cryptoData: TrackOutput.CryptoData?
    ) {
        val id = trackId
        val sample = extractor.getSubtitleSample()
        if (isAss && id != null && timeUs != C.TIME_UNSET && sample != null) {
            val parsed = AssDialoguePacketParser.parse(sample.data, sample.limit())
            if (parsed != null) {
                dialogueDispatcher.enqueue(
                    gen = dialogueDispatcher.currentGeneration(),
                    trackId = id,
                    startMs = timeUs / 1000L,
                    durationMs = parsed.endTimeUs / 1000L,
                    payload = parsed.data
                )
            }
        }
        delegate.sampleMetadata(timeUs, flags, size, offset, cryptoData)
    }
}
