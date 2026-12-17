package org.goedit.probe

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.edit
import java.nio.charset.StandardCharsets

data class MusicTrack(val uri: Uri, val name: String)

private class MusicStore(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("music", Context.MODE_PRIVATE)
    private val resolver = appContext.contentResolver
    private val readGrant = Intent.FLAG_GRANT_READ_URI_PERMISSION

    var recent by mutableStateOf(readRecent())
        private set

    fun track(uri: Uri): MusicTrack = MusicTrack(uri, displayName(uri))

    fun remember(uri: Uri, name: String? = null): MusicTrack {
        takeGrant(uri)
        val result = MusicTrack(uri, name?.takeIf(String::isNotBlank) ?: displayName(uri))
        save((listOf(result) + recent).distinctBy { it.uri }.take(8))
        return result
    }

    fun forget(track: MusicTrack) {
        save(recent.filterNot { it.uri == track.uri })
    }

    private fun readRecent(): List<MusicTrack> {
        val uris = prefs.getString("recent_uris", null)?.lineSequence()?.filter(String::isNotBlank)?.toList()
            ?: prefs.getString("recent", "").orEmpty().lineSequence().filter(String::isNotBlank).toList()
        val names = prefs.getString("recent_names", "").orEmpty().lineSequence().toList()
        return uris.mapIndexed { index, value ->
            val name = names.getOrNull(index)?.let {
                runCatching { String(Base64.decode(it, Base64.NO_WRAP), StandardCharsets.UTF_8) }.getOrNull()
            }
            MusicTrack(Uri.parse(value), name?.takeIf(String::isNotBlank) ?: track(Uri.parse(value)).name)
        }.take(8)
    }

    private fun save(items: List<MusicTrack>) {
        val removed = recent.filterNot { item -> items.any { it.uri == item.uri } }
        recent = items
        prefs.edit {
            putString("recent_uris", items.joinToString("\n") { it.uri.toString() })
            putString("recent_names", items.joinToString("\n") {
                Base64.encodeToString(it.name.toByteArray(StandardCharsets.UTF_8), Base64.NO_WRAP)
            })
            remove("recent")
        }
        removed.forEach { releaseGrant(it.uri) }
    }

    private fun takeGrant(uri: Uri) {
        if (uri.scheme == "content") runCatching { resolver.takePersistableUriPermission(uri, readGrant) }
    }

    private fun releaseGrant(uri: Uri) {
        if (uri.scheme == "content") runCatching { resolver.releasePersistableUriPermission(uri, readGrant) }
    }

    private fun displayName(uri: Uri): String = runCatching {
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }
    }.getOrNull()?.takeIf(String::isNotBlank) ?: "Аудиотрек"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MusicPicker(selected: MusicTrack?, onSelect: (MusicTrack?) -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val store = remember(context) { MusicStore(context) }
    var open by remember { mutableStateOf(false) }
    var tab by remember { mutableStateOf(0) }
    var draft by remember { mutableStateOf(selected) }
    LaunchedEffect(selected) { draft = selected }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        draft = store.remember(uri)
        tab = 0
        open = true
    }

    Row(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(Color(0xFF17191C))
            .border(1.dp, Color(0xFF303238), RoundedCornerShape(8.dp))
            .clickable {
                draft = selected
                open = true
            }
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text("Музыка", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
            Text(
                selected?.name ?: "Добавить трек",
                color = if (selected == null) Ember else Color(0xFFA0A3AA),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                fontSize = 13.sp
            )
        }
        Spacer(Modifier.width(10.dp))
        Text(if (selected == null) "Выбрать" else "Изменить", color = Ember, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }

    if (open) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { open = false },
            sheetState = sheetState,
            containerColor = Color(0xF41D1F23),
            scrimColor = Color(0x55000000),
            shape = RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp)
        ) {
            Column(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 28.dp)) {
                Text("Музыка для монтажа", fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.size(6.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("Моя музыка", "Поиск").forEachIndexed { index, title ->
                        TextButton(onClick = { tab = index }) {
                            Text(title, color = if (tab == index) Ember else Color(0xFFA0A3AA), fontWeight = if (tab == index) FontWeight.Bold else FontWeight.Normal)
                        }
                    }
                }
                if (tab == 0) {
                    Button(
                        onClick = { launcher.launch(arrayOf("audio/*")) },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(8.dp)
                    ) { Text("Выбрать аудиофайл") }
                    if (store.recent.isNotEmpty()) {
                        Spacer(Modifier.size(14.dp))
                        Text("Недавние", fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.size(5.dp))
                        LazyColumn(Modifier.fillMaxWidth().sizeIn(maxHeight = 220.dp)) {
                            items(store.recent, key = { it.uri.toString() }) { track ->
                                Row(
                                    Modifier.fillMaxWidth()
                                        .background(if (draft?.uri == track.uri) Color(0xFF2C211D) else Color.Transparent, RoundedCornerShape(7.dp))
                                        .padding(start = 8.dp, end = 0.dp, top = 2.dp, bottom = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        track.name,
                                        Modifier.weight(1f).clickable { draft = track }.padding(vertical = 10.dp),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    TextButton(onClick = {
                                        if (draft?.uri == track.uri) draft = null
                                        store.forget(track)
                                    }) { Text("Убрать") }
                                }
                            }
                        }
                    }
                } else {
                    OnlineMusicSearch { track ->
                        draft = store.remember(track.uri, track.name)
                        tab = 0
                    }
                }
                if (tab == 0) {
                draft?.let { track ->
                    Spacer(Modifier.size(12.dp))
                    Text("Выбрано · ${track.name}", color = Ember, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                HorizontalDivider(Modifier.padding(vertical = 14.dp), color = Color(0xFF35363A))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    TextButton(
                        onClick = {
                            draft = null
                            onSelect(null)
                            open = false
                        },
                        modifier = Modifier.weight(1f)
                    ) { Text("Отключить", color = Color.White) }
                    Button(
                        onClick = {
                            onSelect(draft)
                            open = false
                        },
                        modifier = Modifier.weight(1f),
                        enabled = draft?.uri != selected?.uri,
                        shape = RoundedCornerShape(8.dp)
                    ) { Text("Применить") }
                }
                }
            }
        }
    }
}
