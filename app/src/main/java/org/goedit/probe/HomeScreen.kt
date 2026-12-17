package org.goedit.probe

import android.net.Uri
import android.os.Build
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(library: Library, choose: () -> Unit, open: (Uri) -> Unit) {
    var settings by rememberSaveable { mutableStateOf(false) }
    var menu by rememberSaveable { mutableStateOf<Uri?>(null) }
    val videos = library.videos
    val focus by animateFloatAsState(
        if (settings || menu != null) 1f else 0f, tween(290, easing = FastOutSlowInEasing), label = "focus"
    )
    Box(
        Modifier.fillMaxSize().graphicsLayer {
            val radius = 18.dp.toPx() * focus
            renderEffect = if (Build.VERSION.SDK_INT >= 31 && radius > 0.1f) {
                BlurEffect(radius, radius, TileMode.Clamp)
            } else null
            scaleX = 1f - 0.035f * focus
            scaleY = scaleX
        }.safeDrawingPadding(),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            Modifier.widthIn(max = 680.dp).fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, bottom = 32.dp)
        ) {
            Row(
                Modifier.fillMaxWidth().padding(vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Brand()
                Spacer(Modifier.weight(1f))
                IconButton(onClick = { settings = true }) {
                    val rotation by animateFloatAsState(if (settings) 60f else 0f, tween(360), label = "gear")
                    Icon(Icons.Outlined.Settings, "Настройки", Modifier.graphicsLayer {
                        rotationZ = rotation
                    }, tint = Color.White)
                }
            }
            ImportCover(choose)
            TipsPanel()
            Row(
                Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 12.dp).heightIn(min = 48.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Недавние", fontSize = 23.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.6).sp)
                Spacer(Modifier.weight(1f))
                AnimatedVisibility(videos.isNotEmpty()) { LayoutToggle(library.grid, library::changeLayout) }
            }
            if (videos.isEmpty()) EmptyLibrary(choose) else RecentClips(library, open) { menu = it }
        }
    }
    val selected = menu
    if (settings || selected != null) {
        val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val dismiss = {
            menu = null
            settings = false
        }
        ModalBottomSheet(
            onDismissRequest = dismiss,
            sheetState = sheet,
            containerColor = Color(0xF41D1F23),
            scrimColor = Color(0x55000000),
            shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp)
        ) {
            if (selected != null) {
                val clip = library.cached(selected)
                Column(Modifier.padding(start = 24.dp, end = 24.dp, bottom = 28.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Thumbnail(clip, Modifier.width(98.dp))
                        Spacer(Modifier.width(16.dp))
                        Column {
                            Text(clip?.name ?: "Видео", fontWeight = FontWeight.Bold)
                            Text(clip?.size.orEmpty(), color = Muted)
                        }
                    }
                    Spacer(Modifier.height(20.dp))
                    Button(onClick = {
                        dismiss()
                        open(selected)
                    }, modifier = Modifier.fillMaxWidth()) {
                        Text("Открыть видео")
                    }
                    TextButton(onClick = {
                        dismiss()
                        library.forget(selected)
                    }, modifier = Modifier.fillMaxWidth()) {
                        Text("Убрать из недавних", color = Color.White)
                    }
                }
                return@ModalBottomSheet
            }
            Column(Modifier.padding(start = 24.dp, end = 24.dp, bottom = 32.dp)) {
                Text("Настройки", fontSize = 24.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(24.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Автовоспроизведение", fontWeight = FontWeight.SemiBold)
                        Text("Запускать видео при открытии", color = Muted, fontSize = 14.sp)
                    }
                    Switch(checked = library.autoplay, onCheckedChange = { library.toggleAutoplay() })
                }
                HorizontalDivider(Modifier.padding(vertical = 18.dp), color = Color(0xFF35363A))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Вид недавних", Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                    LayoutToggle(library.grid, library::changeLayout)
                }
            }
        }
    }
}

@Composable
private fun TipsPanel() {
    val tips = listOf(
        "Несколько видео" to "В проводнике зажмите первый ролик, затем отметьте остальные.",
        "Правка клипа" to "Нажмите на клип в ленте, чтобы обрезать его или поменять порядок.",
        "Своя музыка" to "В автомонтаже выберите файл с телефона или найдите трек в поиске.",
        "Две копии" to "При экспорте видео попадёт и в галерею, и в папку «Загрузки»."
    )
    var page by rememberSaveable { mutableIntStateOf(0) }
    val next = { page = (page + 1) % tips.size }
    val previous = { page = (page - 1 + tips.size) % tips.size }
    Box(
        Modifier.fillMaxWidth().padding(top = 10.dp).heightIn(min = 72.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xFF25262A))
            .pointerInput(Unit) {
                var distance = 0f
                var changed = false
                detectHorizontalDragGestures(
                    onHorizontalDrag = { change, amount ->
                        change.consume()
                        if (!changed) {
                            distance += amount
                            if (distance < -24.dp.toPx()) {
                                next()
                                changed = true
                            } else if (distance > 24.dp.toPx()) {
                                previous()
                                changed = true
                            }
                        }
                    },
                    onDragEnd = {
                        distance = 0f
                        changed = false
                    },
                    onDragCancel = {
                        distance = 0f
                        changed = false
                    }
                )
            }
            .clickable(onClick = next)
            .padding(horizontal = 14.dp, vertical = 10.dp)
    ) {
        AnimatedContent(
            targetState = page,
            transitionSpec = { (slideInHorizontally { it / 2 } + fadeIn()) togetherWith (slideOutHorizontally { -it / 2 } + fadeOut()) },
            label = "tips"
        ) { index ->
            Column(Modifier.fillMaxWidth().padding(end = 48.dp)) {
                Text(tips[index].first, color = Ember, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                Text(tips[index].second, color = Color.White, fontSize = 12.sp, lineHeight = 15.sp,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 3.dp))
            }
        }
        Row(
            Modifier.align(Alignment.BottomEnd).padding(bottom = 1.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            tips.indices.forEach { index ->
                val color by animateColorAsState(if (index == page) Ember else Color(0xFF62656B), tween(180), label = "tip indicator")
                Box(Modifier.size(if (index == page) 14.dp else 5.dp, 5.dp).background(color, RoundedCornerShape(4.dp)))
            }
        }
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun RecentClips(library: Library, open: (Uri) -> Unit, menu: (Uri) -> Unit) {
    val clips = library.videos.associateWith { uri ->
        key(uri) {
            val clip by produceState(library.cached(uri), uri) { value = library.load(uri) }
            clip
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = if (maxWidth >= 540.dp) 3 else 2
        SharedTransitionLayout {
            AnimatedContent(
                targetState = library.grid,
                transitionSpec = {
                    (fadeIn(tween(190, 90)) togetherWith fadeOut(tween(120)))
                        .using(SizeTransform { _, _ -> tween(340, easing = FastOutSlowInEasing) })
                },
                label = "recent layout"
            ) { grid ->
                val count = if (grid) columns else 1
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    clips.keys.chunked(count).forEach { group ->
                        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            group.forEach { uri ->
                                key(uri) {
                                    val motion = Modifier.sharedElement(
                                        rememberSharedContentState(uri),
                                        this@AnimatedContent,
                                        boundsTransform = { _, _ -> tween(340, easing = FastOutSlowInEasing) }
                                    )
                                    Box(Modifier.weight(1f)) {
                                        RecentVideo(clips[uri], grid, motion, { open(uri) }, { menu(uri) })
                                    }
                                }
                            }
                            repeat(count - group.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }
        }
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
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        if (pressed) 0.965f else 1f,
        spring(dampingRatio = 0.78f, stiffness = 520f),
        label = "cover press"
    )
    Box(
        Modifier.fillMaxWidth().heightIn(max = 340.dp).aspectRatio(1.48f)
            .graphicsLayer { scaleX = scale; scaleY = scale }
    ) {
        val photo = painterResource(R.drawable.surf)
        val shape = RoundedCornerShape(12.dp)
        Box(Modifier.matchParentSize().clip(shape).border(1.dp, Color(0x19FFFFFF), shape)
            .clickable(interactionSource = interaction, indication = null, onClick = choose)) {
            Image(photo, null, Modifier.matchParentSize(), contentScale = ContentScale.Crop, alignment = Alignment.Center)
            Box(Modifier.matchParentSize().background(Brush.verticalGradient(
                0.35f to Color.Transparent, 0.72f to Color(0x40000000), 1f to Color(0xDE050607)
            )))
            Row(
                Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(20.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Открыть видео", Modifier.weight(1f), color = Color.White, fontWeight = FontWeight.Bold,
                    fontSize = 26.sp, lineHeight = 29.sp, letterSpacing = (-0.9).sp)
                Box(Modifier.size(52.dp).background(Ember, RoundedCornerShape(10.dp)), contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.Add, null, Modifier.size(30.dp), tint = Ink)
                }
            }
        }
    }
}

@Composable
private fun LayoutToggle(grid: Boolean, change: (Boolean) -> Unit) {
    val position by animateDpAsState(
        if (grid) 46.dp else 0.dp, spring(dampingRatio = 0.75f, stiffness = 420f), label = "thumb"
    )
    Box(contentAlignment = Alignment.Center) {
        Box(Modifier.size(98.dp, 40.dp).background(Color(0xFF25262A), RoundedCornerShape(10.dp)).padding(3.dp)) {
            Box(Modifier.offset { androidx.compose.ui.unit.IntOffset(position.roundToPx(), 0) }
                .size(46.dp, 34.dp).background(Ember, RoundedCornerShape(7.dp)))
        }
        Row { LayoutOptions(grid, change) }
    }
}

@Composable
private fun LayoutOptions(grid: Boolean, change: (Boolean) -> Unit) {
    for (tiles in listOf(false, true)) {
        val active = grid == tiles
        val label = if (tiles) "Плитка" else "Список"
        Box(
            Modifier.size(46.dp, 48.dp).clip(RoundedCornerShape(10.dp))
                .semantics { contentDescription = label }
                .selectable(active, role = Role.Tab) { change(tiles) },
            contentAlignment = Alignment.Center
        ) {
            val tint by animateColorAsState(if (active) Ink else Muted, tween(180), label = "layout icon")
            Canvas(Modifier.size(16.dp)) {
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

@Composable
private fun EmptyLibrary(choose: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(onClick = choose)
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
private fun RecentVideo(clip: Clip?, grid: Boolean, modifier: Modifier, open: () -> Unit, menu: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.96f else 1f, spring(stiffness = 540f), label = "clip press")
    val card = Modifier.fillMaxWidth().graphicsLayer { scaleX = scale; scaleY = scale }
        .clip(RoundedCornerShape(8.dp))
        .clickable(interactionSource = interaction, indication = null, onClick = open)
    if (grid) {
        Column(card) {
            Thumbnail(clip, Modifier.fillMaxWidth().then(modifier))
            Details(clip, menu)
        }
    } else {
        Row(card, verticalAlignment = Alignment.CenterVertically) {
            Thumbnail(clip, Modifier.fillMaxWidth(0.35f).then(modifier))
            Spacer(Modifier.width(14.dp))
            Details(clip, menu)
        }
    }
}

@Composable
private fun Thumbnail(clip: Clip?, modifier: Modifier) {
    Box(modifier.aspectRatio(1.68f).clip(RoundedCornerShape(8.dp)).background(Panel)) {
        Crossfade(clip?.frame, Modifier.matchParentSize(), animationSpec = tween(320), label = "thumbnail") { frame ->
            if (frame != null) {
                Image(frame.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            } else {
                Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Color(0xFF3B3534), Panel))),
                    contentAlignment = Alignment.Center) {
                    if (clip != null && clip.width >= 3840) {
                        Text("4K", color = Muted, fontWeight = FontWeight.Black, fontSize = 21.sp)
                    } else {
                        Icon(Icons.Default.PlayArrow, null, tint = Muted)
                    }
                }
            }
        }
        if (clip != null && clip.durationMs > 0) {
            Text(clip.duration, Modifier.align(Alignment.BottomEnd).padding(6.dp)
                .background(Color(0xB0000000), RoundedCornerShape(5.dp)).padding(horizontal = 5.dp, vertical = 1.dp),
                fontSize = 11.sp, lineHeight = 15.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun Details(clip: Clip?, menu: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
            Text(clip?.name?.substringBeforeLast('.') ?: "Загрузка…", maxLines = 1, overflow = TextOverflow.Ellipsis,
                fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Text(clip?.size.orEmpty(), color = Muted, fontSize = 13.sp, maxLines = 1)
        }
        IconButton(onClick = menu) {
            Icon(Icons.Default.MoreVert, "Действия с видео", tint = Muted)
        }
    }
}
