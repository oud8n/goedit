package org.goedit.probe

data class Playback(
    val decoder: String? = null,
    val firstFrameMs: Long? = null,
    val waiting: Boolean = false,
    val dropped: Int = 0,
    val seeks: Int = 0,
    val error: String? = null,
    val observation: String? = null
) {
    val status: String
        get() = when {
            error != null -> error
            firstFrameMs != null -> "Первый кадр за $firstFrameMs мс"
            waiting -> "За 5 секунд плеер не сообщил о выводе кадра"
            else -> "Ожидаем первый кадр…"
        }

    fun rendered(elapsedMs: Long) =
        if (firstFrameMs == null) copy(firstFrameMs = elapsedMs, waiting = false) else this

    fun report() = buildString {
        appendLine("Декодер — ${decoder ?: "нет данных"}")
        appendLine(status)
        if (error != null && firstFrameMs != null) appendLine("Первый кадр за $firstFrameMs мс")
        appendLine("Перемоток — $seeks · пропущено кадров по событиям плеера — $dropped")
        append("На экране — ${observation ?: "не отмечено"}")
    }
}
