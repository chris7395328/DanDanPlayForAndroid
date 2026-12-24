package com.xyoye.player.kernel.impl.mpv

import com.xyoye.data_component.enums.PlayState
import dev.jdtech.mpv.MPVLib

sealed class MpvStateAction {
    object NotifyPrepared : MpvStateAction()
    object NotifyRenderingStart : MpvStateAction()
    data class NotifyPlayState(val playState: PlayState) : MpvStateAction()
    object NotifyBufferingStart : MpvStateAction()
    object NotifyBufferingEnd : MpvStateAction()
    object NotifyCompletion : MpvStateAction()
    data class NotifyError(val errorCode: Int) : MpvStateAction()
}

/**
 * Pure-Kotlin state machine translating MPV events and properties into
 * DanDanPlay controller callbacks while preventing duplicate events or
 * buffering-induced unpause (which would desynchronize Danmaku).
 */
class MpvPlaybackStateTracker {

    @Volatile
    var isPrepared: Boolean = false
        private set

    @Volatile
    var hasRenderedFirstFrame: Boolean = false
        private set

    @Volatile
    var playWhenReady: Boolean = true
        private set

    @Volatile
    var isPaused: Boolean = false
        private set

    @Volatile
    var isBuffering: Boolean = false
        private set

    @Volatile
    var isCompleted: Boolean = false
        private set

    @Volatile
    var isReleased: Boolean = false
        private set

    fun isPlaying(): Boolean {
        return !isReleased &&
            isPrepared &&
            playWhenReady &&
            !isPaused &&
            !isBuffering &&
            !isCompleted
    }

    fun resetForNewMedia() {
        if (isReleased) {
            return
        }
        isPrepared = false
        hasRenderedFirstFrame = false
        playWhenReady = true
        isPaused = false
        isBuffering = false
        isCompleted = false
    }

    fun markReleased() {
        isReleased = true
        playWhenReady = false
        isBuffering = false
    }

    fun onStartRequested() {
        if (isReleased) {
            return
        }
        playWhenReady = true
        isCompleted = false
    }

    fun onPauseRequested() {
        if (isReleased) {
            return
        }
        playWhenReady = false
    }

    fun onStopRequested() {
        if (isReleased) {
            return
        }
        playWhenReady = false
        isBuffering = false
    }

    fun onFileLoaded(): List<MpvStateAction> {
        if (isReleased) {
            return emptyList()
        }
        val actions = mutableListOf<MpvStateAction>()
        isCompleted = false
        if (!isPrepared) {
            isPrepared = true
            actions.add(MpvStateAction.NotifyPrepared)
        }
        return actions
    }

    fun onPlaybackRestart(): List<MpvStateAction> {
        if (isReleased || !isPrepared || isCompleted) {
            return emptyList()
        }
        val actions = mutableListOf<MpvStateAction>()
        if (!hasRenderedFirstFrame) {
            hasRenderedFirstFrame = true
            if (playWhenReady && !isPaused && !isBuffering) {
                actions.add(MpvStateAction.NotifyRenderingStart)
            } else if (!playWhenReady || isPaused) {
                actions.add(MpvStateAction.NotifyPlayState(PlayState.STATE_PAUSED))
            }
            return actions
        }

        if (isBuffering) {
            isBuffering = false
            if (playWhenReady && !isPaused) {
                actions.add(MpvStateAction.NotifyBufferingEnd)
            }
        }
        return actions
    }

    fun onPauseChanged(paused: Boolean): List<MpvStateAction> {
        if (isReleased) {
            return emptyList()
        }
        val changed = isPaused != paused
        isPaused = paused
        if (!isPrepared || isCompleted || !changed) {
            return emptyList()
        }
        return if (paused) {
            listOf(MpvStateAction.NotifyPlayState(PlayState.STATE_PAUSED))
        } else if (playWhenReady && !isBuffering) {
            listOf(MpvStateAction.NotifyPlayState(PlayState.STATE_PLAYING))
        } else {
            emptyList()
        }
    }

    fun onBufferingChanged(buffering: Boolean): List<MpvStateAction> {
        if (isReleased) {
            return emptyList()
        }
        if (isBuffering == buffering) {
            return emptyList()
        }
        isBuffering = buffering

        if (!isPrepared || isCompleted) {
            return emptyList()
        }

        // Never override an explicit user pause with buffering events (keeps Danmaku in sync)
        if (!playWhenReady || isPaused) {
            return emptyList()
        }

        return if (buffering) {
            listOf(MpvStateAction.NotifyBufferingStart)
        } else {
            listOf(MpvStateAction.NotifyBufferingEnd)
        }
    }

    fun onEndFile(reason: Int, error: Int): List<MpvStateAction> {
        if (isReleased) {
            return emptyList()
        }
        isBuffering = false
        return when (reason) {
            MPVLib.MpvEndFileReason.MPV_END_FILE_REASON_EOF -> {
                if (isCompleted) {
                    emptyList()
                } else {
                    isCompleted = true
                    playWhenReady = false
                    listOf(MpvStateAction.NotifyCompletion)
                }
            }

            MPVLib.MpvEndFileReason.MPV_END_FILE_REASON_ERROR -> {
                playWhenReady = false
                listOf(MpvStateAction.NotifyError(error))
            }

            // STOP / QUIT / REDIRECT are lifecycle transitions, not completion or error
            else -> emptyList()
        }
    }
}
