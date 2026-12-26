package com.xyoye.player.kernel.impl.exo

data class ExoBufferConfig(
    val minBufferMs: Int,
    val maxBufferMs: Int,
    val bufferForPlaybackMs: Int,
    val bufferForPlaybackAfterRebufferMs: Int,
    val targetBufferBytes: Int,
    val assCacheSizeMb: Int,
    val assGlyphSize: Int,
    val assMaxRenderPixels: Int,
    val maxSingleFontBytes: Int,
    val maxTotalFontBytes: Long
)

/**
 * Pure-Kotlin buffering, HTTP timeout, and libass cache configuration for Media3 ExoPlayer.
 */
object ExoPlaybackConfig {
    const val HTTP_CONNECT_TIMEOUT_MS = 15_000
    const val HTTP_READ_TIMEOUT_MS = 15_000

    private const val MIN_BUFFER_MS = 20_000
    private const val MAX_BUFFER_MS = 45_000
    private const val BUFFER_FOR_PLAYBACK_MS = 1_500
    private const val BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS = 3_500

    private const val TARGET_BUFFER_BYTES_64BIT = 96 * 1024 * 1024
    private const val TARGET_BUFFER_BYTES_32BIT = 48 * 1024 * 1024
    private const val MIN_TARGET_BUFFER_BYTES_64BIT = 64L * 1024 * 1024
    private const val MAX_TARGET_BUFFER_BYTES_64BIT = 128L * 1024 * 1024
    private const val MIN_TARGET_BUFFER_BYTES_32BIT = 36L * 1024 * 1024
    private const val MAX_TARGET_BUFFER_BYTES_32BIT = 64L * 1024 * 1024

    private const val ASS_CACHE_MB_64BIT = 64
    private const val ASS_CACHE_MB_32BIT = 24

    private const val ASS_GLYPH_SIZE_64BIT = 8_000
    private const val ASS_GLYPH_SIZE_32BIT = 4_000

    private const val ASS_MAX_PIXELS_64BIT = 1920 * 1080
    private const val ASS_MAX_PIXELS_32BIT = 1280 * 720

    private const val MAX_SINGLE_FONT_BYTES_64BIT = 64 * 1024 * 1024
    private const val MAX_SINGLE_FONT_BYTES_32BIT = 40 * 1024 * 1024

    private const val MAX_TOTAL_FONT_BYTES_64BIT = 256L * 1024 * 1024
    private const val MAX_TOTAL_FONT_BYTES_32BIT_LARGE_HEAP = 128L * 1024 * 1024
    private const val MAX_TOTAL_FONT_BYTES_32BIT = 96L * 1024 * 1024
    private const val LARGE_HEAP_THRESHOLD_BYTES = 384L * 1024 * 1024

    fun forArchitecture(is64Bit: Boolean, maxHeapBytes: Long = 0L): ExoBufferConfig {
        val targetBufferBytes = if (is64Bit) {
            if (maxHeapBytes > 0L) {
                (maxHeapBytes / 4L)
                    .coerceIn(MIN_TARGET_BUFFER_BYTES_64BIT, MAX_TARGET_BUFFER_BYTES_64BIT)
                    .toInt()
            } else {
                TARGET_BUFFER_BYTES_64BIT
            }
        } else {
            if (maxHeapBytes > 0L) {
                (maxHeapBytes / 4L)
                    .coerceIn(MIN_TARGET_BUFFER_BYTES_32BIT, MAX_TARGET_BUFFER_BYTES_32BIT)
                    .toInt()
            } else {
                TARGET_BUFFER_BYTES_32BIT
            }
        }
        val maxTotalFontBytes = if (is64Bit) {
            MAX_TOTAL_FONT_BYTES_64BIT
        } else if (maxHeapBytes >= LARGE_HEAP_THRESHOLD_BYTES) {
            MAX_TOTAL_FONT_BYTES_32BIT_LARGE_HEAP
        } else {
            MAX_TOTAL_FONT_BYTES_32BIT
        }
        return ExoBufferConfig(
            minBufferMs = MIN_BUFFER_MS,
            maxBufferMs = MAX_BUFFER_MS,
            bufferForPlaybackMs = BUFFER_FOR_PLAYBACK_MS,
            bufferForPlaybackAfterRebufferMs = BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS,
            targetBufferBytes = targetBufferBytes,
            assCacheSizeMb = if (is64Bit) ASS_CACHE_MB_64BIT else ASS_CACHE_MB_32BIT,
            assGlyphSize = if (is64Bit) ASS_GLYPH_SIZE_64BIT else ASS_GLYPH_SIZE_32BIT,
            assMaxRenderPixels = if (is64Bit) ASS_MAX_PIXELS_64BIT else ASS_MAX_PIXELS_32BIT,
            maxSingleFontBytes = if (is64Bit) MAX_SINGLE_FONT_BYTES_64BIT else MAX_SINGLE_FONT_BYTES_32BIT,
            maxTotalFontBytes = maxTotalFontBytes
        )
    }
}
