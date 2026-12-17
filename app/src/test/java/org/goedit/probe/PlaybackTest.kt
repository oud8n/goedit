package org.goedit.probe

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackTest {
    @Test
    fun firstFrameAfterTimeoutClearsWarning() {
        val delayed = Playback(waiting = true)
        assertTrue(delayed.status.contains("5 секунд"))
        val rendered = delayed.rendered(7200)
        assertFalse(rendered.waiting)
        assertEquals(7200L, rendered.firstFrameMs)
    }

    @Test
    fun seekDoesNotReplaceFirstFrameTime() {
        val initial = Playback().rendered(350)
        val afterSeek = initial.copy(seeks = 1).rendered(7600)
        assertEquals(350L, afterSeek.firstFrameMs)
        assertEquals(1, afterSeek.seeks)
    }

    @Test
    fun renderedFrameCanStillAppearBlack() {
        val state = Playback(observation = "Чёрный экран").rendered(210)
        assertTrue(state.report().contains("Чёрный экран"))
        assertTrue(state.report().contains("210 мс"))
    }

    @Test
    fun failureAfterFirstFrameKeepsBothFacts() {
        val state = Playback().rendered(120).copy(error = "ERROR_CODE_DECODING_FAILED")
        assertEquals(state.error, state.status)
        assertTrue(state.report().contains("120 мс"))
        assertTrue(state.report().contains("ERROR_CODE_DECODING_FAILED"))
    }
}
