package org.goedit.probe

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.ViewModelProvider
import androidx.media3.ui.PlayerView

class MainActivity : ComponentActivity() {
    private val probe by lazy { ViewModelProvider(this)[ProbeModel::class.java] }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.BLACK)
        )
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Ember,
                    onPrimary = Ink,
                    onSurface = Color.White,
                    surface = Ink
                )
            ) {
                Surface(Modifier.fillMaxSize()) { ProbeScreen(probe) }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        probe.foreground = true
    }

    override fun onStop() {
        probe.foreground = false
        if (!isChangingConfigurations) probe.player?.pause()
        super.onStop()
    }
}

private val Corner = RoundedCornerShape(10.dp)
private val Subtle = Color(0xFFA8ABB2)

@Composable
private fun ProbeScreen(probe: ProbeModel) {
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments(), probe::videosPicked)
    val choose = { picker.launch(arrayOf("video/*")) }
    if (probe.atHome) {
        HomeScreen(probe.library, choose, probe::open)
        return
    }
    BackHandler { if (probe.task == null) probe.home() else probe.cancel() }
    val view = LocalView.current
    DisposableEffect(probe.task) {
        view.keepScreenOn = probe.task != null
        onDispose { view.keepScreenOn = false }
    }
    var details by rememberSaveable { mutableStateOf(false) }
    Column(
        Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = probe::home, enabled = probe.task != ProbeModel.Task.SAVE) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, "На главную")
            }
            Text(if (probe.montage == null) "Монтаж" else "Автомонтаж", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            if (probe.task == null && probe.video != null) {
                IconButton(onClick = choose) { Icon(Icons.Default.Add, "Добавить видео", tint = Ember) }
            }
            TextButton(onClick = { details = !details }) { Text("Отчёт") }
        }
        val task = probe.task
        val video = probe.video
        val player = probe.player
        if (task != null) {
            WorkPanel(probe, task)
        } else if (video != null && player != null && probe.current.error == null) {
            AndroidView(
                factory = { PlayerView(it) },
                update = { it.player = player },
                onRelease = { it.player = null },
                modifier = Modifier.fillMaxWidth()
                    .heightIn(max = LocalConfiguration.current.screenHeightDp.dp * 0.53f)
                    .aspectRatio(16f / 9f).clip(Corner).background(Color.Black)
            )
            val project = probe.montage
            if (project == null) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Исходник  ${video.size.label}", color = Subtle, style = MaterialTheme.typography.labelLarge)
                    if (probe.isProxy) {
                        Text("Прокси  ${video.size.fit(1080).label}", color = Ember, style = MaterialTheme.typography.labelLarge)
                    }
                }
                TrimControls(probe, video, checkNotNull(probe.selection))
                TextButton(onClick = choose, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Default.Add, null)
                    Text("Добавить видео для автомонтажа")
                }
            } else {
                MontageControls(probe, project, choose)
            }
            ExportControls(probe, video, checkNotNull(probe.selection))
        } else {
            Text(probe.problem ?: probe.current.failureTitle, color = MaterialTheme.colorScheme.error)
            Button(onClick = probe::retry, shape = Corner) {
                Text("Повторить")
            }
        }
        if (details) {
            if (player != null && task == null) {
                Text(probe.current.status)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (value in listOf("Картинка есть", "Чёрный экран")) {
                        FilterChip(
                            selected = probe.current.observation == value,
                            onClick = { probe.observe(value) },
                            label = { Text(value) }
                        )
                    }
                }
                if (!probe.isProxy) {
                    TextButton(onClick = probe::prepareProxy) { Text("Подготовить прокси вручную") }
                }
            }
            Report(probe.report)
        }
    }
}

@Composable
private fun WorkPanel(probe: ProbeModel, task: ProbeModel.Task) {
    val heading = when (task) {
        ProbeModel.Task.OPEN -> "Открываем видео"
        ProbeModel.Task.PROXY -> "Готовим копию для монтажа"
        ProbeModel.Task.ANALYZE -> "Ищем моменты по звуку"
        ProbeModel.Task.MONTAGE -> "Собираем предпросмотр"
        ProbeModel.Task.EXPORT -> if (probe.montage == null) "Экспортируем из оригинала" else "Собираем из оригиналов"
        ProbeModel.Task.SAVE -> "Сохраняем в галерею и файлы"
    }
    Column(Modifier.fillMaxWidth().padding(vertical = 32.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        Text(heading, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        if (task == ProbeModel.Task.PROXY) {
            Text("Декодер не справился. GoEdit откроет ролик в H.264, а оригинал сохранит для экспорта.", color = Subtle)
        }
        if (task == ProbeModel.Task.SAVE || task == ProbeModel.Task.OPEN) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
        } else {
            LinearProgressIndicator(progress = { probe.progress }, modifier = Modifier.fillMaxWidth())
            Text("${(probe.progress * 100).toInt()} %")
            OutlinedButton(onClick = probe::cancel, shape = Corner) { Text("Отменить") }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TrimControls(probe: ProbeModel, video: SourceVideo, selection: Selection) {
    Column(Modifier.fillMaxWidth().background(Color(0xFF1B1D21), Corner).padding(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Обрезка", fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.weight(1f))
            Text(timeLabel(selection.lengthMs), color = Subtle)
            IconButton(onClick = probe::previewSelection) {
                Icon(Icons.Default.PlayArrow, "Смотреть отрезок", tint = Ember)
            }
        }
        RangeSlider(
            value = selection.startMs.toFloat()..selection.endMs.toFloat(),
            valueRange = 0f..video.durationMs.toFloat(),
            onValueChange = { range ->
                val updated = selection.adjust(range.start.toLong(), range.endInclusive.toLong(), video.durationMs)
                if (updated != selection) probe.trim(updated)
            }
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(timeLabel(selection.startMs))
            Text(timeLabel(selection.endMs))
        }
    }
}

@Composable
private fun MontageControls(probe: ProbeModel, project: Montage, choose: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("${project.clips.size} видео  ·  ${timeLabel(project.durationMs)}", fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.weight(1f))
        TextButton(
            enabled = project.clips.any { !it.pinned && it.video.durationMs > project.lengthMs },
            onClick = { probe.remix(project.recut(take = project.variant + 1)) }
        ) { Text("Другой вариант") }
    }
    ClipStrip(probe.library, project.clips, choose) { probe.remix(project.copy(clips = it)) }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("Длина клипа", Modifier.weight(1f), color = Subtle)
        for (seconds in listOf(2L, 4L, 6L)) {
            FilterChip(
                selected = seconds * 1000 == project.lengthMs,
                onClick = { probe.remix(project.recut(length = seconds * 1000)) },
                label = { Text("$seconds с") },
                colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Ember, selectedLabelColor = Ink)
            )
        }
    }
    MusicPicker(project.music) { probe.remix(project.copy(music = it)) }
}

@Composable
private fun ExportControls(probe: ProbeModel, video: SourceVideo, selection: Selection) {
    val context = LocalContext.current
    val choices = video.size.choices
    val index = probe.quality
    val size = choices.getOrElse(index) { choices.first() }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        if (allowed) probe.export(size)
        else Toast.makeText(context, "Для сохранения нужен доступ к хранилищу", Toast.LENGTH_LONG).show()
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("Качество", fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.weight(1f))
        Text(size.label, color = Subtle)
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        choices.forEachIndexed { i, option ->
            val edge = minOf(option.width, option.height)
            val label = when {
                edge == 2160 -> "4K"
                i == 0 && edge !in listOf(720, 1080) -> "Исходное"
                else -> "${edge}p"
            }
            FilterChip(selected = size == option, onClick = { probe.selectQuality(i) }, label = { Text(label) },
                colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Ember, selectedLabelColor = Ink))
        }
    }
    Button(onClick = {
        val write = Manifest.permission.WRITE_EXTERNAL_STORAGE
        if (Build.VERSION.SDK_INT <= 28 && context.checkSelfPermission(write) != PackageManager.PERMISSION_GRANTED) {
            permission.launch(write)
        } else probe.export(size)
    }, modifier = Modifier.fillMaxWidth().height(50.dp), shape = Corner) {
        Text("Экспортировать", fontWeight = FontWeight.Bold)
    }
    probe.problem?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    val saved = probe.saved
    Text("Две копии MP4 — в галерею и в «Загрузки»", color = Subtle, style = MaterialTheme.typography.bodySmall)
    if (saved != null) {
        AlertDialog(
            onDismissRequest = probe::acknowledgeSave,
            shape = Corner,
            containerColor = Color(0xFF1B1D21),
            title = { Text("Видео сохранено") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("${size.label}  ·  ${timeLabel(selection.lengthMs)}", color = Ember)
                    Text(saved)
                    Text("Галерея — Movies/GoEdit\nФайлы — Download/GoEdit", color = Subtle)
                }
            },
            confirmButton = {
                Button(onClick = probe::acknowledgeSave, shape = Corner) { Text("Готово") }
            }
        )
    }
}

@Composable
private fun Report(text: String) {
    val context = LocalContext.current
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Отчёт", style = MaterialTheme.typography.titleLarge)
            Text(text, style = MaterialTheme.typography.bodyMedium)
            TextButton(onClick = {
                val clipboard = context.getSystemService(ClipboardManager::class.java)
                clipboard.setPrimaryClip(ClipData.newPlainText("GoEdit Probe", text))
                Toast.makeText(context, "Отчёт скопирован", Toast.LENGTH_SHORT).show()
            }) { Text("Скопировать отчёт") }
        }
    }
}
