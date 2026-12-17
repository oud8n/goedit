package org.goedit.probe

import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import com.arthenica.ffmpegkit.FFmpegKit
import com.arthenica.ffmpegkit.FFmpegKitConfig
import com.arthenica.ffmpegkit.ReturnCode
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

data class SourceVideo(val size: Resolution, val durationMs: Long, val hasAudio: Boolean)

fun readSource(context: Context, uri: Uri): SourceVideo {
    val extractor = MediaExtractor()
    try {
        extractor.setDataSource(context, uri, null)
        val tracks = (0 until extractor.trackCount).map { extractor.getTrackFormat(it) }
        val audio = tracks.any { it.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true }
        val track = tracks.first { it.getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true }
        val w = track.getInteger(MediaFormat.KEY_WIDTH)
        val h = track.getInteger(MediaFormat.KEY_HEIGHT)
        val rotated = track.containsKey(MediaFormat.KEY_ROTATION) && track.getInteger(MediaFormat.KEY_ROTATION) % 180 != 0
        val duration = track.getLong(MediaFormat.KEY_DURATION) / 1000
        require(duration > 0)
        return SourceVideo(if (rotated) Resolution(h, w) else Resolution(w, h), duration, audio)
    } finally {
        extractor.release()
    }
}

suspend fun render(
    context: Context,
    source: Uri,
    file: File,
    size: Resolution,
    trim: Selection?,
    durationMs: Long,
    progress: (Float) -> Unit
) = withContext(Dispatchers.IO) {
    val input = FFmpegKitConfig.getSafParameterForRead(context, source)
    executeMedia(renderArguments(input, file.absolutePath, size, trim), durationMs, progress)
    verifyVideo(context, file, size, durationMs)
}

fun verifyVideo(context: Context, file: File, size: Resolution, durationMs: Long) {
    val result = readSource(context, Uri.fromFile(file))
    check(result.size == size && result.durationMs >= durationMs - 250) { "Видео записано не полностью" }
}

suspend fun executeMedia(arguments: Array<String>, durationMs: Long, progress: (Float) -> Unit) {
    val finished = CompletableDeferred<Boolean>()
    val session = FFmpegKit.executeWithArgumentsAsync(
        arguments,
        { finished.complete(ReturnCode.isSuccess(it.returnCode)) },
        {},
        { progress((it.time / durationMs).toFloat().coerceIn(0f, 0.99f)) }
    )
    try {
        if (!finished.await()) {
            throw java.io.IOException(session.logsAsString.takeLast(800))
        }
    } finally {
        if (!finished.isCompleted) {
            session.cancel()
            withContext(NonCancellable) { finished.await() }
        }
    }
}

fun Throwable.isOutOfSpace() = generateSequence(this) { it.cause }.any {
    it.message?.contains("ENOSPC") == true || it.message?.contains("No space left", ignoreCase = true) == true
}
