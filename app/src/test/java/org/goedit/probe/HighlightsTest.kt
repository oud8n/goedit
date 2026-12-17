package org.goedit.probe

import java.io.ByteArrayInputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HighlightsTest {
    @Test
    fun readsRmsInQuarterSecondBlocks() {
        val samples = (0 until 1500).flatMap { if (it < 1000) listOf(16384) else listOf(0) }
        val bytes = samples.flatMap { listOf((it and 255).toByte(), (it shr 8).toByte()) }.toByteArray()
        val energy = readEnergy(ByteArrayInputStream(bytes))
        assertEquals(2, energy.size)
        assertEquals(0.5f, energy[0], 0.002f)
        assertEquals(0f, energy[1], 0.001f)
    }

    @Test
    fun choosesLoudEventAwayFromEdges() {
        val energy = List(20) { if (it in 8..9) 1f else 0.05f }
        val selected = highlight(5000, 1000, energy, 0)
        assertTrue(selected.startMs in 1750L..2250L)
        assertEquals(1000L, selected.lengthMs)
    }

    @Test
    fun findsPeakPastTheFirstHundredSeconds() {
        val energy = List(600) { if (it == 480) 1f else 0.02f }
        val selected = highlight(150000, 2000, energy, 0)
        assertTrue(selected.startMs in 118750L..120000L)
    }

    @Test
    fun variantsMoveOnSilentSource() {
        val first = highlight(10000, 2000, emptyList(), 0)
        val second = highlight(10000, 2000, emptyList(), 1)
        assertEquals(4000L, first.startMs)
        assertTrue(first.startMs != second.startMs)
    }
}
