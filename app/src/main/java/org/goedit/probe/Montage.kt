package org.goedit.probe

import android.content.Context
import android.net.Uri
import com.arthenica.ffmpegkit.FFmpegKitConfig
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

data class MontageClip(
    val uri: Uri,
    val video: SourceVideo,
    val range: Selection,
    val energy: List<Float>,
    val pinned: Boolean = false
) {
    fun recut(lengthMs: Long, variant: Int) = if (pinned) this else copy(
        range = highlight(video.durationMs, lengthMs, energy, variant)
    )
}

data class Montage(
    val clips: List<MontageClip>,
    val lengthMs: Long = 4000,
    val variant: Int = 0,
    val music: MusicTrack? = null
) {
    val durationMs get() = clips.sumOf { it.range.lengthMs }
    val size get() = clips.maxBy { minOf(it.video.size.width, it.video.size.height) }.video.size

    fun recut(length: Long = lengthMs, take: Int = variant) = copy(
        clips = clips.map { it.recut(length, take) }, lengthMs = length, variant = take
    )
}

private val options = listOf("-hide_banner", "-loglevel", "error", "-nostdin", "-y", "-xerror")

suspend fun analyzeClip(
    context: Context,
    uri: Uri,
    project: Montage,
    trim: Selection?,
    progress: (Float) -> Unit
): MontageClip = withContext(Dispatchers.IO) {
    val video = readSource(context, uri)
    val energy = if (video.hasAudio && video.durationMs > 2000) {
        val audio = File.createTempFile("energy-", ".pcm", context.cacheDir)
        try {
            val input = FFmpegKitConfig.getSafParameterForRead(context, uri)
            val arguments = options + listOf(
                "-i", input, "-map", "0:a:0", "-ac", "1", "-ar", "4000", "-f", "s16le", audio.path
            )
            executeMedia(arguments.toTypedArray(), video.durationMs, progress)
            audio.inputStream().buffered().use(::readEnergy)
        } finally {
            audio.delete()
        }
    } else emptyList()
    val range = trim ?: highlight(video.durationMs, project.lengthMs, energy, project.variant)
    MontageClip(uri, video, range, energy, trim != null)
}

fun segmentArguments(
    input: String, output: String, size: Resolution, range: Selection, audio: Boolean, preview: Boolean
): Array<String> {
    val (w, h) = size
    val scale = "scale=$w:$h:force_original_aspect_ratio=decrease:force_divisible_by=2:flags=fast_bilinear"
    val video = "setpts=PTS-STARTPTS,fps=30,$scale,pad=$w:$h:(ow-iw)/2:(oh-ih)/2,setsar=1,format=yuv420p,tpad=stop_mode=clone:stop_duration=1"
    return buildList {
        addAll(options)
        addAll(listOf("-ss", "${range.startMs}ms", "-threads", "3", "-i", input))
        if (!audio) addAll(listOf("-f", "lavfi", "-i", "anullsrc=r=48000:cl=stereo"))
        addAll(listOf("-map", "0:v:0", "-map", if (audio) "0:a:0" else "1:a:0"))
        addAll(listOf("-map_metadata", "-1", "-map_chapters", "-1", "-t", "${range.lengthMs}ms"))
        addAll(listOf("-filter_threads", "2", "-vf", video, "-af", "aresample=48000:async=1:first_pts=0,apad"))
        addAll(listOf("-c:v", "libx264", "-threads", "3", "-bf", "0", "-preset", if (preview) "ultrafast" else "veryfast"))
        addAll(listOf("-crf", if (preview) "24" else "18", "-ac", "2", "-c:a", "pcm_s16le", output))
    }.toTypedArray()
}

fun joinArguments(list: String, output: String, music: String?, durationMs: Long) = buildList {
    addAll(options)
    addAll(listOf("-f", "concat", "-i", list))
    if (music != null) {
        addAll(listOf("-stream_loop", "-1", "-i", music))
        val mix = "[0:a]volume=0.32[cam];[1:a:0]aresample=48000,volume=0.68[track];" +
            "[cam][track]amix=inputs=2:duration=first:normalize=0,afade=t=out:st=${(durationMs - 400).coerceAtLeast(0)}ms:d=400ms[out]"
        addAll(listOf("-filter_complex", mix, "-map", "0:v", "-map", "[out]"))
    } else addAll(listOf("-map", "0:v", "-map", "0:a"))
    addAll(listOf("-t", "${durationMs}ms", "-c:v", "copy", "-c:a", "aac", "-b:a", "192k", output))
}.toTypedArray()

suspend fun renderMontage(
    context: Context, project: Montage, file: File, size: Resolution, preview: Boolean,
    progress: (Float) -> Unit
) = withContext(Dispatchers.IO) {
    val folder = Files.createTempDirectory(context.cacheDir.toPath(), "cuts-").toFile()
    try {
        val manifest = File(folder, "cuts.ffconcat")
        var elapsed = 0L
        project.clips.forEachIndexed { index, clip ->
            currentCoroutineContext().ensureActive()
            val input = FFmpegKitConfig.getSafParameterForRead(context, clip.uri)
            val part = File(folder, "$index.mkv")
            val duration = clip.range.lengthMs
            val offset = elapsed
            val arguments = segmentArguments(input, part.path, size, clip.range, clip.video.hasAudio, preview)
            executeMedia(arguments, duration) {
                progress(0.94f * (offset + it * duration) / project.durationMs)
            }
            manifest.appendText("file ${part.name}\nduration ${duration}ms\n")
            elapsed += duration
        }
        val music = project.music?.uri?.let {
            if (it.scheme == "file") requireNotNull(it.path) else FFmpegKitConfig.getSafParameterForRead(context, it)
        }
        executeMedia(joinArguments(manifest.path, file.path, music, elapsed), elapsed) { progress(0.94f + 0.06f * it) }
        verifyVideo(context, file, size, elapsed)
    } finally {
        folder.deleteRecursively()
    }
}
