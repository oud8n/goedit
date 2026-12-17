package org.goedit.probe

import java.util.Locale
import kotlin.math.roundToInt

data class Resolution(val width: Int, val height: Int) {
    init {
        require(width >= 2 && height >= 2)
    }

    val label get() = "$width × $height"

    fun fit(shortEdge: Int): Resolution {
        val scale = minOf(1.0, shortEdge.toDouble() / minOf(width, height))
        fun even(size: Int) = (size * scale / 2).roundToInt().coerceAtLeast(1) * 2
        return Resolution(even(width), even(height))
    }

    val choices get() = listOf(fit(Int.MAX_VALUE), fit(2160), fit(1080), fit(720)).distinct()
}

data class Selection(val startMs: Long, val endMs: Long) {
    init {
        require(startMs >= 0 && endMs > startMs)
    }

    val lengthMs get() = endMs - startMs
}

fun timeLabel(ms: Long): String = String.format(
    Locale.ROOT, "%02d:%02d.%d", ms / 60000, ms / 1000 % 60, ms / 100 % 10
)

fun renderArguments(input: String, output: String, size: Resolution, trim: Selection?): Array<String> {
    val proxy = trim == null
    val scale = "scale=${size.width}:${size.height}:flags=fast_bilinear,setsar=1,format=yuv420p"
    return buildList {
        addAll(listOf("-hide_banner", "-loglevel", "error", "-nostdin", "-y", "-xerror"))
        if (trim != null) addAll(listOf("-ss", "${trim.startMs}ms"))
        addAll(listOf("-threads", "3", "-i", input))
        if (trim != null) addAll(listOf("-t", "${trim.lengthMs}ms"))
        addAll(listOf("-map", "0:v:0", "-map", "0:a:0?", "-map_metadata", "-1", "-map_chapters", "-1"))
        addAll(listOf("-vf", if (proxy) "fps=30,$scale" else scale))
        addAll(listOf("-c:v", "libx264", "-threads", "3", "-preset", if (proxy) "ultrafast" else "veryfast"))
        addAll(listOf("-crf", if (proxy) "24" else "18", "-c:a", "aac", "-b:a", "192k", output))
    }.toTypedArray()
}

fun Selection.adjust(start: Long, end: Long, duration: Long): Selection {
    val minimum = minOf(250L, duration)
    return if (start != startMs) {
        Selection(start.coerceIn(0, endMs - minimum), endMs)
    } else {
        Selection(startMs, end.coerceIn(startMs + minimum, duration))
    }
}
