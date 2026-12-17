package org.goedit.probe

import android.content.ClipData
import android.content.ClipboardManager
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.ui.Alignment
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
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

    override fun onStop() {
        if (!isChangingConfigurations) {
            probe.player?.pause()
            probe.cancelExport()
        }
        super.onStop()
    }
}

@Composable
private fun ProbeScreen(probe: ProbeModel) {
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        it?.let(probe::open)
    }
    val proxyPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        it?.let(probe::playProxy)
    }
    val choose = { picker.launch(arrayOf("video/*")) }
    if (probe.atHome) {
        HomeScreen(probe.library, choose, probe::open)
        return
    }
    BackHandler { probe.home() }
    val scroll = rememberScrollState()
    Column(
        Modifier.safeDrawingPadding().verticalScroll(scroll).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = probe::home) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, "На главную")
            }
            Text("Просмотр", style = MaterialTheme.typography.headlineSmall)
        }
        Button(
            onClick = choose,
            enabled = !probe.exporting,
            modifier = Modifier.fillMaxWidth()
        ) { Text("Выбрать видео") }

        val player = probe.player
        if (player != null) {
            Text(probe.mode.title, style = MaterialTheme.typography.titleLarge)
            val state = probe.current
            if (state.error == null) {
                AndroidView(
                    factory = { PlayerView(it) },
                    update = { it.player = player },
                    onRelease = { it.player = null },
                    modifier = Modifier.fillMaxWidth()
                        .heightIn(max = LocalConfiguration.current.screenHeightDp.dp * 0.60f)
                        .aspectRatio(16f / 9f)
                        .background(Color.Black)
                )
                Text(state.status, color = if (!state.waiting)
                    MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (value in listOf("Картинка есть", "Чёрный экран")) {
                        FilterChip(
                            selected = state.observation == value,
                            onClick = { probe.observe(value) },
                            label = { Text(value) }
                        )
                    }
                }
            } else {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(state.failureTitle, style = MaterialTheme.typography.titleMedium)
                        if (probe.mode != ProbeModel.Mode.EXPORT) {
                            Text("Если есть копия ролика в H.264, выберите её для просмотра. Тест экспорта использует оригинал.")
                            Button(onClick = { proxyPicker.launch(arrayOf("video/*")) }) {
                                Text("Выбрать копию")
                            }
                        }
                    }
                }
            }
        }
        if (probe.exportStatus.isNotEmpty()) Text(probe.exportStatus)
        if (probe.exporting) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            TextButton(onClick = probe::cancelExport) { Text("Отменить экспорт") }
        } else {
            if (probe.mode != ProbeModel.Mode.ORIGINAL || player == null || probe.current.error != null) {
                OutlinedButton(onClick = probe::playOriginal) { Text("Открыть оригинал") }
            }
            if (probe.hasPreview && probe.mode != ProbeModel.Mode.EXPORT) {
                OutlinedButton(onClick = probe::playExport) { Text("Открыть результат") }
            }
            OutlinedButton(onClick = probe::export, modifier = Modifier.fillMaxWidth()) {
                Text("Тест экспорта · до 5 с · H.264")
            }
        }
        Report(probe.report)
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
