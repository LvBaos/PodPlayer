package io.github.podplayer

import android.content.ContentUris
import android.content.Context
import android.os.BatteryManager
import android.os.Build
import android.provider.MediaStore
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import android.util.Size as ASize

/** The LCD inside the iPod: header bar + menu list or Now Playing. */
@Composable
fun LcdScreen(vm: PodViewModel, st: ScreenStyle, modifier: Modifier = Modifier) {
    val page = vm.stack.last()
    val font = if (st.color) FontFamily.SansSerif else FontFamily.Monospace
    BoxWithConstraints(modifier.background(st.bg)) {
        val rowH = maxHeight / 8.2f
        val fs = with(LocalDensity.current) { (rowH * 0.5f).toSp() }
        val rows = ((maxHeight - rowH) / rowH).toInt().coerceAtLeast(1)
        LaunchedEffect(rows) { vm.visibleRows = rows }
        Column(Modifier.fillMaxSize()) {
            Header(vm, st, if (page.kind == Kind.NOW) "Now Playing" else page.title, rowH, fs, font)
            if (page.kind == Kind.NOW) NowPlayingView(vm, st, rowH, fs, font)
            else MenuView(page, st, rows, rowH, fs, font)
        }
    }
}

@Composable
private fun Header(vm: PodViewModel, st: ScreenStyle, title: String, rowH: Dp, fs: TextUnit, font: FontFamily) {
    val ctx = LocalContext.current
    val battery = remember {
        val bm = ctx.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        (bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) / 100f).coerceIn(0.08f, 1f)
    }
    val bg = if (st.color) Brush.verticalGradient(listOf(Color.White, st.headerBg)) else SolidColor(st.headerBg)
    Box(Modifier.fillMaxWidth().height(rowH).background(bg).padding(horizontal = rowH * 0.35f)) {
        if (vm.now != null) PlayState(vm.isPlaying, st.fg, rowH, Modifier.align(Alignment.CenterStart))
        Text(
            title,
            color = st.fg,
            fontSize = fs,
            fontFamily = font,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.align(Alignment.Center).padding(horizontal = rowH * 1.1f),
        )
        Battery(battery, st.fg, rowH, Modifier.align(Alignment.CenterEnd))
    }
    Box(Modifier.fillMaxWidth().height(1.dp).background(st.fg.copy(alpha = if (st.color) 0.3f else 1f)))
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

@Composable
private fun MenuView(page: Page, st: ScreenStyle, rows: Int, rowH: Dp, fs: TextUnit, font: FontFamily) {
    val items = page.items
    val top = page.top
    val selBrush = if (st.color) Brush.verticalGradient(listOf(st.selBg, st.selBg2)) else SolidColor(st.selBg)
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxWidth()) {
            for (i in top until minOf(items.size, top + rows)) {
                val item = items[i]
                val sel = i == page.selected
                val fg = if (sel) st.selFg else st.fg
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(rowH)
                        .background(if (sel) selBrush else SolidColor(Color.Transparent))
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
                    if (v != null) {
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
private fun NowPlayingView(vm: PodViewModel, st: ScreenStyle, rowH: Dp, fs: TextUnit, font: FontFamily) {
    val np = vm.now
    if (np == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("No music playing", color = st.fg, fontSize = fs, fontFamily = font)
        }
        return
    }
    val ctx = LocalContext.current
    val art by produceState<ImageBitmap?>(initialValue = null, key1 = np.mediaId) {
        value = withContext(Dispatchers.IO) { loadArt(ctx, np.mediaId) }
    }
    Column(Modifier.fillMaxSize().padding(horizontal = rowH * 0.35f, vertical = rowH * 0.15f)) {
        Text("${np.index} of ${np.count}", color = st.fg.copy(alpha = 0.7f), fontSize = fs * 0.8f, fontFamily = font)
        Row(Modifier.weight(1f).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            val bmp = art
            if (st.color && bmp != null) {
                Image(
                    bitmap = bmp,
                    contentDescription = null,
                    modifier = Modifier.fillMaxHeight(0.9f).aspectRatio(1f).clip(RoundedCornerShape(2.dp)),
                )
                Spacer(Modifier.width(rowH * 0.3f))
            }
            Column(Modifier.weight(1f)) {
                Text(np.title, color = st.fg, fontSize = fs, fontFamily = font, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(np.artist, color = st.fg, fontSize = fs * 0.9f, fontFamily = font, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(np.album, color = st.fg.copy(alpha = 0.75f), fontSize = fs * 0.9f, fontFamily = font, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (vm.volumeVisible) VolumeBar(vm, st, rowH, fs, font) else ProgressBar(vm, st, rowH, fs, font)
    }
}

@Composable
private fun ProgressBar(vm: PodViewModel, st: ScreenStyle, rowH: Dp, fs: TextUnit, font: FontFamily) {
    val dur = vm.durationMs.coerceAtLeast(1L)
    val pos = vm.positionMs.coerceIn(0L, dur)
    val frac = pos.toFloat() / dur.toFloat()
    val fill = if (st.color) st.selBg2 else st.fg
    Canvas(Modifier.fillMaxWidth().height(rowH * 0.5f)) {
        val barH = size.height * 0.45f
        val y = (size.height - barH) / 2f
        drawRect(st.fg.copy(alpha = 0.22f), Offset(0f, y), Size(size.width, barH))
        drawRect(fill, Offset(0f, y), Size(size.width * frac, barH))
        if (vm.scrubbing) drawCircle(st.fg, size.height * 0.42f, Offset(size.width * frac, size.height / 2f))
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
    Canvas(Modifier.fillMaxWidth().height(rowH * 0.5f)) {
        val barH = size.height * 0.45f
        val y = (size.height - barH) / 2f
        drawRect(st.fg.copy(alpha = 0.22f), Offset(0f, y), Size(size.width, barH))
        drawRect(fill, Offset(0f, y), Size(size.width * vm.volume, barH))
    }
    Text("Volume", color = st.fg, fontSize = fs * 0.8f, fontFamily = font)
}

private fun fmt(ms: Long): String {
    val s = (ms / 1000L).coerceAtLeast(0L)
    return "%d:%02d".format(s / 60L, s % 60L)
}

private fun loadArt(ctx: Context, id: Long): ImageBitmap? {
    if (Build.VERSION.SDK_INT < 29 || id < 0L) return null
    return try {
        val uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)
        ctx.contentResolver.loadThumbnail(uri, ASize(320, 320), null).asImageBitmap()
    } catch (e: Exception) {
        null
    }
}
