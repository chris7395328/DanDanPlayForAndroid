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

    fun hasFontMagicHeader(data: ByteArray, length: Int = data.size): Boolean {
        val safeLen = length.coerceAtMost(data.size)
        if (safeLen >= 4) {
            val b0 = data[0].toInt() and 0xFF
            val b1 = data[1].toInt() and 0xFF
            val b2 = data[2].toInt() and 0xFF
            val b3 = data[3].toInt() and 0xFF
            // TrueType sfnt (00 01 00 00)
            if (b0 == 0x00 && b1 == 0x01 && b2 == 0x00 && b3 == 0x00) return true
            // Apple TrueType ("true")
            if (b0 == 't'.code && b1 == 'r'.code && b2 == 'u'.code && b3 == 'e'.code) return true
            // OpenType CFF ("OTTO")
            if (b0 == 'O'.code && b1 == 'T'.code && b2 == 'T'.code && b3 == 'O'.code) return true
            // TrueType Collection ("ttcf")
            if (b0 == 't'.code && b1 == 't'.code && b2 == 'c'.code && b3 == 'f'.code) return true
            // WOFF ("wOFF") and WOFF2 ("wOF2")
            if (b0 == 'w'.code && b1 == 'O'.code && b2 == 'F'.code && (b3 == 'F'.code || b3 == '2'.code)) {
                return true
            }
        }
        // PostScript Type 1 PFB (80 01)
        if (safeLen >= 2) {
            val b0 = data[0].toInt() and 0xFF
            val b1 = data[1].toInt() and 0xFF
            if (b0 == 0x80 && b1 == 0x01) return true
        }
        return false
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

/**
 * Tracks SeekHead/Attachments discovery and plans one-shot forward EOF metadata seeks
 * (either directly to Attachments or via a secondary SeekHead at EOF).
 */
internal class EofAttachmentsSeekPlanner {
    companion object {
        const val POSITION_UNSET = -1L
        const val ID_SEEK_HEAD = 0x114D9B74
        const val ID_ATTACHMENTS = 0x1941A469
    }

    var attachmentsPosition: Long = POSITION_UNSET
        private set
    var secondarySeekHeadPosition: Long = POSITION_UNSET
        private set
    var seenAttachments: Boolean = false
        private set
    var attemptedMetadataSeek: Boolean = false
        private set
    var seekingToSecondarySeekHead: Boolean = false
        private set
    var seekingToAttachments: Boolean = false
        private set
    var returnPosition: Long = POSITION_UNSET
        private set
    var pendingSeekPosition: Long = POSITION_UNSET
        private set

    fun onSeekEntry(entryId: Int, entryPos: Long, currentSeekHeadContentPos: Long) {
        if (entryId == ID_ATTACHMENTS && entryPos >= 0L) {
            attachmentsPosition = entryPos
        } else if (entryId == ID_SEEK_HEAD &&
            entryPos > 0L &&
            entryPos > currentSeekHeadContentPos &&
            secondarySeekHeadPosition == POSITION_UNSET
        ) {
            secondarySeekHeadPosition = entryPos
        }
    }

    fun onAttachmentsStart() {
        seenAttachments = true
    }

    fun hasEofTargetAfter(position: Long): Boolean {
        return (attachmentsPosition != POSITION_UNSET && attachmentsPosition > position) ||
            (secondarySeekHeadPosition != POSITION_UNSET && secondarySeekHeadPosition > position)
    }

    fun onSecondarySeekHeadEnd(inputLength: Long): Boolean {
        if (!seekingToSecondarySeekHead) {
            return false
        }
        seekingToSecondarySeekHead = false
        if (!seenAttachments && isValidForwardTarget(attachmentsPosition, returnPosition, inputLength)) {
            seekingToAttachments = true
            pendingSeekPosition = attachmentsPosition
        } else {
            pendingSeekPosition = returnPosition
            returnPosition = POSITION_UNSET
        }
        return true
    }

    fun onAttachmentsEnd(): Boolean {
        if (!seekingToAttachments) {
            return false
        }
        seekingToAttachments = false
        pendingSeekPosition = returnPosition
        returnPosition = POSITION_UNSET
        return true
    }

    fun onUnexpectedLevel1Element(): Boolean {
        if (!seekingToAttachments && !seekingToSecondarySeekHead) {
            return false
        }
        seekingToAttachments = false
        seekingToSecondarySeekHead = false
        pendingSeekPosition = returnPosition
        returnPosition = POSITION_UNSET
        return true
    }

    fun onResetSeek() {
        seekingToSecondarySeekHead = false
        seekingToAttachments = false
        returnPosition = POSITION_UNSET
        pendingSeekPosition = POSITION_UNSET
    }

    fun maybeIntercept(
        inputLength: Long,
        currentPosition: Long,
        result: Int,
        seekPosition: PositionHolder,
        sentSeekMap: Boolean,
        clusterStartedWithoutCues: Boolean,
        canIntercept: Boolean,
        onEofDuringAttachments: (() -> Unit)? = null,
        onEofSeekStarted: (() -> Unit)? = null
    ): Int {
        if (pendingSeekPosition != POSITION_UNSET) {
            val target = pendingSeekPosition
            pendingSeekPosition = POSITION_UNSET
            if (target >= 0L) {
                seekPosition.position = target
                return Extractor.RESULT_SEEK
            }
        }
        if ((seekingToAttachments || seekingToSecondarySeekHead) && result == Extractor.RESULT_END_OF_INPUT) {
            if (seekingToAttachments) {
                onEofDuringAttachments?.invoke()
            }
            seekingToAttachments = false
            seekingToSecondarySeekHead = false
            if (returnPosition >= 0L) {
                seekPosition.position = returnPosition
                returnPosition = POSITION_UNSET
                return Extractor.RESULT_SEEK
            }
            return result
        }
        if (!seenAttachments && !attemptedMetadataSeek && canIntercept) {
            val shouldTrigger: Boolean
            val returnTarget: Long
            if (result == Extractor.RESULT_SEEK && sentSeekMap) {
                // Compare against the Cluster 1 return offset, NOT currentPosition (which is at end of Cues).
                shouldTrigger = true
                returnTarget = seekPosition.position
            } else if (result == Extractor.RESULT_CONTINUE && clusterStartedWithoutCues) {
                shouldTrigger = true
                returnTarget = currentPosition
            } else {
                shouldTrigger = false
                returnTarget = POSITION_UNSET
            }
            if (shouldTrigger && returnTarget >= 0L) {
                attemptedMetadataSeek = true
                if (isValidForwardTarget(attachmentsPosition, returnTarget, inputLength)) {
                    returnPosition = returnTarget
                    seekingToAttachments = true
                    seekPosition.position = attachmentsPosition
                    onEofSeekStarted?.invoke()
                    return Extractor.RESULT_SEEK
                } else if (isValidForwardTarget(secondarySeekHeadPosition, returnTarget, inputLength)) {
                    returnPosition = returnTarget
                    seekingToSecondarySeekHead = true
                    seekPosition.position = secondarySeekHeadPosition
                    onEofSeekStarted?.invoke()
                    return Extractor.RESULT_SEEK
                }
            }
        }
        return result
    }

    private fun isValidForwardTarget(targetPos: Long, returnTarget: Long, inputLength: Long): Boolean {
        return targetPos != POSITION_UNSET &&
            targetPos > returnTarget &&
            (inputLength == C.LENGTH_UNSET.toLong() || targetPos < inputLength)
    }
}

@UnstableApi
internal fun ExtractorsFactory.withNonBlockingAssMkvSupport(
    subtitleParserFactory: SubtitleParser.Factory,
    assHandler: AssHandler,
    dialogueDispatcher: AssDialogueDispatcher,
    maxSingleFontBytes: Int,
    maxTotalFontBytes: Long,
    onFontLoaded: ((String) -> Unit)? = null,
    allowEofAttachmentSeekProvider: () -> Boolean = { true },
    onEofMetadataSeek: (() -> Unit)? = null,
    onAttachmentSkipped: ((Long) -> Unit)? = null
): ExtractorsFactory {
    return ExtractorsFactory {
        val extractors = this@withNonBlockingAssMkvSupport.createExtractors()
        for (i in extractors.indices) {
            if (extractors[i] is MatroskaExtractor) {
                val delegate = NonBlockingAssMatroskaExtractor(
                    subtitleParserFactory = subtitleParserFactory,
                    assHandler = assHandler,
                    dialogueDispatcher = dialogueDispatcher,
                    fontBudget = AssFontBudget(maxSingleFontBytes, maxTotalFontBytes),
                    onFontLoaded = onFontLoaded,
                    allowEofAttachmentSeekProvider = allowEofAttachmentSeekProvider,
                    onEofMetadataSeek = onEofMetadataSeek,
                    onAttachmentSkipped = onAttachmentSkipped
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
        val inputLength = input.length
        delegate.updateLastInputLength(inputLength)
        val result = delegate.read(input, seekPosition)
        return delegate.maybeInterceptSeek(
            inputLength = inputLength,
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
 * [AssDialogueDispatcher], enforces an [AssFontBudget] with expanded font matching, binary magic
 * sniffing, and arbitrary EBML child ordering, and performs one-shot seeks to load EOF
 * `Attachments` (directly or via a secondary `SeekHead`).
 */
@UnstableApi
internal class NonBlockingAssMatroskaExtractor(
    subtitleParserFactory: SubtitleParser.Factory,
    private val assHandler: AssHandler,
    private val dialogueDispatcher: AssDialogueDispatcher,
    private val fontBudget: AssFontBudget,
    flags: Int = 0,
    private val onFontLoaded: ((String) -> Unit)? = null,
    private val allowEofAttachmentSeekProvider: () -> Boolean = { true },
    private val onEofMetadataSeek: (() -> Unit)? = null,
    private val onAttachmentSkipped: ((Long) -> Unit)? = null
) : MatroskaExtractor(subtitleParserFactory, flags) {

    private var currentAttachmentName: String? = null
    private var currentAttachmentMime: String? = null
    private var pendingAttachmentData: ByteArray? = null

    private val seekPlanner = EofAttachmentsSeekPlanner()
    private var currentSeekHeadContentPos = 0L
    private var lastInputLength = C.LENGTH_UNSET.toLong()
    private var clusterStartedWithoutCues = false
    private var hasAssTrack = false

    fun markHasAssTrack() {
        hasAssTrack = true
    }

    private val subtitleSample: ParsableByteArray? = subtitleSampleField?.let {
        runCatching { it.get(this) as? ParsableByteArray }.getOrNull()
    }

    fun getSubtitleSample(): ParsableByteArray? = subtitleSample

    fun updateLastInputLength(inputLength: Long) {
        lastInputLength = inputLength
    }

    override fun getElementType(id: Int): Int {
        return when (id) {
            ID_ATTACHMENTS, ID_ATTACHED_FILE -> EbmlProcessor.ELEMENT_TYPE_MASTER
            ID_FILE_NAME, ID_FILE_MIME_TYPE -> EbmlProcessor.ELEMENT_TYPE_STRING
            ID_FILE_DATA -> EbmlProcessor.ELEMENT_TYPE_BINARY
            ID_CHAPTERS, ID_TAGS -> {
                if (seekPlanner.seekingToAttachments || seekPlanner.seekingToSecondarySeekHead) {
                    EbmlProcessor.ELEMENT_TYPE_MASTER
                } else {
                    super.getElementType(id)
                }
            }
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

            ID_SEEK_HEAD -> {
                currentSeekHeadContentPos = contentPosition
                super.startMasterElement(id, contentPosition, contentSize)
            }

            ID_ATTACHMENTS -> {
                seekPlanner.onAttachmentsStart()
                super.startMasterElement(id, contentPosition, contentSize)
            }

            ID_ATTACHED_FILE -> clearAttachment()

            ID_CLUSTER -> {
                if (seekPlanner.onUnexpectedLevel1Element()) {
                    popTopMasterElementOnAbort()
                    runCatching { haveOutputSampleField?.setBoolean(this, true) }
                    return
                }
                super.startMasterElement(id, contentPosition, contentSize)
                if (!seekPlanner.seenAttachments &&
                    !seekPlanner.attemptedMetadataSeek &&
                    seekPlanner.hasEofTargetAfter(contentPosition) &&
                    canInterceptEofAttachments()
                ) {
                    val sentSeekMap = runCatching { sentSeekMapField?.getBoolean(this) ?: false }.getOrDefault(false)
                    if (sentSeekMap) {
                        clusterStartedWithoutCues = true
                        runCatching { haveOutputSampleField?.setBoolean(this, true) }
                    }
                }
            }

            ID_CUES, ID_CHAPTERS, ID_TAGS -> {
                if (seekPlanner.onUnexpectedLevel1Element()) {
                    popTopMasterElementOnAbort()
                    runCatching { haveOutputSampleField?.setBoolean(this, true) }
                    return
                }
                super.startMasterElement(id, contentPosition, contentSize)
            }

            else -> super.startMasterElement(id, contentPosition, contentSize)
        }
    }

    override fun endMasterElement(id: Int) {
        when (id) {
            ID_SEEK -> {
                if (!seekPlanner.seenAttachments &&
                    seekEntryIdField != null &&
                    seekEntryPositionField != null
                ) {
                    val entryId = runCatching { seekEntryIdField.getInt(this) }.getOrDefault(-1)
                    // MatroskaExtractor.integerElement already adds segmentContentPosition to seekEntryPosition.
                    val entryPos = runCatching { seekEntryPositionField.getLong(this) }
                        .getOrDefault(EofAttachmentsSeekPlanner.POSITION_UNSET)
                    seekPlanner.onSeekEntry(entryId, entryPos, currentSeekHeadContentPos)
                }
                super.endMasterElement(id)
            }

            ID_SEEK_HEAD -> {
                if (seekPlanner.onSecondarySeekHeadEnd(lastInputLength)) {
                    runCatching { haveOutputSampleField?.setBoolean(this, true) }
                }
                super.endMasterElement(id)
            }

            ID_VIDEO -> {
                val track = getCurrentTrack(id)
                assHandler.setVideoSize(track.width, track.height)
                super.endMasterElement(id)
            }

            ID_ATTACHMENTS -> {
                if (seekPlanner.onAttachmentsEnd()) {
                    runCatching { haveOutputSampleField?.setBoolean(this, true) }
                }
                super.endMasterElement(id)
            }

            ID_ATTACHED_FILE -> flushPendingAttachment()

            else -> super.endMasterElement(id)
        }
    }

    override fun stringElement(id: Int, value: String) {
        when (id) {
            ID_FILE_NAME -> currentAttachmentName = value
            ID_FILE_MIME_TYPE -> currentAttachmentMime = value
            ID_CODEC_ID -> {
                if (value == "S_TEXT/ASS" || value == "S_TEXT/SSA") {
                    hasAssTrack = true
                }
                super.stringElement(id, value)
            }
            else -> super.stringElement(id, value)
        }
    }

    override fun binaryElement(id: Int, contentSize: Int, input: ExtractorInput) {
        if (id == ID_FILE_DATA) {
            if (contentSize <= 0) {
                input.skipFully(0)
                return
            }
            val name = currentAttachmentName
            val mime = currentAttachmentMime
            if (AssFontAttachmentMatcher.isDefinitelyNonFontMime(mime)) {
                input.skipFully(contentSize)
                onAttachmentSkipped?.invoke(contentSize.toLong())
                return
            }
            if (name != null && mime != null) {
                if (AssFontAttachmentMatcher.isFontAttachment(name, mime)) {
                    if (fontBudget.tryConsume(contentSize)) {
                        val bytes = ByteArray(contentSize)
                        input.readFully(bytes, 0, contentSize)
                        addLoadedFont(name, bytes)
                    } else {
                        input.skipFully(contentSize)
                        onAttachmentSkipped?.invoke(contentSize.toLong())
                    }
                } else if (fontBudget.canFitSingle(contentSize)) {
                    val prefixLen = minOf(contentSize, 4)
                    val prefix = ByteArray(prefixLen)
                    input.readFully(prefix, 0, prefixLen)
                    if (AssFontAttachmentMatcher.hasFontMagicHeader(prefix, prefixLen) &&
                        fontBudget.tryConsume(contentSize)
                    ) {
                        val bytes = ByteArray(contentSize)
                        System.arraycopy(prefix, 0, bytes, 0, prefixLen)
                        if (contentSize > prefixLen) {
                            input.readFully(bytes, prefixLen, contentSize - prefixLen)
                        }
                        addLoadedFont(name, bytes)
                    } else if (contentSize > prefixLen) {
                        val skipLen = contentSize - prefixLen
                        input.skipFully(skipLen)
                        onAttachmentSkipped?.invoke(skipLen.toLong())
                    }
                } else {
                    input.skipFully(contentSize)
                    onAttachmentSkipped?.invoke(contentSize.toLong())
                }
            } else if (fontBudget.canFitSingle(contentSize)) {
                val bytes = ByteArray(contentSize)
                input.readFully(bytes, 0, contentSize)
                pendingAttachmentData = bytes
            } else {
                input.skipFully(contentSize)
                onAttachmentSkipped?.invoke(contentSize.toLong())
            }
            return
        }
        super.binaryElement(id, contentSize, input)
    }

    override fun seek(position: Long, timeUs: Long) {
        seekPlanner.onResetSeek()
        clusterStartedWithoutCues = false
        super.seek(position, timeUs)
    }

    fun maybeInterceptSeek(
        inputLength: Long,
        currentPosition: Long,
        result: Int,
        seekPosition: PositionHolder
    ): Int {
        val sentSeekMap = runCatching { sentSeekMapField?.getBoolean(this) ?: false }.getOrDefault(false)
        val triggeredWithoutCues = result == Extractor.RESULT_CONTINUE && clusterStartedWithoutCues
        if (triggeredWithoutCues) {
            clusterStartedWithoutCues = false
        }
        return seekPlanner.maybeIntercept(
            inputLength = inputLength,
            currentPosition = currentPosition,
            result = result,
            seekPosition = seekPosition,
            sentSeekMap = sentSeekMap,
            clusterStartedWithoutCues = triggeredWithoutCues,
            canIntercept = canInterceptEofAttachments(),
            onEofDuringAttachments = { flushPendingAttachment() },
            onEofSeekStarted = onEofMetadataSeek
        )
    }

    private fun flushPendingAttachment() {
        val pending = pendingAttachmentData
        if (pending != null &&
            !AssFontAttachmentMatcher.isDefinitelyNonFontMime(currentAttachmentMime) &&
            (AssFontAttachmentMatcher.isFontAttachment(currentAttachmentName, currentAttachmentMime) ||
                AssFontAttachmentMatcher.hasFontMagicHeader(pending)) &&
            fontBudget.tryConsume(pending.size)
        ) {
            addLoadedFont(currentAttachmentName ?: "embedded_font.ttf", pending)
        }
        clearAttachment()
    }

    private fun addLoadedFont(name: String, bytes: ByteArray) {
        assHandler.addFont(name, bytes)
        onFontLoaded?.invoke(name)
    }

    private fun popTopMasterElementOnAbort() {
        val rf = readerField ?: return
        val sf = ebmlMasterStackField ?: return
        runCatching {
            val reader = rf.get(this) ?: return
            val stack = sf.get(reader) as? java.util.ArrayDeque<*> ?: return
            // Preserve the outer Segment master element while discarding the aborted level-1 element.
            if (stack.size > 1) {
                stack.pop()
            }
        }
    }

    private fun canInterceptEofAttachments(): Boolean {
        return hasAssTrack &&
            allowEofAttachmentSeekProvider() &&
            seekEntryIdField != null &&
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
        private const val ID_EBML = 0x1A45DFA3
        private const val ID_CODEC_ID = 0x86
        private const val ID_SEEK_HEAD = EofAttachmentsSeekPlanner.ID_SEEK_HEAD
        private const val ID_SEEK = 0x4DBB
        private const val ID_CLUSTER = 0x1F43B675
        private const val ID_CUES = 0x1C53BB6B
        private const val ID_CHAPTERS = 0x1043A770
        private const val ID_TAGS = 0x1254C367
        private const val ID_VIDEO = 0xE0
        private const val ID_ATTACHMENTS = EofAttachmentsSeekPlanner.ID_ATTACHMENTS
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

        internal val readerField: Field? = runCatching {
            MatroskaExtractor::class.java.getDeclaredField("reader").apply {
                isAccessible = true
            }
        }.getOrNull()

        internal val ebmlMasterStackField: Field? = runCatching {
            Class.forName("androidx.media3.extractor.mkv.DefaultEbmlReader")
                .getDeclaredField("masterElementsStack").apply {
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
            extractor.markHasAssTrack()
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
        if (isAss && id != null && timeUs != C.TIME_UNSET && size > 0 && sample != null) {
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
