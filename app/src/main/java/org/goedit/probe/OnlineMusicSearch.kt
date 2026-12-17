package org.goedit.probe

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
fun OnlineMusicSearch(onPick: (MusicTrack) -> Unit) {
    val context = LocalContext.current
    val links = LocalUriHandler.current
    val focus = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf(emptyList<OnlineTrack>()) }
    var loading by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf<String?>(null) }
    var playing by remember { mutableStateOf<OnlineTrack?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    val busy = loading || saving != null
    val muted = Color(0xFFADB0B7)

    fun search(term: String) {
        if (busy || term.isBlank()) return
        focus.clearFocus()
        query = term
        playing = null
        loading = true
        message = null
        results = emptyList()
        scope.launch {
            try {
                results = searchMusic(term)
                if (results.isEmpty()) message = "Ничего не нашли. Попробуйте жанр на английском."
            } catch (e: CancellationException) {
                throw e
            } catch (_: MusicRateLimitException) {
                message = "Лимит запросов Openverse. Попробуйте позже."
            } catch (_: Exception) {
                message = "Поиск недоступен. Проверьте подключение и повторите."
            } finally {
                loading = false
            }
        }
    }

    fun add(track: OnlineTrack) {
        if (busy) return
        message = null
        playing = null
        saving = track.id
        scope.launch {
            try {
                onPick(downloadMusic(context, track))
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                message = "Не удалось скачать MP3. Выберите другой трек или повторите."
            } finally {
                saving = null
            }
        }
    }

    playing?.let { track ->
        MusicPreview(track) { failed ->
            playing = null
            if (failed) message = "Не удалось воспроизвести трек"
        }
    }
    OutlinedTextField(
        value = query,
        onValueChange = { query = it.take(100) },
        modifier = Modifier.fillMaxWidth(),
        singleLine = true,
        placeholder = { Text("Название, жанр или настроение") },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { search(query) }),
        trailingIcon = {
            IconButton(onClick = { search(query) }, enabled = !busy && query.isNotBlank()) {
                Icon(Icons.Default.Search, "Найти")
            }
        }
    )
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for ((label, term) in listOf("Бит" to "beat", "Рок" to "rock", "Электро" to "electronic", "Чилл" to "chill")) {
            AssistChip(onClick = { search(term) }, label = { Text(label) }, enabled = !busy)
        }
    }
    Text("Openverse  ·  Freesound  ·  CC0", style = MaterialTheme.typography.labelMedium, color = muted)
    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp))
    message?.let { Text(it, Modifier.padding(vertical = 8.dp), color = Ember) }
    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 320.dp)) {
        items(results, key = { it.id }) { track ->
            val active = playing == track
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = {
                    message = null
                    playing = if (active) null else track
                }, enabled = !busy) {
                    if (active) Text("Ⅱ", color = Ember)
                    else Icon(Icons.Default.PlayArrow, "Слушать ${track.title}", tint = Ember)
                }
                Column(Modifier.weight(1f).clickable {
                    runCatching { links.openUri(track.page) }.onFailure { message = "Не удалось открыть источник" }
                }.padding(vertical = 10.dp)) {
                    Text(track.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${timeLabel(track.durationMs).substringBefore('.')}  ·  ${track.creator}  ↗",
                        style = MaterialTheme.typography.bodySmall, color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                IconButton(onClick = { add(track) }, enabled = !busy) {
                    if (saving == track.id) CircularProgressIndicator(Modifier.size(20.dp))
                    else Icon(Icons.Default.Add, "Добавить ${track.title}")
                }
            }
        }
    }
}

@Composable
private fun MusicPreview(track: OnlineTrack, onStop: (Boolean) -> Unit) {
    val context = LocalContext.current
    val lifecycle = (LocalActivity.current as? LifecycleOwner)?.lifecycle
    DisposableEffect(track, lifecycle) {
        val player = ExoPlayer.Builder(context).build()
        player.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) = onStop(true)
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) onStop(false)
            }
        })
        player.setMediaItem(MediaItem.fromUri(track.url))
        player.prepare()
        player.play()
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) onStop(false)
        }
        lifecycle?.addObserver(observer)
        onDispose {
            lifecycle?.removeObserver(observer)
            player.release()
        }
    }
}
