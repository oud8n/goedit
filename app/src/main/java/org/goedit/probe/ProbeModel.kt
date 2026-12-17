package org.goedit.probe

import android.app.Application
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class ProbeModel(private val app: Application) : AndroidViewModel(app) {
    val library = Library(app)
    var atHome by mutableStateOf(true)
        private set

    enum class Task { OPEN, PROXY, ANALYZE, MONTAGE, EXPORT, SAVE }

    private var work: Job? = null
    private var timeout: Job? = null
    private var fragment: Job? = null
    private var proxyFile: File? = null
    private lateinit var source: Uri
    var montage by mutableStateOf<Montage?>(null)
        private set
    private var pendingVideos = emptyList<Uri>()
    private var info by mutableStateOf("")
    private var original by mutableStateOf(Playback())
    private var proxy by mutableStateOf<Playback?>(null)
    private var resumeMs = 0L
    var foreground = false
    var quality by mutableIntStateOf(0)
        private set

    fun selectQuality(index: Int) {
        quality = index
        saved = null
    }

    fun acknowledgeSave() {
        saved = null
    }


    var player by mutableStateOf<ExoPlayer?>(null)
        private set
    var video by mutableStateOf<SourceVideo?>(null)
        private set
    var selection by mutableStateOf<Selection?>(null)
        private set
    var task by mutableStateOf<Task?>(null)
        private set
    var progress by mutableStateOf(0f)
        private set
    var problem by mutableStateOf<String?>(null)
        private set
    var saved by mutableStateOf<String?>(null)
        private set

    val current get() = proxy ?: original
    val isProxy get() = proxy != null
    val report get() = buildString {
        appendLine("GoEdit · ${Build.MANUFACTURER} ${Build.MODEL}")
        appendLine("Android ${Build.VERSION.RELEASE} · API ${Build.VERSION.SDK_INT}")
        appendLine(info)
        appendLine("\nОригинал")
        appendLine(original.report())
        proxy?.let {
            appendLine("\nКопия для монтажа")
            appendLine(it.report())
        }
        problem?.let { appendLine(it) }
        saved?.let { appendLine(it) }
    }.trimEnd()

    fun home() {
        if (task == Task.SAVE) return
        work?.cancel()
        work = null
        task = null
        releasePlayer()
        proxyFile?.delete()
        proxyFile = null
        montage = null
        pendingVideos = emptyList()
        video = null
        selection = null
        atHome = true
    }

    fun open(uri: Uri) {
        source = uri
        library.remember(uri)
        atHome = false
        video = null
        selection = null
        quality = 0
        original = Playback()
        proxy = null
        resumeMs = 0L
        info = ""
        runTask(Task.OPEN) {
            val metadata = withContext(Dispatchers.IO) { readSource(app, uri) }
            video = metadata
            selection = Selection(0, metadata.durationMs)
            info = withContext(Dispatchers.IO) {
                runCatching { inspect(app, uri) }.getOrDefault(metadata.size.label)
            }
            play(uri)
        }
    }

    fun videosPicked(picked: List<Uri>) {
        if (picked.isEmpty() || task != null) return
        val unique = picked.distinct()
        if (atHome && unique.size == 1) return open(unique.single())
        val previous = montage ?: Montage(emptyList())
        val single = !atHome && montage == null && video != null
        val existing = previous.clips.map { it.uri } + if (single) listOf(source) else emptyList()
        val added = unique - existing.toSet()
        if (added.isEmpty()) {
            problem = "Эти видео уже в монтаже"
            return
        }
        val inputs = if (single) listOf(source) + added else added
        val trim = selection?.takeIf { single && it.lengthMs != video?.durationMs }
        if (atHome || video == null) {
            pendingVideos = inputs
            original = Playback()
            proxy = null
            info = ""
            atHome = false
            quality = 0
        }
        player?.pause()
        runTask(Task.ANALYZE) {
            val clips = inputs.mapIndexed { index, uri ->
                val progressForClip = reportProgress()
                analyzeClip(app, uri, previous, if (index == 0) trim else null) {
                    progressForClip((index + it) / inputs.size)
                }
            }
            preview(previous.copy(clips = previous.clips + clips))
            added.asReversed().takeLast(12).forEach(library::remember)
        }
    }

    fun remix(project: Montage) {
        if (task != null || project == montage) return
        player?.pause()
        runTask(Task.MONTAGE) { preview(project) }
    }

    private suspend fun preview(project: Montage) {
        task = Task.MONTAGE
        progress = 0f
        val file = File.createTempFile("montage-", ".mp4", app.cacheDir)
        try {
            renderMontage(app, project, file, project.size.fit(1080), true, reportProgress())
            releasePlayer()
            proxyFile?.delete()
            proxyFile = file
            if (video?.size != project.size) quality = 0
            video = SourceVideo(project.size, project.durationMs, true)
            selection = Selection(0, project.durationMs)
            pendingVideos = emptyList()
            montage = project
            resumeMs = 0L
            proxy = Playback()
            original = Playback()
            info = "Автомонтаж · ${project.clips.size} видео · ${timeLabel(project.durationMs)} · 30 кадр/с"
            play(Uri.fromFile(file))
        } finally {
            if (proxyFile != file) file.delete()
        }
    }

    fun retry() {
        val project = montage
        when {
            pendingVideos.isNotEmpty() -> videosPicked(pendingVideos)
            project != null -> runTask(Task.MONTAGE) { preview(project) }
            video == null -> open(source)
            else -> prepareProxy()
        }
    }

    private fun update(value: Playback) {
        if (isProxy) proxy = value else original = value
    }

    fun observe(value: String) = update(current.copy(observation = value))

    private fun runTask(kind: Task, action: suspend () -> Unit) {
        if (task != null) return
        task = kind
        progress = 0f
        problem = null
        saved = null
        work = viewModelScope.launch(start = CoroutineStart.LAZY) {
            try {
                action()
            } catch (e: CancellationException) {
                if (work == coroutineContext[Job]) problem = "Операция отменена"
                throw e
            } catch (e: Exception) {
                if (work != coroutineContext[Job]) return@launch
                problem = when {
                    task == Task.OPEN -> "Не удалось открыть видео. Проверьте доступ к файлу."
                    e.isOutOfSpace() -> "Недостаточно места. Освободите память и повторите попытку."
                    task == Task.ANALYZE -> "Не удалось прочитать один из клипов. Проверьте доступ к файлам."
                    task == Task.MONTAGE -> "Не удалось собрать видео. Проверьте исходные файлы и музыку."
                    task == Task.SAVE -> "Не удалось сохранить обе копии. Проверьте место и доступ к хранилищу."
                    else -> "Не удалось обработать видео. Проверьте файл и свободное место."
                }
                android.util.Log.e("GoEdit", "Ошибка обработки $kind · ${e.javaClass.simpleName}")
            } finally {
                if (work == coroutineContext[Job]) task = null
            }
        }
        work?.start()
    }

    private suspend fun transcode(file: File, size: Resolution, trim: Selection?) {
        val duration = trim?.lengthMs ?: checkNotNull(video).durationMs
        render(app, source, file, size, trim, duration, reportProgress())
    }

    private suspend fun reportProgress(): (Float) -> Unit {
        val owner = currentCoroutineContext()[Job]
        val kind = task
        return { value ->
            viewModelScope.launch {
                if (owner == work && task == kind && value > progress) progress = value
            }
        }
    }

    fun prepareProxy() {
        val metadata = video ?: return
        if (task != null) return
        resumeMs = player?.currentPosition?.coerceAtLeast(0) ?: resumeMs
        releasePlayer()
        proxyFile?.delete()
        proxyFile = null
        runTask(Task.PROXY) {
            val file = File.createTempFile("proxy-", ".mp4", app.cacheDir)
            try {
                transcode(file, metadata.size.fit(1080), null)
                proxyFile = file
                proxy = Playback()
                play(Uri.fromFile(file))
            } finally {
                if (proxyFile != file) file.delete()
            }
        }
    }

    private fun playbackFailure(instance: ExoPlayer, message: String, recover: Boolean) {
        if (player !== instance) return
        timeout?.cancel()
        update(current.copy(error = message))
        viewModelScope.launch {
            yield()
            if (player !== instance) return@launch
            if (recover && !isProxy && task == null) prepareProxy()
            else problem = current.failureTitle
        }
    }

    private fun play(uri: Uri) {
        releasePlayer()
        val start = SystemClock.elapsedRealtime()
        val renderers = DefaultRenderersFactory(app).setEnableDecoderFallback(true)
        val instance = ExoPlayer.Builder(app, renderers).build()
        player = instance
        instance.addAnalyticsListener(object : AnalyticsListener {
            override fun onVideoDecoderInitialized(
                eventTime: EventTime,
                decoderName: String,
                initializedTimestampMs: Long,
                initializationDurationMs: Long
            ) {
                if (player === instance) update(current.copy(decoder = decoderName))
            }

            override fun onDroppedVideoFrames(eventTime: EventTime, droppedFrames: Int, elapsedMs: Long) {
                if (player === instance) update(current.copy(dropped = current.dropped + droppedFrames))
            }
        })
        instance.addListener(object : Player.Listener {
            override fun onRenderedFirstFrame() {
                if (player !== instance) return
                timeout?.cancel()
                update(current.rendered(SystemClock.elapsedRealtime() - start))
            }

            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                reason: Int
            ) {
                if (player === instance && reason == Player.DISCONTINUITY_REASON_SEEK) {
                    update(current.copy(seeks = current.seeks + 1))
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                val code = error.errorCodeName
                playbackFailure(instance, "$code · ${error.cause?.javaClass?.simpleName.orEmpty()}",
                    code.startsWith("ERROR_CODE_DECOD") || code.startsWith("ERROR_CODE_VIDEO_FRAME") ||
                        code == "ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED")
            }

            override fun onTracksChanged(tracks: Tracks) {
                if (tracks.containsType(C.TRACK_TYPE_VIDEO) && !tracks.isTypeSupported(C.TRACK_TYPE_VIDEO)) {
                    playbackFailure(instance, "ERROR_CODE_DECODING_FORMAT_UNSUPPORTED", true)
                }
            }
        })
        timeout = viewModelScope.launch {
            delay(5000)
            if (player === instance && current.firstFrameMs == null) {
                update(current.copy(waiting = true))
                if (instance.isPlaying) playbackFailure(instance, "Нет первого кадра", true)
            }
        }
        instance.setMediaItem(MediaItem.fromUri(uri), resumeMs)
        instance.prepare()
        if (library.autoplay && foreground) instance.play()
    }

    fun trim(range: Selection) {
        val duration = video?.durationMs ?: return
        if (range.endMs > duration || task != null) return
        fragment?.cancel()
        player?.pause()
        val target = if (range.startMs != selection?.startMs) range.startMs else (range.endMs - 1).coerceAtLeast(0)
        selection = range
        saved = null
        fragment = viewModelScope.launch {
            delay(65)
            player?.seekTo(target)
        }
    }

    fun previewSelection() {
        val range = selection ?: return
        val instance = player ?: return
        fragment?.cancel()
        instance.seekTo(range.startMs)
        instance.play()
        fragment = viewModelScope.launch {
            while (instance.playWhenReady && instance.playbackState != Player.STATE_ENDED) {
                if (instance.currentPosition >= range.endMs) {
                    instance.pause()
                    break
                }
                delay(30)
            }
        }
    }

    fun export(size: Resolution) {
        val range = selection ?: return
        if (task != null) return
        fragment?.cancel()
        player?.pause()
        runTask(Task.EXPORT) {
            val file = File.createTempFile("export-", ".mp4", app.cacheDir)
            try {
                val project = montage
                if (project == null) transcode(file, size, range)
                else renderMontage(app, project, file, size, false, reportProgress())
                task = Task.SAVE
                saved = saveBoth(app, file)
            } finally {
                file.delete()
            }
        }
    }

    fun cancel() {
        if (task != Task.SAVE) work?.cancel()
    }

    private fun releasePlayer() {
        timeout?.cancel()
        fragment?.cancel()
        val previous = player
        player = null
        previous?.release()
    }

    override fun onCleared() {
        releasePlayer()
        proxyFile?.delete()
    }
}
