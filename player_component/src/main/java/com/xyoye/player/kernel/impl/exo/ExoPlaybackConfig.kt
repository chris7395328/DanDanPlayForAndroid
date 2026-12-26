package com.xyoye.player.kernel.impl.exo

data class ExoBufferConfig(
    val minBufferMs: Int,
    val maxBufferMs: Int,
    val bufferForPlaybackMs: Int,
    val bufferForPlaybackAfterRebufferMs: Int,
    val targetBufferBytes: Int,
    val assCacheSizeMb: Int,
    val assGlyphSize: Int
)

/**
 * Pure-Kotlin buffering, HTTP timeout, and libass cache configuration for Media3 ExoPlayer.
 */
object ExoPlaybackConfig {
    const val HTTP_CONNECT_TIMEOUT_MS = 15_000
    const val HTTP_READ_TIMEOUT_MS = 15_000

    private const val MIN_BUFFER_MS = 20_000
    private const val MAX_BUFFER_MS = 45_000
    private const val BUFFER_FOR_PLAYBACK_MS = 2_000
    private const val BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS = 4_000

    private const val TARGET_BUFFER_BYTES_64BIT = 64 * 1024 * 1024
    private const val TARGET_BUFFER_BYTES_32BIT = 28 * 1024 * 1024

    private const val ASS_CACHE_MB_64BIT = 96
    private const val ASS_CACHE_MB_32BIT = 32

    private const val ASS_GLYPH_SIZE_64BIT = 10_000
    private const val ASS_GLYPH_SIZE_32BIT = 5_000

    fun forArchitecture(is64Bit: Boolean): ExoBufferConfig {
        return ExoBufferConfig(
            minBufferMs = MIN_BUFFER_MS,
            maxBufferMs = MAX_BUFFER_MS,
            bufferForPlaybackMs = BUFFER_FOR_PLAYBACK_MS,
            bufferForPlaybackAfterRebufferMs = BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS,
            targetBufferBytes = if (is64Bit) TARGET_BUFFER_BYTES_64BIT else TARGET_BUFFER_BYTES_32BIT,
            assCacheSizeMb = if (is64Bit) ASS_CACHE_MB_64BIT else ASS_CACHE_MB_32BIT,
            assGlyphSize = if (is64Bit) ASS_GLYPH_SIZE_64BIT else ASS_GLYPH_SIZE_32BIT
        )
    }
}
