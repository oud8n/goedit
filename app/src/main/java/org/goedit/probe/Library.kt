package org.goedit.probe

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

class Library(private val context: Context) {
    private val prefs = context.getSharedPreferences("library", Context.MODE_PRIVATE)
    private val resolver = context.contentResolver
    private val read = Intent.FLAG_GRANT_READ_URI_PERMISSION
    private val decoding = Semaphore(1)
    private val cache = mutableMapOf<Uri, Clip>()

    var grid by mutableStateOf(prefs.getBoolean("grid", false))
        private set

    fun changeLayout(tiles: Boolean) {
        grid = tiles
        prefs.edit { putBoolean("grid", tiles) }
    }

    fun cached(uri: Uri) = cache[uri]

    var videos by mutableStateOf(
        prefs.getString("recent", "").orEmpty().lineSequence()
            .filter { it.isNotBlank() }.map(Uri::parse).toList()
    )
        private set

    var autoplay by mutableStateOf(prefs.getBoolean("autoplay", true))
        private set

    fun toggleAutoplay() {
        autoplay = !autoplay
        prefs.edit { putBoolean("autoplay", autoplay) }
    }

    fun remember(uri: Uri) {
        try {
            resolver.takePersistableUriPermission(uri, read)
        } catch (_: SecurityException) {
            return
        }
        save((listOf(uri) + videos).distinct().take(12))
    }

    fun forget(uri: Uri) = save(videos - uri)

    private fun save(items: List<Uri>) {
        val removed = videos - items.toSet()
        videos = items
        prefs.edit { putString("recent", items.joinToString("\n")) }
        removed.forEach {
            cache.remove(it)
            runCatching { resolver.releasePersistableUriPermission(it, read) }
        }
    }

    suspend fun load(uri: Uri): Clip {
        cache[uri]?.let { return it }
        val clip = readClip(uri)
        if (uri in videos) cache[uri] = clip
        return clip
    }

    private suspend fun readClip(uri: Uri): Clip = withContext(Dispatchers.IO) {
        decoding.withPermit {
            val name = runCatching {
                resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                    if (it.moveToFirst()) it.getString(0) else null
                }
            }.getOrNull() ?: "Видео"
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(context, uri)
                fun meta(key: Int) = retriever.extractMetadata(key)?.toIntOrNull() ?: 0
                val width = meta(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                val height = meta(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                val duration = meta(MediaMetadataRetriever.METADATA_KEY_DURATION)
                val frame = runCatching {
                    if (Build.VERSION.SDK_INT >= 27) {
                        retriever.getScaledFrameAtTime(
                            0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 480, 320
                        )
                    } else if (width in 1..1920 && height in 1..1920) {
                        retriever.getFrameAtTime(0)?.let {
                            val scale = minOf(480f / it.width, 320f / it.height, 1f)
                            Bitmap.createScaledBitmap(it, (it.width * scale).toInt(), (it.height * scale).toInt(), true)
                        }
                    } else null
                }.getOrNull()
                Clip(name, width, height, duration, frame)
            } catch (_: Exception) {
                Clip(name, 0, 0, 0, null)
            } finally {
                retriever.release()
            }
        }
    }
}

data class Clip(val name: String, val width: Int, val height: Int, val durationMs: Int, val frame: Bitmap?) {
    val duration get() = String.format(Locale.ROOT, "%02d:%02d", durationMs / 60000, durationMs / 1000 % 60)
    val size get() = if (width > 0 && height > 0) "$width × $height" else "Нет данных"
}
