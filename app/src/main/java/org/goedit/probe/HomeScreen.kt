package org.goedit.probe

import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

val Ember = Color(0xFFFF682E)
val Ink = Color(0xFF0D0E10)
private val Muted = Color(0xFFA0A3AA)
private val Panel = Color(0xFF1D1F23)

@Composable
fun HomeScreen(library: Library, choose: () -> Unit, open: (Uri) -> Unit) {
    var settings by rememberSaveable { mutableStateOf(false) }
    var grid by rememberSaveable { mutableStateOf(false) }
    val videos = library.videos
    Box(Modifier.fillMaxSize().safeDrawingPadding(), contentAlignment = Alignment.TopCenter) {
        LazyVerticalGrid(
            columns = if (grid) GridCells.Adaptive(154.dp) else GridCells.Fixed(1),
            modifier = Modifier.widthIn(max = 680.dp).fillMaxWidth(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 32.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column {
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Brand()
                        Spacer(Modifier.weight(1f))
                        IconButton(onClick = { settings = true }) {
                            Icon(Icons.Outlined.Settings, "Настройки", tint = Color.White)
                        }
                    }
                    ImportCover(choose)
                    Row(
                        Modifier.fillMaxWidth().padding(top = 20.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Недавние", fontSize = 23.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.6).sp)
                        Spacer(Modifier.weight(1f))
                        if (videos.isNotEmpty()) LayoutToggle(grid) { grid = it }
                    }
                }
            }
            if (videos.isEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    EmptyLibrary(choose)
                }
            }
            items(videos, key = { it.toString() }) { uri ->
                val clip by produceState<Clip?>(null, uri) { value = library.load(uri) }
                RecentVideo(clip, grid, { open(uri) }, { library.forget(uri) })
            }
        }
    }
    if (settings) {
        AlertDialog(
            onDismissRequest = { settings = false },
            containerColor = Panel,
            title = { Text("Настройки") },
            text = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Воспроизводить сразу после открытия", Modifier.weight(1f))
                    Switch(checked = library.autoplay, onCheckedChange = { library.toggleAutoplay() })
                }
            },
            confirmButton = { TextButton(onClick = { settings = false }) { Text("Готово") } }
        )
    }
}

@Composable
private fun Brand() {
    Canvas(Modifier.size(35.dp, 26.dp)) {
        fun shape(vararg points: Pair<Float, Float>) {
            val path = Path()
            points.forEachIndexed { index, (x, y) ->
                if (index == 0) path.moveTo(x * size.width, y * size.height)
                else path.lineTo(x * size.width, y * size.height)
            }
            path.close()
            drawPath(path, Ember)
        }
        shape(0f to 1f, 0.26f to 0f, 0.42f to 0f, 0.16f to 1f)
        shape(0.26f to 1f, 0.52f to 0f, 1f to 0.50f, 0.42f to 1f)
    }
    Text("GoEdit", Modifier.padding(start = 7.dp), fontSize = 28.sp,
        fontStyle = FontStyle.Italic, fontWeight = FontWeight.Black, letterSpacing = (-1.4).sp)
}

@Composable
private fun ImportCover(choose: () -> Unit) {
    Box(
        Modifier.fillMaxWidth().heightIn(max = 340.dp).aspectRatio(1.48f)
            .clip(RoundedCornerShape(24.dp)).clickable(onClick = choose)
    ) {
        Image(
            painterResource(R.drawable.ride), null, Modifier.matchParentSize(),
            contentScale = ContentScale.Crop, alignment = Alignment.TopCenter
        )
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(
            0.35f to Color.Transparent, 0.72f to Color(0x40000000), 1f to Color(0xDE050607)
        )))
        Row(
            Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(20.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Открыть видео", Modifier.weight(1f), color = Color.White, fontWeight = FontWeight.Bold,
                fontSize = 26.sp, lineHeight = 29.sp, letterSpacing = (-0.9).sp)
            Box(Modifier.size(52.dp).background(Ember, CircleShape), contentAlignment = Alignment.Center) {
                Icon(Icons.Default.Add, null, Modifier.size(30.dp), tint = Ink)
            }
        }
    }
}

@Composable
private fun LayoutToggle(grid: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.clip(CircleShape).background(Panel).padding(3.dp)) {
        for (tiles in listOf(false, true)) {
            val active = grid == tiles
            val label = if (tiles) "Плитка" else "Список"
            Box(
                Modifier.size(40.dp, 32.dp).clip(CircleShape)
                    .background(if (active) Color(0xFF393B40) else Color.Transparent)
                    .semantics { contentDescription = label }
                    .clickable { change(tiles) },
                contentAlignment = Alignment.Center
            ) {
                Canvas(Modifier.size(16.dp)) {
                    val tint = if (active) Color.White else Muted
                    val u = size.width / 16
                    for (y in if (tiles) listOf(0, 9) else listOf(1, 7, 13)) {
                        for (x in if (tiles) listOf(0, 9) else listOf(0, 5)) {
                            val width = if (tiles) 7 else if (x == 0) 2 else 11
                            drawRoundRect(tint, Offset(x * u, y * u), Size(width * u, if (tiles) 7 * u else 2 * u), CornerRadius(u))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyLibrary(choose: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).clickable(onClick = choose)
            .padding(vertical = 26.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Canvas(Modifier.size(78.dp, 60.dp)) {
            val u = size.width / 78
            drawRoundRect(Color(0xFF34363A), Offset(17 * u, 0f), Size(44 * u, 8 * u), CornerRadius(4 * u))
            drawRoundRect(Color(0xFF515359), Offset(10 * u, 6 * u), Size(58 * u, 14 * u), CornerRadius(6 * u))
            drawRoundRect(Panel, Offset(0f, 13 * u), Size(78 * u, 47 * u), CornerRadius(10 * u))
            drawPath(Path().apply {
                moveTo(34 * u, 28 * u)
                lineTo(48 * u, 36 * u)
                lineTo(34 * u, 44 * u)
                close()
            }, Ember)
        }
        Spacer(Modifier.height(18.dp))
        Text("Здесь будут ваши видео", fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
        Text("Откройте первый ролик с устройства", Modifier.padding(top = 6.dp), color = Muted, fontSize = 14.sp)
    }
}

@Composable
private fun RecentVideo(clip: Clip?, grid: Boolean, open: () -> Unit, forget: () -> Unit) {
    val modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(onClick = open)
    if (grid) {
        Column(modifier) {
            Thumbnail(clip, Modifier.fillMaxWidth())
            Details(clip, forget)
        }
    } else {
        Row(modifier, verticalAlignment = Alignment.CenterVertically) {
            Thumbnail(clip, Modifier.fillMaxWidth(0.35f))
            Spacer(Modifier.width(14.dp))
            Details(clip, forget)
        }
    }
}

@Composable
private fun Thumbnail(clip: Clip?, modifier: Modifier) {
    Box(modifier.aspectRatio(1.68f).clip(RoundedCornerShape(13.dp)).background(Panel)) {
        if (clip?.frame != null) {
            Image(clip.frame.asImageBitmap(), null, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
        } else {
            Icon(Icons.Default.PlayArrow, null, Modifier.align(Alignment.Center), tint = Muted)
        }
        if (clip != null && clip.durationMs > 0) {
            Text(clip.duration, Modifier.align(Alignment.BottomEnd).padding(6.dp)
                .background(Color(0xB0000000), RoundedCornerShape(5.dp)).padding(horizontal = 5.dp, vertical = 1.dp),
                fontSize = 11.sp, lineHeight = 15.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun Details(clip: Clip?, forget: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
            Text(clip?.name?.substringBeforeLast('.') ?: "Загрузка…", maxLines = 1, overflow = TextOverflow.Ellipsis,
                fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Text(clip?.size.orEmpty(), color = Muted, fontSize = 13.sp, maxLines = 1)
        }
        Box {
            IconButton(onClick = { menu = true }) {
                Icon(Icons.Default.MoreVert, "Действия с видео", tint = Muted)
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(text = { Text("Убрать из недавних") }, onClick = {
                    menu = false
                    forget()
                })
            }
        }
    }
}
