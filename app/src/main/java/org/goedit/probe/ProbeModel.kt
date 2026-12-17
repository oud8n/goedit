package org.goedit.probe

import android.app.Application
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.effect.Presentation
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class ProbeModel(private val app: Application) : AndroidViewModel(app) {
    val library = Library(app)
    var atHome by mutableStateOf(true)
        private set

    fun home() {
        inspection?.cancel()
        cancelExport()
        releasePlayer()
        atHome = true
    }

    private val output = File(app.cacheDir, "probe.mp4")
    private var inspection: Job? = null
    private var timeout: Job? = null
    private var transformer: Transformer? = null
    private var source: Uri? = null
    private var info by mutableStateOf("")
    private var original by mutableStateOf(Playback())
    private var proxy by mutableStateOf<Playback?>(null)
    private var preview by mutableStateOf<Playback?>(null)

    var player by mutableStateOf<ExoPlayer?>(null)
        private set
    enum class Mode(val title: String) {
        ORIGINAL("Оригинал"), PROXY("Копия для просмотра"), EXPORT("Результат экспорта")
    }

    var mode by mutableStateOf(Mode.ORIGINAL)
        private set
    var exporting by mutableStateOf(false)
        private set
    var exportStatus by mutableStateOf("")
        private set

    val current get() = when (mode) {
        Mode.ORIGINAL -> original
        Mode.PROXY -> checkNotNull(proxy)
        Mode.EXPORT -> checkNotNull(preview)
    }
    val hasPreview get() = preview != null

    val report get() = buildString {
        appendLine("GoEdit Probe · ${Build.MANUFACTURER} ${Build.MODEL}")
        appendLine("Android ${Build.VERSION.RELEASE} · API ${Build.VERSION.SDK_INT}")
        appendLine()
        appendLine(info)
        appendLine()
        appendLine("Оригинал")
        appendLine(original.report())
        proxy?.let {
            appendLine()
            appendLine(Mode.PROXY.title)
            appendLine(it.report())
        }
        if (exportStatus.isNotEmpty()) {
            appendLine()
            appendLine(exportStatus)
        }
        preview?.let { appendLine(it.report()) }
    }.trimEnd()

    fun open(uri: Uri) {
        cancelExport()
        releasePlayer()
        output.delete()
        source = uri
        proxy = null
        library.remember(uri)
        atHome = false
        preview = null
        exportStatus = ""
        info = "Читаем параметры видео…"
        inspection?.cancel()
        inspection = viewModelScope.launch {
            info = withContext(Dispatchers.IO) {
                try {
                    inspect(app, uri)
                } catch (e: Exception) {
                    "Не удалось прочитать параметры — ${e.javaClass.simpleName}"
                }
            }
        }
        original = Playback()
        playOriginal()
    }

    private fun update(value: Playback) {
        when (mode) {
            Mode.ORIGINAL -> original = value
            Mode.PROXY -> proxy = value
            Mode.EXPORT -> preview = value
        }
    }

    fun observe(value: String) = update(current.copy(observation = value))

    fun playOriginal() = play(Mode.ORIGINAL, checkNotNull(source), original)

    fun playExport() = play(Mode.EXPORT, Uri.fromFile(output), preview)

    fun playProxy(uri: Uri) = play(Mode.PROXY, uri, null)

    private fun play(target: Mode, uri: Uri, previous: Playback?) {
        releasePlayer()
        mode = target
        update(Playback(observation = previous?.observation, seeks = previous?.seeks ?: 0))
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
                if (player !== instance) return
                timeout?.cancel()
                update(current.copy(error = "${error.errorCodeName} · ${error.cause?.javaClass?.simpleName.orEmpty()}"))
            }
        })
        timeout = viewModelScope.launch {
            delay(5000)
            update(current.copy(waiting = true))
        }
        instance.setMediaItem(MediaItem.fromUri(uri))
        instance.prepare()
        if (target == Mode.EXPORT || library.autoplay) instance.play()
    }

    fun export() {
        val uri = source ?: return
        if (exporting) return
        releasePlayer()
        mode = Mode.ORIGINAL
        preview = null
        output.delete()
        exporting = true
        exportStatus = "Экспортируем начало ролика в H.264…"
        val clip = MediaItem.ClippingConfiguration.Builder().setEndPositionMs(5000).build()
        val item = MediaItem.Builder().setUri(uri).setClippingConfiguration(clip).build()
        val edited = EditedMediaItem.Builder(item)
            .setEffects(Effects(emptyList(), listOf(Presentation.createForHeight(1080))))
            .build()
        val listener = object : Transformer.Listener {
            override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                transformer = null
                exporting = false
                exportStatus = "Экспорт H.264 · ${exportResult.width} × ${exportResult.height} · " +
                    "${exportResult.videoFrameCount} кадров · ${exportResult.videoEncoderName ?: "без перекодирования"}"
                playExport()
            }

            override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                failed("Ошибка экспорта — ${exportException.errorCodeName}")
            }
        }
        try {
            val job = Transformer.Builder(app)
                .setVideoMimeType(MimeTypes.VIDEO_H264)
                .addListener(listener)
                .build()
            transformer = job
            job.start(edited, output.absolutePath)
        } catch (e: RuntimeException) {
            failed("Ошибка запуска экспорта — ${e.javaClass.simpleName}")
        }
    }

    fun cancelExport() {
        transformer?.cancel()
        if (exporting) failed("Экспорт отменён")
    }

    private fun failed(message: String) {
        transformer = null
        exporting = false
        exportStatus = message
        output.delete()
    }

    private fun releasePlayer() {
        timeout?.cancel()
        val previous = player
        player = null
        previous?.release()
    }

    override fun onCleared() {
        transformer?.cancel()
        releasePlayer()
        output.delete()
    }
}
