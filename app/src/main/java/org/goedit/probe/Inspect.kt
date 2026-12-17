package org.goedit.probe

import android.content.Context
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.Build

private fun MediaFormat.number(key: String): Number? {
    if (!containsKey(key)) return null
    return runCatching { getInteger(key) }.getOrNull()
        ?: runCatching { getFloat(key) }.getOrNull()
}

private fun MediaFormat.profileName(mime: String): String {
    val profile = number(MediaFormat.KEY_PROFILE)?.toInt() ?: return "не указан"
    if (mime != MediaFormat.MIMETYPE_VIDEO_HEVC) return profile.toString()
    return when (profile) {
        MediaCodecInfo.CodecProfileLevel.HEVCProfileMain -> "Main"
        MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10 -> "Main 10"
        MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10HDR10 -> "Main 10 HDR10"
        MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10HDR10Plus -> "Main 10 HDR10+"
        else -> profile.toString()
    }
}

private fun Boolean.answer() = if (this) "да" else "нет"

private fun MediaCodecInfo.describe(mime: String, format: MediaFormat): String {
    val kind = when {
        Build.VERSION.SDK_INT < 29 -> ""
        isHardwareAccelerated -> " · аппаратный"
        isSoftwareOnly -> " · программный"
        else -> ""
    }
    val support = runCatching {
        val caps = getCapabilitiesForType(mime)
        val video = checkNotNull(caps.videoCapabilities)
        val w = format.getInteger(MediaFormat.KEY_WIDTH)
        val h = format.getInteger(MediaFormat.KEY_HEIGHT)
        val rate = format.number(MediaFormat.KEY_FRAME_RATE)?.toDouble()
        val size = if (rate != null && rate > 0) {
            "Размер и FPS — " + video.areSizeAndRateSupported(w, h, rate).answer()
        } else {
            "Размер — " + video.isSizeSupported(w, h).answer()
        }
        "$size · формат — ${caps.isFormatSupported(format).answer()}"
    }.getOrElse { "Ошибка проверки: ${it.javaClass.simpleName}" }
    return "$name$kind\n$support"
}

fun inspect(context: Context, uri: Uri): String {
    val extractor = MediaExtractor()
    try {
        extractor.setDataSource(context, uri, null)
        val format = (0 until extractor.trackCount)
            .map { extractor.getTrackFormat(it) }
            .firstOrNull { it.getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true }
            ?: return "Видеодорожка не найдена"
        val mime = checkNotNull(format.getString(MediaFormat.KEY_MIME))
        val decoders = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
            .filter { !it.isEncoder && it.supportedTypes.contains(mime) }
        return buildString {
            appendLine("$mime · профиль ${format.profileName(mime)}")
            append("${format.number(MediaFormat.KEY_WIDTH)} × ${format.number(MediaFormat.KEY_HEIGHT)}")
            appendLine(" · ${format.number(MediaFormat.KEY_FRAME_RATE) ?: "?"} кадр/с")
            when (format.number(MediaFormat.KEY_COLOR_TRANSFER)?.toInt()) {
                MediaFormat.COLOR_TRANSFER_HLG -> appendLine("HDR · HLG")
                MediaFormat.COLOR_TRANSFER_ST2084 -> appendLine("HDR · PQ")
                MediaFormat.COLOR_TRANSFER_SDR_VIDEO -> appendLine("SDR")
            }
            appendLine()
            appendLine("Заявленная поддержка")
            if (decoders.isEmpty()) append("Декодеры не найдены")
            append(decoders.joinToString("\n\n") { it.describe(mime, format) })
        }
    } finally {
        extractor.release()
    }
}
