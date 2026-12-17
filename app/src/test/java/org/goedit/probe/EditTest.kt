package org.goedit.probe

import org.junit.Assert.*
import org.junit.Test

class EditTest {
    @Test
    fun qualityChoicesUseOriginalDimensions() {
        val camera = Resolution(3840, 2160)
        assertEquals(listOf(camera, Resolution(1920, 1080), Resolution(1280, 720)), camera.choices)
        assertEquals(Resolution(1080, 1920), Resolution(2160, 3840).fit(1080))
        assertEquals(Resolution(1440, 1080), Resolution(4000, 3000).fit(1080))
        assertEquals(listOf(Resolution(848, 480)), Resolution(848, 480).choices)
    }

    @Test
    fun trimKeepsOriginalClockAndPreventsEmptyRange() {
        val selected = Selection(0, 8000).adjust(2000, 8000, 8000).adjust(2000, 6000, 8000)
        assertEquals(4000L, selected.lengthMs)
        assertEquals(250L, selected.adjust(6000, 6000, 8000).lengthMs)
        assertEquals(250L, selected.adjust(2000, 2000, 8000).lengthMs)
        assertEquals(100L, Selection(0, 100).adjust(100, 100, 100).lengthMs)
        assertEquals("01:02.3", timeLabel(62340))
    }

    @Test
    fun proxyUsesSoftwareEncodingForWholeSource() {
        val args = renderArguments("source", "cache", Resolution(1920, 1080), null)
        assertFalse(args.contains("-ss"))
        assertFalse(args.contains("-t"))
        assertTrue(args.contains("libx264"))
        assertTrue(args.any { it.contains("fps=30,scale=1920:1080") })
        assertTrue(args.contains("0:a:0?"))
    }

    @Test
    fun renderUsesSelectedIntervalAndOriginalFrameRate() {
        val args = renderArguments("source with spaces", "out", Resolution(3840, 2160), Selection(2000, 6000))
        assertEquals("2000ms", args[args.indexOf("-ss") + 1])
        assertEquals("source with spaces", args[args.indexOf("-i") + 1])
        assertEquals("4000ms", args[args.indexOf("-t") + 1])
        assertTrue(args.any { it.contains("scale=3840:2160") })
        assertFalse(args.any { it.contains("fps=") })
    }
}
