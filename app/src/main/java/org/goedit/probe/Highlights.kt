package org.goedit.probe

import java.io.InputStream
import kotlin.math.abs
import kotlin.math.sqrt

private const val SamplesPerBlock = 1000

fun readEnergy(input: InputStream): List<Float> {
    val result = ArrayList<Float>()
    val buffer = ByteArray(8192)
    var pending = -1
    var count = 0
    var sum = 0.0
    while (true) {
        val read = input.read(buffer)
        if (read <= 0) break
        var index = 0
        while (index < read) {
            val byte = buffer[index++].toInt() and 0xff
            if (pending < 0) {
                pending = byte
                continue
            }
            val sample = (pending or (byte shl 8)).toShort().toInt()
            pending = -1
            sum += sample.toDouble() * sample.toDouble()
            count++
            if (count == SamplesPerBlock) {
                result += sqrt(sum / count).toFloat() / 32768f
                count = 0
                sum = 0.0
            }
        }
    }
    if (count > 0) result += sqrt(sum / count).toFloat() / 32768f
    return result
}

fun highlight(durationMs: Long, targetMs: Long, energy: List<Float>, variant: Int): Selection {
    require(durationMs > 0)
    require(targetMs > 0)
    val length = minOf(durationMs, targetMs)
    val latest = durationMs - length
    if (latest == 0L) return Selection(0, durationMs)
    val clean = energy.map { it.coerceAtLeast(0f) }
    val flat = clean.size < 2 || clean.maxOrNull()!! - clean.minOrNull()!! < 0.002f
    if (flat) {
        val starts = listOf(latest / 2, 0L, latest, latest / 4, latest * 3 / 4).distinct()
        val start = starts[(variant.coerceAtLeast(0)) % starts.size]
        return Selection(start, start + length)
    }

    val candidates = buildList {
        var start = 0L
        while (start <= latest) {
            add(start)
            start += 250L
        }
        add(latest)
    }.distinct()
    val average = clean.average().toFloat()
    val peakIndex = clean.indices.maxByOrNull { clean[it] } ?: 0
    val peakCenter = peakIndex * 250L + 125L
    val scored = candidates.map { start ->
        val end = start + length
        val first = (start / 250L).toInt().coerceIn(0, clean.lastIndex)
        val last = ((end - 1) / 250L).toInt().coerceIn(first, clean.lastIndex)
        val values = clean.subList(first, last + 1)
        val mean = values.average().toFloat()
        val peak = values.maxOrNull() ?: 0f
        val edge = if (start == 0L || start == latest) 0.015f else 0f
        val containsPeak = peakCenter in start..end
        val centerBonus = if (containsPeak) 0.03f else 0f
        start to (mean + (peak - average) * 0.45f + centerBonus - edge)
    }.sortedWith(compareByDescending<Pair<Long, Float>> { it.second }
        .thenBy { abs((it.first + length / 2) - peakCenter) }
        .thenBy { abs(it.first - latest / 2) })
    val index = variant.coerceAtLeast(0) % scored.size
    val start = scored[index].first
    return Selection(start, start + length)
}
