package com.baos.podplayer

import android.content.Context
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.os.SystemClock
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** Cover Flow tilt direction. If covers fan the wrong way on your device, flip the sign. */
private const val CF_TILT_SIGN = -1f

private val DARK_UI = ScreenStyle(
    bg = Color(0xFF0B0E13),
    fg = Color.White,
    headerBg = Color(0xFF28303B),
    selBg = Color(0xFF3B7DDD),
    selBg2 = Color(0xFF1B4FA8),
    selFg = Color.White,
    color = true,
)

private fun styleFor(p: Page, base: ScreenStyle): ScreenStyle = if (p.kind == Kind.COVER) DARK_UI else base

private fun fontFor(st: ScreenStyle): FontFamily = if (st.color) FontFamily.SansSerif else FontFamily.Monospace

/** The LCD inside the iPod: header bar + animated page body (menu / Cover Flow / Now Playing / About / Breakout). */
@Composable
fun LcdScreen(vm: PodViewModel, st0: ScreenStyle, modifier: Modifier = Modifier) {
    if (vm.scanning) {
        ScanningView(vm, modifier)
        return
    }
    val page = vm.stack.last()
    val stTop = styleFor(page, st0)
    BoxWithConstraints(modifier.background(stTop.bg)) {
        val rowH = maxHeight / 8.2f
        val fs = with(LocalDensity.current) { (rowH * 0.5f).toSp() }
        val rows = ((maxHeight - rowH) / rowH).toInt().coerceAtLeast(1)
        LaunchedEffect(rows) { vm.visibleRows = rows }
        Column(Modifier.fillMaxSize()) {
            Header(vm, stTop, vm.tr(page.title), rowH, fs, fontFor(stTop))
            AnimatedContent(
                targetState = page,
                modifier = Modifier.fillMaxSize(),
                transitionSpec = {
                    val ms = vm.animMs(260)
                    val d = vm.navDir
                    if (ms == 0) {
                        EnterTransition.None togetherWith ExitTransition.None
                    } else {
                        (slideInHorizontally(tween(ms)) { w -> d * w / 4 } + fadeIn(tween(ms))) togetherWith
                            (slideOutHorizontally(tween(ms)) { w -> -d * w / 4 } + fadeOut(tween(ms)))
                    }
                },
                label = "page",
            ) { p ->
                val sp = styleFor(p, st0)
                Box(Modifier.fillMaxSize().background(sp.bg)) {
                    PageBody(vm, p, sp, rows, rowH, fs, fontFor(sp))
                }
            }
        }
    }
}

@Composable
private fun PageBody(vm: PodViewModel, p: Page, st: ScreenStyle, rows: Int, rowH: Dp, fs: TextUnit, font: FontFamily) {
    val noMusic = p.needsMusic && vm.tracks.isEmpty()
    when (p.kind) {
        Kind.NOW -> NowPlayingView(vm, st, rowH, fs, font)
        Kind.COVER -> if (noMusic) SadView(vm, st, rowH, fs, font) else CoverFlowView(vm, p, st, rowH, fs)
        Kind.ABOUT -> AboutView(vm, st, rowH, fs, font)
        Kind.GAME -> BreakoutView(vm, st, rowH, fs, font)
        Kind.MENU -> if (noMusic) {
            SadView(vm, st, rowH, fs, font)
        } else {
            val pane = st.color && p.pane
            Row(Modifier.fillMaxSize()) {
                Box(Modifier.weight(if (pane) 0.56f else 1f).fillMaxHeight()) {
                    MenuView(vm, p, st, rows, rowH, fs, font)
                }
                if (pane) ArtPane(vm, Modifier.weight(0.44f).fillMaxHeight())
            }
        }
    }
}

// ---------------------------------------------------------------- header

@Composable
private fun Header(vm: PodViewModel, st: ScreenStyle, title: String, rowH: Dp, fs: TextUnit, font: FontFamily) {
    val ctx = LocalContext.current
    val battery = remember {
        val bm = ctx.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        (bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) / 100f).coerceIn(0.08f, 1f)
    }
    val bg = if (st.color) Brush.verticalGradient(listOf(Color.White, st.headerBg)) else SolidColor(st.headerBg)
    val darkHeader = st.bg.red < 0.2f && st.color
    val headerBg = if (darkHeader) Brush.verticalGradient(listOf(Color(0xFF3C4654), st.headerBg)) else bg
    val accent = if (st.color) Color(0xFF2D9CDB) else st.fg
    val batt = if (st.color) Color(0xFF3DDC57) else st.fg
    Box(Modifier.fillMaxWidth().height(rowH).background(headerBg).padding(horizontal = rowH * 0.35f)) {
        if (vm.now != null) PlayState(vm.isPlaying, accent, rowH, Modifier.align(Alignment.CenterEnd).padding(end = rowH * 1.1f))
        Crossfade(
            targetState = title,
            modifier = Modifier.align(Alignment.CenterStart).padding(end = rowH * 2.2f),
            animationSpec = tween(vm.animMs(180)),
            label = "title",
        ) { t ->
            Text(
                t,
                color = st.fg,
                fontSize = fs,
                fontFamily = font,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Battery(battery, batt, rowH, Modifier.align(Alignment.CenterEnd))
    }
    Box(Modifier.fillMaxWidth().height(1.dp).background(st.fg.copy(alpha = if (st.color) 0.25f else 1f)))
}

@Composable
private fun PlayState(playing: Boolean, color: Color, rowH: Dp, modifier: Modifier) {
    Canvas(modifier.size(rowH * 0.4f)) {
        if (playing) {
            val p = Path().apply {
                moveTo(0f, 0f)
                lineTo(size.width, size.height / 2f)
                lineTo(0f, size.height)
                close()
            }
            drawPath(p, color)
        } else {
            drawRect(color, Offset(0f, 0f), Size(size.width * 0.35f, size.height))
            drawRect(color, Offset(size.width * 0.65f, 0f), Size(size.width * 0.35f, size.height))
        }
    }
}

@Composable
private fun Battery(level: Float, color: Color, rowH: Dp, modifier: Modifier) {
    Canvas(modifier.size(rowH * 0.95f, rowH * 0.45f)) {
        val sw = size.height * 0.1f
        val bodyW = size.width * 0.9f
        drawRect(color, Offset.Zero, Size(bodyW, size.height), style = Stroke(sw))
        drawRect(color, Offset(sw * 2f, sw * 2f), Size((bodyW - sw * 4f) * level, size.height - sw * 4f))
        drawRect(color, Offset(bodyW, size.height * 0.3f), Size(size.width - bodyW, size.height * 0.4f))
    }
}

// ---------------------------------------------------------------- menu

@Composable
private fun MenuView(vm: PodViewModel, page: Page, st: ScreenStyle, rows: Int, rowH: Dp, fs: TextUnit, font: FontFamily) {
    val items = page.items
    val top = page.top
    val selBrush = if (st.color) Brush.verticalGradient(listOf(st.selBg, st.selBg2)) else SolidColor(st.selBg)
    // the highlight bar glides between rows
    val hl by animateFloatAsState((page.selected - top).toFloat(), tween(vm.animMs(110)), label = "highlight")
    Box(Modifier.fillMaxSize()) {
        if (items.isNotEmpty()) {
            Box(
                Modifier
                    .offset { IntOffset(0, (hl * rowH.toPx()).roundToInt()) }
                    .fillMaxWidth()
                    .height(rowH)
                    .background(selBrush),
            )
        }
        Column(Modifier.fillMaxWidth()) {
            for (i in top until minOf(items.size, top + rows)) {
                val item = items[i]
                val sel = i == page.selected
                val fg = if (sel) st.selFg else st.fg
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(rowH)
                        .padding(start = rowH * 0.35f, end = rowH * 0.5f),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        item.label,
                        color = fg,
                        fontSize = fs,
                        fontFamily = font,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    val v = item.value
                    val b = item.badge
                    if (b != null) {
                        Badge(b, rowH)
                    } else if (v != null) {
                        Text(v, color = fg, fontSize = fs, fontFamily = font, maxLines = 1)
                    } else if (item.chevron) {
                        Text("›", color = fg, fontSize = fs, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
        if (items.size > rows) {
            Canvas(Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(rowH * 0.18f)) {
                val th = size.height * rows / items.size
                val y = size.height * top / items.size
                drawRect(st.fg.copy(alpha = 0.35f), Offset(0f, y), Size(size.width, th))
            }
        }
    }
}

@Composable
private fun Badge(on: Boolean, rowH: Dp) {
    Canvas(Modifier.size(rowH * 0.62f)) {
        val s = size.minDimension
        if (on) {
            drawCircle(Color(0xFF2FB344), s / 2f)
            val p = Path().apply {
                moveTo(s * 0.25f, s * 0.52f)
                lineTo(s * 0.43f, s * 0.70f)
                lineTo(s * 0.76f, s * 0.32f)
            }
            drawPath(p, Color.White, style = Stroke(s * 0.12f))
        } else {
            drawRoundRect(Color(0xFF6B2D1E), cornerRadius = CornerRadius(s * 0.12f), size = Size(s, s))
            drawLine(Color(0xFFE8552E), Offset(s * 0.28f, s * 0.28f), Offset(s * 0.72f, s * 0.72f), strokeWidth = s * 0.12f)
            drawLine(Color(0xFFE8552E), Offset(s * 0.72f, s * 0.28f), Offset(s * 0.28f, s * 0.72f), strokeWidth = s * 0.12f)
        }
    }
}

/** Right-hand album art next to the main menu (iPod classic style). */
@Composable
private fun ArtPane(vm: PodViewModel, modifier: Modifier) {
    val id = vm.now?.mediaId?.takeIf { it >= 0L } ?: vm.tracks.firstOrNull()?.id
    Box(modifier.background(Color(0xFF15181D))) {
        Cover(id, Modifier.fillMaxSize())
    }
}

// ---------------------------------------------------------------- sad face (nothing to play)

@Composable
private fun SadView(vm: PodViewModel, st: ScreenStyle, rowH: Dp, fs: TextUnit, font: FontFamily) {
    Column(
        Modifier.fillMaxSize().padding(rowH * 0.3f),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Canvas(Modifier.size(rowH * 2.4f)) {
            val s = size.minDimension
            val sw = s * 0.06f
            drawRoundRect(
                st.fg,
                Offset(s * 0.12f, s * 0.04f),
                Size(s * 0.76f, s * 0.92f),
                CornerRadius(s * 0.14f),
                style = Stroke(sw),
            )
            for (cx in listOf(0.34f, 0.66f)) {
                drawLine(st.fg, Offset(s * (cx - 0.06f), s * 0.28f), Offset(s * (cx + 0.06f), s * 0.40f), strokeWidth = sw)
                drawLine(st.fg, Offset(s * (cx + 0.06f), s * 0.28f), Offset(s * (cx - 0.06f), s * 0.40f), strokeWidth = sw)
            }
            drawArc(
                color = st.fg,
                startAngle = 200f,
                sweepAngle = 140f,
                useCenter = false,
                topLeft = Offset(s * 0.30f, s * 0.60f),
                size = Size(s * 0.40f, s * 0.26f),
                style = Stroke(sw),
            )
        }
        Spacer(Modifier.height(rowH * 0.2f))
        Text(vm.tr("No music found"), color = st.fg, fontSize = fs, fontFamily = font, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        Text(
            vm.tr("Check Scan Folders and permission"),
            color = st.fg.copy(alpha = 0.7f),
            fontSize = fs * 0.75f,
            fontFamily = font,
            textAlign = TextAlign.Center,
        )
    }
}

// ---------------------------------------------------------------- about (+ storage)

private fun storage(): Pair<Long, Long> = try {
    val s = StatFs(Environment.getExternalStorageDirectory().path)
    Pair(s.totalBytes, s.availableBytes)
} catch (e: Exception) {
    Pair(0L, 0L)
}

private fun gb(bytes: Long): String = if (bytes <= 0L) "--" else "%.1f GB".format(bytes / 1_000_000_000.0)

@Composable
private fun AboutView(vm: PodViewModel, st: ScreenStyle, rowH: Dp, fs: TextUnit, font: FontFamily) {
    val info = remember { storage() }
    val total = info.first
    val free = info.second
    val used = if (total > 0L) ((total - free).toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0f
    val fill = if (st.color) st.selBg2 else st.fg
    val lines = listOf(
        "Songs" to vm.tracks.size.toString(),
        "Capacity" to gb(total),
        "Available" to gb(free),
        "Version" to APP_VERSION,
        "Model" to vm.model.name,
        "Device" to Build.MODEL,
    )
    Column(Modifier.fillMaxSize().padding(horizontal = rowH * 0.35f, vertical = rowH * 0.1f)) {
        for ((k, v) in lines) {
            Row(Modifier.fillMaxWidth().height(rowH * 0.9f), verticalAlignment = Alignment.CenterVertically) {
                Text(vm.tr(k), color = st.fg.copy(alpha = 0.65f), fontSize = fs * 0.9f, fontFamily = font)
                Spacer(Modifier.weight(1f))
                Text(v, color = st.fg, fontSize = fs * 0.9f, fontFamily = font, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (k == "Available") {
                Canvas(Modifier.fillMaxWidth().height(rowH * 0.28f)) {
                    drawRect(st.fg.copy(alpha = 0.22f), Offset.Zero, size)
                    drawRect(fill, Offset.Zero, Size(size.width * used, size.height))
                }
                Spacer(Modifier.height(rowH * 0.12f))
            }
        }
    }
}

// ---------------------------------------------------------------- scanning

@Composable
private fun ScanningView(vm: PodViewModel, modifier: Modifier) {
    BoxWithConstraints(
        modifier.background(Brush.verticalGradient(listOf(Color(0xFFA3AEBA), Color(0xFF6F7C8A)))),
        contentAlignment = Alignment.Center,
    ) {
        val u = maxHeight
        val fs = with(LocalDensity.current) { (u * 0.065f).toSp() }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Canvas(Modifier.size(u * 0.26f)) {
                val s = size.minDimension
                drawRoundRect(Color.White, Offset(s * 0.22f, s * 0.12f), Size(s * 0.5f, s * 0.78f), CornerRadius(s * 0.07f))
                drawRect(Color(0xFF8B97A4), Offset(s * 0.28f, s * 0.2f), Size(s * 0.38f, s * 0.3f))
                drawCircle(Color(0xFF8B97A4), s * 0.06f, Offset(s * 0.47f, s * 0.7f))
                drawLine(Color.White, Offset(s * 0.78f, s * 0.2f), Offset(s * 0.78f, s * 0.55f), strokeWidth = s * 0.04f)
                drawCircle(Color.White, s * 0.06f, Offset(s * 0.78f, s * 0.6f))
            }
            Spacer(Modifier.height(u * 0.04f))
            Text(vm.tr("Finding songs..."), color = Color.White, fontSize = fs)
            Spacer(Modifier.height(u * 0.05f))
            CircularProgressIndicator(modifier = Modifier.size(u * 0.1f), color = Color.White, strokeWidth = 2.dp)
        }
    }
}

// ---------------------------------------------------------------- cover flow

@Composable
private fun CoverFlowView(vm: PodViewModel, page: Page, st: ScreenStyle, rowH: Dp, fs: TextUnit) {
    val albums = vm.albums
    if (albums.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(vm.tr("No music found"), color = st.fg, fontSize = fs)
        }
        return
    }
    // a spring keeps its velocity when the wheel keeps turning, so fast scrolling stays fluid
    val k = vm.animMs(100) / 100f
    val spec: AnimationSpec<Float> = if (k <= 0f) snap() else spring(dampingRatio = 0.85f, stiffness = 700f / (k * k))
    val sel by animateFloatAsState(page.selected.toFloat(), spec, label = "coverflow")
    val center = page.selected.coerceIn(0, albums.lastIndex)
    val current = albums[center]
    Column(Modifier.fillMaxSize()) {
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
            val s = minOf(maxHeight * 0.66f, maxWidth * 0.40f)
            val lo = maxOf(0, center - 5)
            val hi = minOf(albums.lastIndex, center + 5)
            val order = (lo..hi).sortedByDescending { abs(it - sel) }
            for (i in order) {
                val off = i - sel
                val a = abs(off)
                val dir = if (off < 0f) -1f else 1f
                val shift = s * (dir * (minOf(a, 1f) * 0.77f + maxOf(a - 1f, 0f) * 0.2f))
                val tilt = CF_TILT_SIGN * dir * minOf(a, 1f) * 58f
                val trackId = albums[i].tracks.first().id
                Column(
                    Modifier
                        .padding(top = rowH * 0.25f)
                        .size(s, s * 1.35f)
                        .graphicsLayer {
                            translationX = shift.toPx()
                            rotationY = tilt
                            cameraDistance = 14f * density
                        },
                ) {
                    Cover(trackId, Modifier.size(s))
                    Box(Modifier.size(s, s * 0.35f)) {
                        Cover(trackId, Modifier.fillMaxSize().graphicsLayer { scaleY = -1f }, reflection = true)
                        Box(
                            Modifier.fillMaxSize()
                                .background(Brush.verticalGradient(listOf(st.bg.copy(alpha = 0.5f), st.bg))),
                        )
                    }
                }
            }
        }
        Column(
            Modifier.fillMaxWidth().padding(horizontal = rowH * 0.3f).padding(bottom = rowH * 0.2f),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                current.name, color = st.fg, fontSize = fs * 0.85f, fontWeight = FontWeight.Bold,
                maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
            )
            Text(
                current.artist, color = st.fg, fontSize = fs * 0.85f,
                maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
            )
        }
    }
}

/** Album art for a track (cached); grey music-note placeholder when there is none. */
@Composable
private fun Cover(trackId: Long?, modifier: Modifier = Modifier, reflection: Boolean = false) {
    val ctx = LocalContext.current
    val bmp by produceState<ImageBitmap?>(initialValue = null, key1 = trackId) {
        value = if (trackId == null) null else Art.load(ctx, trackId)
    }
    val b = bmp
    if (b != null) {
        Image(
            bitmap = b,
            contentDescription = null,
            modifier = modifier,
            contentScale = ContentScale.Crop,
            alignment = if (reflection) Alignment.BottomCenter else Alignment.Center,
        )
    } else if (reflection) {
        Box(modifier.background(Color(0xFFEFEFEF)))
    } else {
        NoteCover(modifier)
    }
}

@Composable
private fun NoteCover(modifier: Modifier) {
    Canvas(modifier.background(Color(0xFFEFEFEF))) {
        val u = size.minDimension
        val g = Color(0xFFBDBDBD)
        drawCircle(g, u * 0.10f, Offset(u * 0.36f, u * 0.68f))
        drawCircle(g, u * 0.10f, Offset(u * 0.66f, u * 0.62f))
        drawRect(g, Offset(u * 0.43f, u * 0.26f), Size(u * 0.045f, u * 0.42f))
        drawRect(g, Offset(u * 0.73f, u * 0.20f), Size(u * 0.045f, u * 0.42f))
        drawRect(g, Offset(u * 0.43f, u * 0.20f), Size(u * 0.345f, u * 0.10f))
    }
}

// ---------------------------------------------------------------- now playing

@Composable
private fun NowPlayingView(vm: PodViewModel, st: ScreenStyle, rowH: Dp, fs: TextUnit, font: FontFamily) {
    val np = vm.now
    if (np == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(vm.tr("No music playing"), color = st.fg, fontSize = fs, fontFamily = font)
        }
        return
    }
    val counter = if (vm.lang == "vi") "${np.index} / ${np.count}" else "${np.index} of ${np.count}"
    Column(Modifier.fillMaxSize().padding(horizontal = rowH * 0.35f, vertical = rowH * 0.15f)) {
        Text(counter, color = st.fg.copy(alpha = 0.7f), fontSize = fs * 0.8f, fontFamily = font)
        if (vm.npMode == NpMode.LYRICS) {
            LyricsView(vm, st, rowH, fs, font, Modifier.weight(1f).fillMaxWidth())
        } else {
            Row(Modifier.weight(1f).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                if (st.color) {
                    Cover(
                        np.mediaId,
                        Modifier.fillMaxHeight(0.9f).aspectRatio(1f).clip(RoundedCornerShape(2.dp)),
                    )
                    Spacer(Modifier.width(rowH * 0.3f))
                }
                Column(Modifier.weight(1f)) {
                    Text(np.title, color = st.fg, fontSize = fs, fontFamily = font, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(np.artist, color = st.fg, fontSize = fs * 0.9f, fontFamily = font, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(np.album, color = st.fg.copy(alpha = 0.75f), fontSize = fs * 0.9f, fontFamily = font, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        when {
            vm.npMode == NpMode.STARS -> StarsBar(vm, st, rowH, fs, font)
            vm.volumeVisible -> VolumeBar(vm, st, rowH, fs, font)
            else -> ProgressBar(vm, st, rowH, fs, font)
        }
    }
}

@Composable
private fun LyricsView(vm: PodViewModel, st: ScreenStyle, rowH: Dp, fs: TextUnit, font: FontFamily, modifier: Modifier) {
    val ly = vm.lyrics
    if (ly == null || ly.lines.isEmpty()) {
        Box(modifier, contentAlignment = Alignment.Center) {
            Text(vm.tr("No lyrics"), color = st.fg.copy(alpha = 0.7f), fontSize = fs, fontFamily = font)
        }
        return
    }
    val times = ly.times
    val active = if (times != null) ly.activeIndex(vm.positionMs) else -1
    val manual = SystemClock.uptimeMillis() < vm.lyricManualUntil
    val first = (if (manual || times == null) vm.lyricScroll else active - 1).coerceIn(0, ly.lines.lastIndex)
    BoxWithConstraints(modifier) {
        val lineH = rowH * 0.95f
        val count = (maxHeight / lineH).toInt().coerceAtLeast(1)
        Column(Modifier.fillMaxSize()) {
            for (i in first until minOf(ly.lines.size, first + count)) {
                val on = i == active
                Box(Modifier.fillMaxWidth().height(lineH), contentAlignment = Alignment.CenterStart) {
                    Text(
                        ly.lines[i],
                        color = if (on) st.fg else st.fg.copy(alpha = 0.55f),
                        fontSize = fs * 0.95f,
                        fontFamily = font,
                        fontWeight = if (on) FontWeight.Bold else FontWeight.Normal,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

private fun starPath(cx: Float, cy: Float, r: Float): Path {
    val p = Path()
    for (k in 0 until 10) {
        val ang = Math.toRadians((-90 + k * 36).toDouble())
        val rr = if (k % 2 == 0) r else r * 0.42f
        val x = cx + (rr * cos(ang)).toFloat()
        val y = cy + (rr * sin(ang)).toFloat()
        if (k == 0) p.moveTo(x, y) else p.lineTo(x, y)
    }
    p.close()
    return p
}

@Composable
private fun StarsBar(vm: PodViewModel, st: ScreenStyle, rowH: Dp, fs: TextUnit, font: FontFamily) {
    val r = vm.rating
    val on = if (st.color) Color(0xFFFFB300) else st.fg
    Canvas(Modifier.fillMaxWidth().height(rowH * 0.8f)) {
        val h = size.height
        val gap = h * 0.25f
        val totalW = 5f * h + 4f * gap
        val x0 = (size.width - totalW) / 2f
        for (i in 0 until 5) {
            val cx = x0 + i * (h + gap) + h / 2f
            val path = starPath(cx, h / 2f, h * 0.48f)
            if (i < r) {
                drawPath(path, on)
            } else {
                drawPath(path, st.fg.copy(alpha = 0.7f), style = Stroke(h * 0.06f))
            }
        }
    }
    Text(vm.tr("Rating"), color = st.fg, fontSize = fs * 0.8f, fontFamily = font)
}

@Composable
private fun ProgressBar(vm: PodViewModel, st: ScreenStyle, rowH: Dp, fs: TextUnit, font: FontFamily) {
    val dur = vm.durationMs.coerceAtLeast(1L)
    val pos = vm.positionMs.coerceIn(0L, dur)
    val target = pos.toFloat() / dur.toFloat()
    val frac by animateFloatAsState(target, tween(vm.animMs(400), easing = LinearEasing), label = "progress")
    val fill = if (st.color) st.selBg2 else st.fg
    Canvas(Modifier.fillMaxWidth().height(rowH * 0.5f)) {
        val barH = size.height * 0.45f
        val y = (size.height - barH) / 2f
        drawRect(st.fg.copy(alpha = 0.22f), Offset(0f, y), Size(size.width, barH))
        drawRect(fill, Offset(0f, y), Size(size.width * frac, barH))
        if (vm.npMode == NpMode.SCRUB) drawCircle(st.fg, size.height * 0.42f, Offset(size.width * frac, size.height / 2f))
    }
    Row(Modifier.fillMaxWidth()) {
        Text(fmt(pos), color = st.fg, fontSize = fs * 0.8f, fontFamily = font)
        Spacer(Modifier.weight(1f))
        Text("-" + fmt(dur - pos), color = st.fg, fontSize = fs * 0.8f, fontFamily = font)
    }
}

@Composable
private fun VolumeBar(vm: PodViewModel, st: ScreenStyle, rowH: Dp, fs: TextUnit, font: FontFamily) {
    val fill = if (st.color) st.selBg2 else st.fg
    val vol by animateFloatAsState(vm.volume, tween(vm.animMs(90)), label = "volume")
    Canvas(Modifier.fillMaxWidth().height(rowH * 0.5f)) {
        val barH = size.height * 0.45f
        val y = (size.height - barH) / 2f
        drawRect(st.fg.copy(alpha = 0.22f), Offset(0f, y), Size(size.width, barH))
        drawRect(fill, Offset(0f, y), Size(size.width * vol, barH))
    }
    Text(vm.tr("Volume"), color = st.fg, fontSize = fs * 0.8f, fontFamily = font)
}

private fun fmt(ms: Long): String {
    val s = (ms / 1000L).coerceAtLeast(0L)
    return "%d:%02d".format(s / 60L, s % 60L)
}
