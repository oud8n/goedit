package org.goedit.probe

import org.junit.Assert.*
import org.junit.Test

class MontageTest {
    @Test
    fun cutsUseTheSameRangeAndAspectInPreviewAndExport() {
        val range = Selection(1250, 3250)
        val original = Resolution(3840, 2160)
        for (preview in listOf(true, false)) {
            val size = if (preview) original.fit(1080) else original
            val args = segmentArguments("clip", "segment.mkv", size, range, audio = true, preview)
            assertEquals("1250ms", args[args.indexOf("-ss") + 1])
            assertEquals("2000ms", args[args.indexOf("-t") + 1])
            val filter = args[args.indexOf("-vf") + 1]
            assertTrue(filter.contains("fps=30"))
            assertTrue(filter.contains("scale=${size.width}:${size.height}:force_original_aspect_ratio=decrease"))
            assertTrue(filter.contains("pad=${size.width}:${size.height}"))
            assertTrue(args.contains("0:a:0"))
        }
    }

    @Test
    fun silentVideoGetsAnAudioTrackOfTheSameLength() {
        val args = segmentArguments("clip", "part", Resolution(640, 360), Selection(0, 1320), false, true)
        assertTrue(args.contains("anullsrc=r=48000:cl=stereo"))
        assertTrue(args.contains("1:a:0"))
        assertTrue(args.contains("1320ms"))
    }

    @Test
    fun soundtrackLoopsButCannotExtendVideo() {
        val plain = joinArguments("list", "final", null, 7200)
        assertFalse(plain.contains("-stream_loop"))
        assertTrue(plain.contains("0:a"))
        val mixed = joinArguments("list", "final", "music with spaces.mp3", 7200)
        assertTrue(mixed.contains("music with spaces.mp3"))
        assertEquals("-1", mixed[mixed.indexOf("-stream_loop") + 1])
        assertTrue(mixed.any { it.contains("amix=inputs=2:duration=first") })
        assertEquals("7200ms", mixed[mixed.indexOf("-t") + 1])
        assertEquals("copy", mixed[mixed.indexOf("-c:v") + 1])
    }
}
