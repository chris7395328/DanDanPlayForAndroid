package com.xyoye.player.kernel.impl.exo

import androidx.media3.common.C
import androidx.media3.common.DataReader
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorInput
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.TrackOutput
import androidx.media3.extractor.mkv.EbmlProcessor
import androidx.media3.extractor.mkv.MatroskaExtractor
import androidx.media3.extractor.text.SubtitleParser
import io.github.peerless2012.ass.media.AssHandler
import io.github.peerless2012.ass.media.type.AssRenderType
import java.lang.reflect.Field
import java.util.Locale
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
 * Matches MKV font attachments across common case-insensitive MIME types and font file extensions.
 */
internal object AssFontAttachmentMatcher {
    private val FONT_MIME_TYPES = setOf(
        "font/ttf",
        "font/otf",
        "font/sfnt",
        "font/woff",
        "font/woff2",
        "font/truetype",
        "font/opentype",
        "font/collection",
        "application/font-sfnt",
        "application/font-woff",
        "application/font-woff2",
        "application/font-ttf",
        "application/font-otf",
        "application/font-opentype",
        "application/font-collection",
        "application/x-truetype-font",
        "application/x-font-truetype",
        "application/vnd.ms-opentype",
        "application/x-font-ttf",
        "application/x-font-otf",
        "application/x-font-opentype"
    )

    private val NON_FONT_EXACT_MIMES = setOf(
        "application/xml",
        "application/pdf",
        "application/zip"
    )

    private val FONT_EXTENSIONS = listOf(
        ".ttf",
        ".otf",
        ".ttc",
        ".otc",
        ".woff",
        ".woff2",
        ".pfb"
    )

    private fun normalizeMime(mimeType: String?): String? {
        val raw = mimeType?.trim()?.substringBefore(';')?.trim()
        if (raw.isNullOrEmpty()) {
            return null
        }
        return raw.lowercase(Locale.ROOT)
    }

    fun isDefinitelyNonFontMime(mimeType: String?): Boolean {
        val normalized = normalizeMime(mimeType) ?: return false
        return normalized.startsWith("image/") ||
            normalized.startsWith("video/") ||
            normalized.startsWith("audio/") ||
            normalized.startsWith("text/") ||
            normalized in NON_FONT_EXACT_MIMES
    }

    fun isFontAttachment(fileName: String?, mimeType: String?): Boolean {
        if (isDefinitelyNonFontMime(mimeType)) {
            return false
        }
        val normalizedMime = normalizeMime(mimeType)
        if (normalizedMime != null && (normalizedMime in FONT_MIME_TYPES || normalizedMime.startsWith("font/"))) {
            return true
        }
        val normalizedName = fileName?.trim()?.lowercase(Locale.ROOT) ?: return false
        return FONT_EXTENSIONS.any { normalizedName.endsWith(it) }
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
    fun canFitSingle(sizeBytes: Int): Boolean {
        if (sizeBytes <= 0 || sizeBytes > maxSingleBytes) {
            return false
        }
        return consumedBytes + sizeBytes <= maxTotalBytes
    }

    @Synchronized
    fun tryConsume(sizeBytes: Int): Boolean {
        if (!canFitSingle(sizeBytes)) {
            return false
        }
        consumedBytes += sizeBytes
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
        private const val MAX_PENDING_TASKS = 32_768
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
                val delegate = NonBlockingAssMatroskaExtractor(
                    subtitleParserFactory = subtitleParserFactory,
                    assHandler = assHandler,
                    dialogueDispatcher = dialogueDispatcher,
                    fontBudget = AssFontBudget(maxSingleFontBytes, maxTotalFontBytes)
                )
                extractors[i] = AttachmentsSeekingExtractor(delegate)
            }
        }
        extractors
    }
}

@UnstableApi
private class AttachmentsSeekingExtractor(
    private val delegate: NonBlockingAssMatroskaExtractor
) : Extractor {
    override fun sniff(input: ExtractorInput): Boolean = delegate.sniff(input)

    override fun init(output: ExtractorOutput) {
        delegate.init(output)
    }

    override fun read(input: ExtractorInput, seekPosition: PositionHolder): Int {
        val result = delegate.read(input, seekPosition)
        return delegate.maybeInterceptSeek(
            inputLength = input.length,
            currentPosition = input.position,
            result = result,
            seekPosition = seekPosition
        )
    }

    override fun seek(position: Long, timeUs: Long) {
        delegate.seek(position, timeUs)
    }

    override fun release() {
        delegate.release()
    }

    override fun getUnderlyingImplementation(): Extractor = delegate
}

/**
 * Drop-in replacement for ass-media's AssMatroskaExtractor that offloads dialogue ingestion to
 * [AssDialogueDispatcher], enforces an [AssFontBudget] with expanded font matching and arbitrary
 * EBML child ordering, and performs a one-shot seek to load EOF `Attachments` listed in SeekHead.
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
    private var pendingAttachmentData: ByteArray? = null

    private var attachmentsContentPosition = POSITION_UNSET
    private var seenAttachments = false
    private var attemptedAttachmentsSeek = false
    private var seekingToAttachments = false
    private var clusterStartedWithoutCues = false
    private var returnPositionAfterAttachments = POSITION_UNSET
    private var pendingSeekPosition = POSITION_UNSET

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

            ID_ATTACHMENTS -> {
                seenAttachments = true
                super.startMasterElement(id, contentPosition, contentSize)
            }

            ID_ATTACHED_FILE -> clearAttachment()

            ID_CLUSTER -> {
                super.startMasterElement(id, contentPosition, contentSize)
                if (!seenAttachments &&
                    !attemptedAttachmentsSeek &&
                    attachmentsContentPosition != POSITION_UNSET &&
                    attachmentsContentPosition > contentPosition &&
                    canInterceptEofAttachments()
                ) {
                    val sentSeekMap = runCatching { sentSeekMapField?.getBoolean(this) ?: false }.getOrDefault(false)
                    if (sentSeekMap) {
                        clusterStartedWithoutCues = true
                        runCatching { haveOutputSampleField?.setBoolean(this, true) }
                    }
                }
            }

            else -> super.startMasterElement(id, contentPosition, contentSize)
        }
    }

    override fun endMasterElement(id: Int) {
        when (id) {
            ID_SEEK -> {
                if (!seenAttachments &&
                    seekEntryIdField != null &&
                    seekEntryPositionField != null
                ) {
                    val entryId = runCatching { seekEntryIdField.getInt(this) }.getOrDefault(-1)
                    // MatroskaExtractor.integerElement already adds segmentContentPosition to seekEntryPosition.
                    val entryPos = runCatching { seekEntryPositionField.getLong(this) }.getOrDefault(POSITION_UNSET)
                    if (entryId == ID_ATTACHMENTS && entryPos >= 0L) {
                        attachmentsContentPosition = entryPos
                    }
                }
                super.endMasterElement(id)
            }

            ID_VIDEO -> {
                val track = getCurrentTrack(id)
                assHandler.setVideoSize(track.width, track.height)
                super.endMasterElement(id)
            }

            ID_ATTACHMENTS -> {
                if (seekingToAttachments) {
                    seekingToAttachments = false
                    pendingSeekPosition = returnPositionAfterAttachments
                    returnPositionAfterAttachments = POSITION_UNSET
                    runCatching { haveOutputSampleField?.setBoolean(this, true) }
                }
                super.endMasterElement(id)
            }

            ID_ATTACHED_FILE -> {
                val pending = pendingAttachmentData
                if (pending != null &&
                    AssFontAttachmentMatcher.isFontAttachment(currentAttachmentName, currentAttachmentMime) &&
                    fontBudget.tryConsume(pending.size)
                ) {
                    assHandler.addFont(currentAttachmentName ?: "embedded_font.ttf", pending)
                }
                clearAttachment()
            }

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
            if (name != null && mime != null) {
                if (AssFontAttachmentMatcher.isFontAttachment(name, mime) && fontBudget.tryConsume(contentSize)) {
                    val bytes = ByteArray(contentSize)
                    input.readFully(bytes, 0, contentSize)
                    assHandler.addFont(name, bytes)
                } else {
                    input.skipFully(contentSize)
                }
            } else if (!AssFontAttachmentMatcher.isDefinitelyNonFontMime(mime) && fontBudget.canFitSingle(contentSize)) {
                val bytes = ByteArray(contentSize)
                input.readFully(bytes, 0, contentSize)
                pendingAttachmentData = bytes
            } else {
                input.skipFully(contentSize)
            }
            return
        }
        super.binaryElement(id, contentSize, input)
    }

    override fun seek(position: Long, timeUs: Long) {
        seekingToAttachments = false
        returnPositionAfterAttachments = POSITION_UNSET
        pendingSeekPosition = POSITION_UNSET
        clusterStartedWithoutCues = false
        super.seek(position, timeUs)
    }

    fun maybeInterceptSeek(
        inputLength: Long,
        currentPosition: Long,
        result: Int,
        seekPosition: PositionHolder
    ): Int {
        if (pendingSeekPosition != POSITION_UNSET) {
            val target = pendingSeekPosition
            pendingSeekPosition = POSITION_UNSET
            if (target >= 0L) {
                seekPosition.position = target
                return Extractor.RESULT_SEEK
            }
        }
        if (!seenAttachments &&
            !attemptedAttachmentsSeek &&
            attachmentsContentPosition != POSITION_UNSET &&
            canInterceptEofAttachments()
        ) {
            val validTarget = attachmentsContentPosition > currentPosition &&
                (inputLength == C.LENGTH_UNSET.toLong() || attachmentsContentPosition < inputLength)
            if (result == Extractor.RESULT_SEEK) {
                val sentSeekMap = runCatching { sentSeekMapField?.getBoolean(this) ?: false }.getOrDefault(false)
                if (sentSeekMap) {
                    attemptedAttachmentsSeek = true
                    if (validTarget && seekPosition.position < attachmentsContentPosition) {
                        returnPositionAfterAttachments = seekPosition.position
                        seekingToAttachments = true
                        seekPosition.position = attachmentsContentPosition
                        return Extractor.RESULT_SEEK
                    }
                }
            } else if (result == Extractor.RESULT_CONTINUE && clusterStartedWithoutCues) {
                clusterStartedWithoutCues = false
                attemptedAttachmentsSeek = true
                if (validTarget) {
                    returnPositionAfterAttachments = currentPosition
                    seekingToAttachments = true
                    seekPosition.position = attachmentsContentPosition
                    return Extractor.RESULT_SEEK
                }
            }
        }
        return result
    }

    private fun canInterceptEofAttachments(): Boolean {
        return seekEntryIdField != null &&
            seekEntryPositionField != null &&
            sentSeekMapField != null &&
            haveOutputSampleField != null
    }

    private fun clearAttachment() {
        currentAttachmentName = null
        currentAttachmentMime = null
        pendingAttachmentData = null
    }

    companion object {
        private const val POSITION_UNSET = -1L

        private const val ID_EBML = 0x1A45DFA3
        private const val ID_SEEK = 0x4DBB
        private const val ID_CLUSTER = 0x1F43B675
        private const val ID_VIDEO = 0xE0
        private const val ID_ATTACHMENTS = 0x1941A469
        private const val ID_ATTACHED_FILE = 0x61A7
        private const val ID_FILE_NAME = 0x466E
        private const val ID_FILE_MIME_TYPE = 0x4660
        private const val ID_FILE_DATA = 0x465C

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

        private val seekEntryIdField: Field? = runCatching {
            MatroskaExtractor::class.java.getDeclaredField("seekEntryId").apply {
                isAccessible = true
            }
        }.getOrNull()

        private val seekEntryPositionField: Field? = runCatching {
            MatroskaExtractor::class.java.getDeclaredField("seekEntryPosition").apply {
                isAccessible = true
            }
        }.getOrNull()

        private val sentSeekMapField: Field? = runCatching {
            MatroskaExtractor::class.java.getDeclaredField("sentSeekMap").apply {
                isAccessible = true
            }
        }.getOrNull()

        private val haveOutputSampleField: Field? = runCatching {
            MatroskaExtractor::class.java.getDeclaredField("haveOutputSample").apply {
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
