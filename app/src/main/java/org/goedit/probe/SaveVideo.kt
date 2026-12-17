package org.goedit.probe

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.annotation.RequiresApi
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

suspend fun saveBoth(context: Context, output: File): String = withContext(Dispatchers.IO) {
    val name = "GoEdit_" + SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.ROOT).format(Date()) + ".mp4"
    if (Build.VERSION.SDK_INT >= 29) publish(context, output, name) else publishLegacy(context, output, name)
    name
}

@RequiresApi(29)
private fun publish(context: Context, file: File, name: String) {
    val resolver = context.contentResolver
    val destinations = listOf(
        MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY) to Environment.DIRECTORY_MOVIES,
        MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY) to Environment.DIRECTORY_DOWNLOADS
    )
    val visible = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
    writeCopies(
        destinations,
        create = { (collection, directory) ->
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
                put(MediaStore.MediaColumns.RELATIVE_PATH, "$directory/GoEdit")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            checkNotNull(resolver.insert(collection, values))
        },
        write = { uri -> copyFile(file, checkNotNull(resolver.openOutputStream(uri))) },
        publish = { uris -> uris.forEach { check(resolver.update(it, visible, null, null) == 1) } },
        remove = { uri -> resolver.delete(uri, null, null) }
    )
}

@Suppress("DEPRECATION")
private fun publishLegacy(context: Context, file: File, name: String) {
    writeCopies(
        listOf(Environment.DIRECTORY_MOVIES, Environment.DIRECTORY_DOWNLOADS),
        create = { root ->
            val dir = File(Environment.getExternalStoragePublicDirectory(root), "GoEdit")
            check(dir.isDirectory || dir.mkdirs())
            File(dir, name).also { check(it.createNewFile()) }
        },
        write = { copyFile(file, it.outputStream()) },
        publish = { files ->
            MediaScannerConnection.scanFile(context, arrayOf(files.first().absolutePath), arrayOf("video/mp4"), null)
        },
        remove = { it.delete() }
    )
}

private fun copyFile(source: File, output: java.io.OutputStream) {
    output.use { out ->
        source.inputStream().use { input -> check(input.copyTo(out, 256 * 1024) == source.length()) }
    }
}

internal fun <D, T> writeCopies(
    destinations: List<D>,
    create: (D) -> T,
    write: (T) -> Unit,
    publish: (List<T>) -> Unit,
    remove: (T) -> Unit
) {
    val created = mutableListOf<T>()
    try {
        for (destination in destinations) {
            val target = create(destination)
            created.add(target)
            write(target)
        }
        publish(created)
    } catch (e: Exception) {
        created.forEach { runCatching { remove(it) }.exceptionOrNull()?.let(e::addSuppressed) }
        throw e
    }
}
