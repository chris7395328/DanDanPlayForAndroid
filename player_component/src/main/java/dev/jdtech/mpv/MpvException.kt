package dev.jdtech.mpv

@Suppress("unused")
class MpvException(val error: Int, val operation: String) :
    RuntimeException("$operation failed (mpv error $error)")
