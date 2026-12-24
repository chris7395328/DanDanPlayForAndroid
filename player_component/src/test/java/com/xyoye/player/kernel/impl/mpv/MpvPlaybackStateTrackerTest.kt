package com.xyoye.player.kernel.impl.mpv

import com.xyoye.data_component.enums.PlayState
import dev.jdtech.mpv.MPVLib
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MpvPlaybackStateTrackerTest {

    @Test
    fun fileLoadedAndFirstFrameTransitionToPlaying() {
        val tracker = MpvPlaybackStateTracker()

        assertEquals(listOf(MpvStateAction.NotifyPrepared), tracker.onFileLoaded())
        assertTrue(tracker.isPrepared)
        assertFalse(tracker.hasRenderedFirstFrame)

        assertEquals(listOf(MpvStateAction.NotifyRenderingStart), tracker.onPlaybackRestart())
        assertTrue(tracker.hasRenderedFirstFrame)
        assertTrue(tracker.isPlaying())

        // Duplicate fileLoaded should not notify prepared twice
        assertTrue(tracker.onFileLoaded().isEmpty())
    }

    @Test
    fun bufferingWhilePausedDoesNotResumeOrNotifyBuffering() {
        val tracker = MpvPlaybackStateTracker()
        tracker.onFileLoaded()
        tracker.onPlaybackRestart()
        assertTrue(tracker.isPlaying())

        tracker.onPauseRequested()
        assertEquals(
            listOf(MpvStateAction.NotifyPlayState(PlayState.STATE_PAUSED)),
            tracker.onPauseChanged(true)
        )
        assertFalse(tracker.isPlaying())

        // Buffering events while paused must NOT unpause or desync Danmaku
        assertTrue(tracker.onBufferingChanged(true).isEmpty())
        assertTrue(tracker.onBufferingChanged(false).isEmpty())
        assertTrue(tracker.onPlaybackRestart().isEmpty())
        assertFalse(tracker.isPlaying())
    }

    @Test
    fun bufferingWhilePlayingNotifiesStartAndEnd() {
        val tracker = MpvPlaybackStateTracker()
        tracker.onFileLoaded()
        tracker.onPlaybackRestart()

        assertEquals(listOf(MpvStateAction.NotifyBufferingStart), tracker.onBufferingChanged(true))
        assertFalse(tracker.isPlaying())

        assertEquals(listOf(MpvStateAction.NotifyBufferingEnd), tracker.onBufferingChanged(false))
        assertTrue(tracker.isPlaying())
    }

    @Test
    fun endFileDistinguishesEofStopQuitAndError() {
        val tracker = MpvPlaybackStateTracker()
        tracker.onFileLoaded()
        tracker.onPlaybackRestart()

        // Stop/Quit/Redirect should not emit completion or error
        assertTrue(tracker.onEndFile(MPVLib.MpvEndFileReason.MPV_END_FILE_REASON_STOP, 0).isEmpty())
        assertTrue(tracker.onEndFile(MPVLib.MpvEndFileReason.MPV_END_FILE_REASON_QUIT, 0).isEmpty())
        assertTrue(tracker.onEndFile(MPVLib.MpvEndFileReason.MPV_END_FILE_REASON_REDIRECT, 0).isEmpty())

        // Error emits NotifyError
        assertEquals(
            listOf(MpvStateAction.NotifyError(MPVLib.MpvError.MPV_ERROR_LOADING_FAILED)),
            tracker.onEndFile(
                MPVLib.MpvEndFileReason.MPV_END_FILE_REASON_ERROR,
                MPVLib.MpvError.MPV_ERROR_LOADING_FAILED
            )
        )

        // EOF emits NotifyCompletion exactly once
        tracker.resetForNewMedia()
        tracker.onFileLoaded()
        assertEquals(
            listOf(MpvStateAction.NotifyCompletion),
            tracker.onEndFile(MPVLib.MpvEndFileReason.MPV_END_FILE_REASON_EOF, 0)
        )
        assertTrue(
            tracker.onEndFile(MPVLib.MpvEndFileReason.MPV_END_FILE_REASON_EOF, 0).isEmpty()
        )
        assertFalse(tracker.isPlaying())
    }

    @Test
    fun releasedTrackerIgnoresSubsequentEvents() {
        val tracker = MpvPlaybackStateTracker()
        tracker.onFileLoaded()
        tracker.markReleased()

        assertFalse(tracker.isPlaying())
        assertTrue(tracker.onPlaybackRestart().isEmpty())
        assertTrue(tracker.onPauseChanged(false).isEmpty())
        assertTrue(tracker.onBufferingChanged(true).isEmpty())
        assertTrue(tracker.onEndFile(MPVLib.MpvEndFileReason.MPV_END_FILE_REASON_EOF, 0).isEmpty())
    }
}
