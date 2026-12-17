package org.goedit.probe

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val ClipPanel = Color(0xFF1D1F23)
private val ClipMuted = Color(0xFFA0A3AA)

@Composable
fun ClipStrip(
    library: Library,
    clips: List<MontageClip>,
    onAdd: () -> Unit,
    onChange: (List<MontageClip>) -> Unit
) {
    var selectedIndex by remember { mutableIntStateOf(-1) }
    val selected = clips.getOrNull(selectedIndex)

    LazyRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        itemsIndexed(clips, key = { index, clip -> "$index-${clip.uri}" }) { index, clip ->
            ClipCard(library, clip, index, Modifier.clickable { selectedIndex = index })
        }
        item {
            AddClipCard(onAdd)
        }
    }

    if (selected != null) {
        ClipEditor(
            clip = selected,
            index = selectedIndex,
            count = clips.size,
            onDismiss = { selectedIndex = -1 },
            onConfirm = { edited, newIndex ->
                val changed = clips.toMutableList()
                changed.removeAt(selectedIndex)
                changed.add(newIndex, edited)
                onChange(changed)
                selectedIndex = -1
            },
            onDelete = {
                onChange(clips.filterIndexed { index, _ -> index != selectedIndex })
                selectedIndex = -1
            }
        )
    }
}

@Composable
private fun ClipCard(library: Library, clip: MontageClip, index: Int, modifier: Modifier) {
    val loaded by produceState<Clip?>(null, clip.uri) {
        value = runCatching { library.load(clip.uri) }.getOrNull()
    }
    Box(
        modifier
            .width(148.dp)
            .height(92.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(ClipPanel)
    ) {
        loaded?.frame?.let {
            Image(it.asImageBitmap(), null, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
        }
        Box(Modifier.matchParentSize().background(Color(0x66000000)))
        Text(
            "${index + 1}  ${timeLabel(clip.range.lengthMs)}",
            modifier = Modifier.align(Alignment.BottomStart).padding(8.dp),
            color = Color.White,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold
        )
        if (clip.pinned) {
            Text("Закреплён", Modifier.align(Alignment.TopEnd).padding(7.dp), color = Ember, fontSize = 10.sp)
        }
    }
}

@Composable
private fun AddClipCard(onAdd: () -> Unit) {
    Box(
        Modifier
            .width(148.dp)
            .height(92.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(Ember)
            .clickable(onClick = onAdd),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("+", fontSize = 28.sp, fontWeight = FontWeight.Light, color = Ink)
            Text("Добавить видео", color = Ink, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ClipEditor(
    clip: MontageClip,
    index: Int,
    count: Int,
    onDismiss: () -> Unit,
    onConfirm: (MontageClip, Int) -> Unit,
    onDelete: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var start by remember(clip.uri, clip.range) { mutableFloatStateOf(clip.range.startMs.toFloat()) }
    var end by remember(clip.uri, clip.range) { mutableFloatStateOf(clip.range.endMs.toFloat()) }
    var pinned by remember(clip.uri, clip.pinned) { mutableStateOf(clip.pinned) }
    val duration = clip.video.durationMs.coerceAtLeast(1L)
    val current = Selection(start.toLong().coerceIn(0, duration - 1), end.toLong().coerceIn(1, duration))

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = ClipPanel,
        scrimColor = Color(0x66000000),
        shape = RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp)
    ) {
        Column(Modifier.padding(start = 22.dp, end = 22.dp, bottom = 28.dp)) {
            Text("Клип ${index + 1}", fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(5.dp))
            Text("${timeLabel(current.startMs)} — ${timeLabel(current.endMs)}", color = ClipMuted, fontSize = 13.sp)
            RangeSlider(
                value = start.coerceIn(0f, duration.toFloat())..end.coerceIn(0f, duration.toFloat()),
                onValueChange = { values ->
                    val adjusted = current.adjust(values.start.toLong(), values.endInclusive.toLong(), duration)
                    start = adjusted.startMs.toFloat()
                    end = adjusted.endMs.toFloat()
                    pinned = true
                },
                valueRange = 0f..duration.toFloat(),
                modifier = Modifier.padding(vertical = 14.dp)
            )
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Для следующих вариантов", Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                FilterChip(selected = pinned, onClick = { pinned = !pinned }, label = { Text(if (pinned) "Закреплён" else "Свободен") })
            }
            Row(Modifier.fillMaxWidth().padding(top = 18.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = { if (index > 0) onConfirm(clip.copy(range = current, pinned = pinned), index - 1) }) {
                    Text("Влево", color = if (index > 0) Color.White else ClipMuted)
                }
                TextButton(onClick = { if (index + 1 < count) onConfirm(clip.copy(range = current, pinned = pinned), index + 1) }) {
                    Text("Вправо", color = if (index + 1 < count) Color.White else ClipMuted)
                }
                Spacer(Modifier.weight(1f))
                if (count > 1) TextButton(onClick = onDelete) { Text("Удалить", color = Color(0xFFFF8A70)) }
                Button(onClick = { onConfirm(clip.copy(range = current, pinned = pinned), index) }) { Text("Готово") }
            }
        }
    }
}
