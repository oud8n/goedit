package org.goedit.probe

import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject

data class OnlineTrack(
    val id: String,
    val title: String,
    val creator: String,
    val url: String,
    val page: String,
    val durationMs: Long
)

class MusicRateLimitException : IOException("Music service rate limit exceeded")

private const val SearchLimit = 1024 * 1024
private const val Mp3Limit = 24L * 1024L * 1024L
private const val TimeoutMs = 10000

suspend fun searchMusic(query: String): List<OnlineTrack> = withContext(Dispatchers.IO) {
    if (query.isBlank()) return@withContext emptyList()
    val encoded = URLEncoder.encode(query.trim(), StandardCharsets.UTF_8.name())
    val endpoint = "https://api.openverse.org/v1/audio/?q=$encoded&tags=music&license=cc0&source=freesound&length=medium,long&page_size=15"
    val response = request(endpoint, SearchLimit)
    val results = JSONObject(response).optJSONArray("results") ?: return@withContext emptyList()
    buildList {
        for (index in 0 until minOf(results.length(), 15)) {
            val item = results.optJSONObject(index) ?: continue
            val id = item.optString("id")
            val title = item.optString("title").trim()
            val creator = item.optString("creator").trim()
            val url = item.optString("url")
            val page = item.optString("foreign_landing_url")
            val license = item.optString("license").lowercase()
            if (!validId(id) || title.isEmpty() || license != "cc0") continue
            if (!validDownloadUrl(url) || !validPageUrl(page)) continue
            add(OnlineTrack(id, title, creator, url, page, item.optLong("duration", 0L).coerceAtLeast(0L)))
        }
    }
}

suspend fun downloadMusic(context: Context, track: OnlineTrack): MusicTrack = withContext(Dispatchers.IO) {
    require(validId(track.id))
    require(validDownloadUrl(track.url))
    val directory = File(context.filesDir, "music")
    if (!directory.exists() && !directory.mkdirs()) throw IOException("Unable to create music directory")
    val destination = File(directory, "${track.id}.mp3")
    if (destination.isFile && destination.length() <= Mp3Limit && validMp3(destination)) {
        return@withContext MusicTrack(Uri.fromFile(destination), displayName(track))
    }
    val temporary = File(directory, ".${track.id}.mp3.tmp")
    try {
        val connection = open(track.url)
        try {
            if (connection.responseCode == 429) throw MusicRateLimitException()
            if (connection.responseCode !in 200..299) throw IOException("Music download failed: ${connection.responseCode}")
            val declared = connection.contentLengthLong
            if (declared > Mp3Limit) throw IOException("Music file is too large")
            connection.inputStream.use { input ->
                temporary.outputStream().use { output ->
                    val buffer = ByteArray(32 * 1024)
                    var total = 0L
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = input.read(buffer)
                        if (read < 0) break
                        total += read
                        if (total > Mp3Limit) throw IOException("Music file is too large")
                        output.write(buffer, 0, read)
                    }
                }
            }
        } finally {
            connection.disconnect()
        }
        if (!validMp3(temporary)) throw IOException("Downloaded file is not an MP3 audio track")
        runCatching {
            Files.move(temporary.toPath(), destination.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        }.recoverCatching {
            Files.move(temporary.toPath(), destination.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }.getOrElse { throw IOException("Unable to store music file", it) }
        MusicTrack(Uri.fromFile(destination), displayName(track))
    } finally {
        if (temporary.exists()) temporary.delete()
    }
}

private fun displayName(track: OnlineTrack): String =
    if (track.creator.isBlank()) track.title else "${track.title} — ${track.creator}"

private fun validId(id: String): Boolean =
    id.matches(Regex("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[1-5][0-9a-fA-F]{3}-[89abAB][0-9a-fA-F]{3}-[0-9a-fA-F]{12}"))

private fun validDownloadUrl(value: String): Boolean = runCatching {
    val uri = Uri.parse(value)
    val path = uri.path ?: return@runCatching false
    uri.scheme == "https" && uri.host == "cdn.freesound.org" && path.startsWith("/previews/") && path.endsWith(".mp3") && uri.query == null && uri.fragment == null
}.getOrDefault(false)

private fun validPageUrl(value: String): Boolean = runCatching {
    val uri = Uri.parse(value)
    uri.scheme == "https" && (uri.host == "freesound.org" || uri.host == "www.freesound.org") && uri.query == null && uri.fragment == null
}.getOrDefault(false)

private fun open(value: String): HttpURLConnection {
    val connection = URL(value).openConnection() as HttpURLConnection
    connection.instanceFollowRedirects = false
    connection.connectTimeout = TimeoutMs
    connection.readTimeout = TimeoutMs
    connection.setRequestProperty("User-Agent", "goedit/1.0")
    return connection
}

private fun request(value: String, limit: Int): String {
    val connection = open(value)
    return try {
        when (connection.responseCode) {
            429 -> throw MusicRateLimitException()
            in 200..299 -> connection.inputStream.use { input ->
                val output = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                var total = 0
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    total += read
                    if (total > limit) throw IOException("Music response is too large")
                    output.write(buffer, 0, read)
                }
                String(output.toByteArray(), StandardCharsets.UTF_8)
            }
            else -> throw IOException("Music request failed: ${connection.responseCode}")
        }
    } finally {
        connection.disconnect()
    }
}

private fun validMp3(file: File): Boolean {
    if (!file.isFile || file.length() == 0L || file.length() > Mp3Limit) return false
    val extractor = MediaExtractor()
    return try {
        extractor.setDataSource(file.absolutePath)
        (0 until extractor.trackCount).any { index ->
            val format = extractor.getTrackFormat(index)
            format.getString(MediaFormat.KEY_MIME) == "audio/mpeg"
        }
    } catch (_: RuntimeException) {
        false
    } finally {
        extractor.release()
    }
}
