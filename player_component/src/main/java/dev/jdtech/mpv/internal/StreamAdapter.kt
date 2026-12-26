package dev.jdtech.mpv.internal

@Suppress("unused")
internal class StreamAdapter {
    fun buffer(): ByteArray = ByteArray(0)
    fun read(n: Int): Int = 0
    fun seek(offset: Long): Long = -1L
    fun size(): Long = -1L
    fun close() = Unit
    fun cancel() = Unit
}
