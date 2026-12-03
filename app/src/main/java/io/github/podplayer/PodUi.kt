package io.github.podplayer

import android.view.HapticFeedbackConstants
import android.view.SoundEffectConstants
import android.view.View
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.atan2

private const val STEP_DEG = 22f

enum class Glyph { MENU, PREV, NEXT, PLAY }

@Composable
fun PodApp(vm: PodViewModel) {
    val m = vm.model
    val c = vm.color
    BackHandler(enabled = vm.stack.size > 1) { vm.menuBtn() }
    Column(
        Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0xFF3B3B41), Color(0xFF131316)))),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "‹", color = Color.White, fontSize = 34.sp,
                modifier = Modifier.clickable { vm.prevModel() }.padding(horizontal = 18.dp, vertical = 4.dp),
            )
            Column(
                Modifier.weight(1f).clickable { vm.nextColor() }.padding(6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(m.name, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Text("${m.year}, ${c.name} (tap to change color)", color = Color(0xFFA0A0A8), fontSize = 12.sp)
            }
            Text(
                "›", color = Color.White, fontSize = 34.sp,
                modifier = Modifier.clickable { vm.nextModel() }.padding(horizontal = 18.dp, vertical = 4.dp),
            )
        }
        BoxWithConstraints(
            Modifier.weight(1f).fillMaxWidth().padding(14.dp),
            contentAlignment = Alignment.Center,
        ) {
            val h = minOf(maxHeight, maxWidth / m.aspect)
            IpodBody(vm, m, c, h * m.aspect, h)
        }
    }
}

@Composable
private fun IpodBody(vm: PodViewModel, m: IpodModel, c: ModelColor, w: Dp, h: Dp) {
    val shape = RoundedCornerShape(w * (if (m.screen == null) 0.14f else 0.085f))
    val brush = if (m.metal) {
        Brush.horizontalGradient(
            listOf(
                lerp(c.body, Color.Black, 0.14f),
                lerp(c.body, Color.White, 0.28f),
                c.body,
                lerp(c.body, Color.Black, 0.18f),
            ),
        )
    } else {
        Brush.verticalGradient(
            listOf(lerp(c.body, Color.White, 0.2f), c.body, lerp(c.body, Color.Black, 0.1f)),
        )
    }
    Column(
        Modifier
            .size(w, h)
            .shadow(20.dp, shape)
            .clip(shape)
            .background(brush)
            .border(1.dp, Color.White.copy(alpha = 0.3f), shape)
            .padding(top = w * 0.07f, bottom = w * 0.05f),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val st = m.screen
        if (st != null) {
            Box(
                Modifier
                    .fillMaxWidth(m.screenW)
                    .weight(m.screenWeight)
                    .clip(RoundedCornerShape(w * 0.03f))
                    .background(Color(0xFF0B0B0C))
                    .padding(w * 0.014f),
            ) {
                LcdScreen(vm, st, Modifier.fillMaxSize().clip(RoundedCornerShape(w * 0.012f)))
            }
            Spacer(Modifier.height(w * 0.03f))
        } else {
            Box(
                Modifier
                    .size(w * 0.035f)
                    .clip(CircleShape)
                    .background(if (vm.isPlaying) Color(0xFF38D26B) else Color(0x66000000)),
            )
            Spacer(Modifier.height(w * 0.04f))
        }

        BoxWithConstraints(
            Modifier.fillMaxWidth().weight(if (st != null) 1f - m.screenWeight else 1f),
            contentAlignment = Alignment.Center,
        ) {
            val gap = w * 0.03f
            val rowH = if (m.layout == Layout.ROW) w * 0.11f else 0.dp
            val used = if (m.layout == Layout.ROW) rowH + gap else 0.dp
            val dia = minOf(w * m.wheelFrac, maxHeight - used)
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                when (m.layout) {
                    Layout.ROW -> {
                        Row(
                            Modifier.width(w * 0.74f).height(rowH),
                            horizontalArrangement = Arrangement.spacedBy(w * 0.025f),
                        ) {
                            PodButton(vm, c, Glyph.PREV, Modifier.weight(1f).fillMaxHeight()) { vm.prev() }
                            PodButton(vm, c, Glyph.PLAY, Modifier.weight(1f).fillMaxHeight()) { vm.playZone() }
                            PodButton(vm, c, Glyph.NEXT, Modifier.weight(1f).fillMaxHeight()) { vm.next() }
                            PodButton(vm, c, Glyph.MENU, Modifier.weight(1f).fillMaxHeight()) { vm.menuBtn() }
                        }
                        Spacer(Modifier.height(gap))
                        ClickWheel(vm, c, dia, zones = false)
                    }
                    Layout.RING -> {
                        Box(Modifier.size(dia)) {
                            val bd = dia * 0.21f
                            ClickWheel(vm, c, dia * 0.68f, zones = false, modifier = Modifier.align(Alignment.Center))
                            PodButton(vm, c, Glyph.MENU, Modifier.size(bd).align(Alignment.TopCenter)) { vm.menuBtn() }
                            PodButton(vm, c, Glyph.PREV, Modifier.size(bd).align(Alignment.CenterStart)) { vm.prev() }
                            PodButton(vm, c, Glyph.NEXT, Modifier.size(bd).align(Alignment.CenterEnd)) { vm.next() }
                            PodButton(vm, c, Glyph.PLAY, Modifier.size(bd).align(Alignment.BottomCenter)) { vm.playZone() }
                        }
                    }
                    Layout.WHEEL -> ClickWheel(vm, c, dia, zones = true)
                }
            }
        }
    }
}

@Composable
private fun ClickWheel(vm: PodViewModel, c: ModelColor, dia: Dp, zones: Boolean, modifier: Modifier = Modifier) {
    val view = LocalView.current
    val fs = with(LocalDensity.current) { (dia * 0.075f).toSp() }
    val wheelBrush = Brush.radialGradient(
        listOf(lerp(c.wheel, Color.White, 0.14f), c.wheel, lerp(c.wheel, Color.Black, 0.1f)),
    )
    Box(
        modifier
            .size(dia)
            .shadow(3.dp, CircleShape)
            .clip(CircleShape)
            .background(wheelBrush)
            .pointerInput(zones) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val ctr = Offset(size.width / 2f, size.height / 2f)
                    val r = size.width / 2f
                    val start = down.position
                    var last = angle(start - ctr)
                    var acc = 0f
                    var moved = false
                    while (true) {
                        val ev = awaitPointerEvent()
                        val ch = ev.changes.firstOrNull() ?: break
                        if (!ch.pressed) break
                        val pos = ch.position
                        val a = angle(pos - ctr)
                        var d = a - last
                        if (d > 180f) d -= 360f
                        if (d < -180f) d += 360f
                        last = a
                        if ((pos - start).getDistance() > viewConfiguration.touchSlop) moved = true
                        if (moved) {
                            ch.consume()
                            if ((pos - ctr).getDistance() > r * 0.25f) {
                                acc += d
                                while (acc >= STEP_DEG) {
                                    acc -= STEP_DEG
                                    fx(view, vm, tick = true)
                                    vm.rotate(1)
                                }
                                while (acc <= -STEP_DEG) {
                                    acc += STEP_DEG
                                    fx(view, vm, tick = true)
                                    vm.rotate(-1)
                                }
                            }
                        }
                    }
                    if (!moved) {
                        val rel = start - ctr
                        val dist = rel.getDistance()
                        if (dist < r * 0.4f) {
                            fx(view, vm)
                            vm.center()
                        } else if (zones && dist <= r) {
                            fx(view, vm)
                            val ang = angle(rel)
                            when {
                                ang >= -135f && ang < -45f -> vm.menuBtn()
                                ang >= -45f && ang < 45f -> vm.next()
                                ang >= 45f && ang < 135f -> vm.playZone()
                                else -> vm.prev()
                            }
                        }
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        if (zones) {
            Canvas(Modifier.fillMaxSize()) {
                val rr = size.minDimension / 2f
                val s = size.minDimension * 0.07f
                val cx = size.width / 2f
                val cy = size.height / 2f
                drawGlyph(Glyph.PREV, cx - rr * 0.76f, cy, s, c.glyph)
                drawGlyph(Glyph.NEXT, cx + rr * 0.76f, cy, s, c.glyph)
                drawGlyph(Glyph.PLAY, cx, cy + rr * 0.76f, s, c.glyph)
            }
            Text(
                "MENU",
                color = c.glyph,
                fontSize = fs,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.align(Alignment.TopCenter).padding(top = dia * 0.085f),
            )
        }
        Box(
            Modifier
                .size(dia * 0.4f)
                .clip(CircleShape)
                .background(Brush.radialGradient(listOf(lerp(c.center, Color.White, 0.18f), c.center)))
                .border(1.dp, Color.Black.copy(alpha = 0.1f), CircleShape),
        )
    }
}

@Composable
private fun PodButton(vm: PodViewModel, c: ModelColor, g: Glyph, modifier: Modifier, onClick: () -> Unit) {
    val view = LocalView.current
    val shape = RoundedCornerShape(50)
    val density = LocalDensity.current
    BoxWithConstraints(
        modifier
            .shadow(2.dp, shape)
            .clip(shape)
            .background(c.center)
            .clickable {
                fx(view, vm)
                onClick()
            },
        contentAlignment = Alignment.Center,
    ) {
        if (g == Glyph.MENU) {
            Text(
                "MENU",
                color = c.glyph,
                fontSize = with(density) { (maxHeight * 0.34f).toSp() },
                fontWeight = FontWeight.Bold,
            )
        } else {
            Canvas(Modifier.fillMaxSize()) {
                drawGlyph(g, size.width / 2f, size.height / 2f, size.height * 0.62f, c.glyph)
            }
        }
    }
}

private fun DrawScope.drawGlyph(g: Glyph, cx: Float, cy: Float, s: Float, color: Color) {
    val h = s * 0.6f
    fun tri(tipX: Float, dir: Float): Path = Path().apply {
        moveTo(tipX, cy)
        lineTo(tipX + dir * s * 0.5f, cy - h / 2f)
        lineTo(tipX + dir * s * 0.5f, cy + h / 2f)
        close()
    }
    when (g) {
        Glyph.PREV -> {
            val x0 = cx - s * 0.56f
            drawRect(color, Offset(x0, cy - h / 2f), Size(s * 0.12f, h))
            drawPath(tri(x0 + s * 0.12f, 1f), color)
            drawPath(tri(x0 + s * 0.12f + s * 0.5f, 1f), color)
        }
        Glyph.NEXT -> {
            val x0 = cx + s * 0.56f
            drawRect(color, Offset(x0 - s * 0.12f, cy - h / 2f), Size(s * 0.12f, h))
            drawPath(tri(x0 - s * 0.12f, -1f), color)
            drawPath(tri(x0 - s * 0.12f - s * 0.5f, -1f), color)
        }
        Glyph.PLAY -> {
            drawPath(tri(cx, -1f), color)
            drawRect(color, Offset(cx + s * 0.15f, cy - h / 2f), Size(s * 0.14f, h))
            drawRect(color, Offset(cx + s * 0.42f, cy - h / 2f), Size(s * 0.14f, h))
        }
        Glyph.MENU -> Unit
    }
}

private fun fx(view: View, vm: PodViewModel, tick: Boolean = false) {
    if (vm.clickSound) view.playSoundEffect(SoundEffectConstants.CLICK)
    view.performHapticFeedback(
        if (tick) HapticFeedbackConstants.CLOCK_TICK else HapticFeedbackConstants.VIRTUAL_KEY,
    )
}

private fun angle(o: Offset): Float =
    Math.toDegrees(atan2(o.y.toDouble(), o.x.toDouble())).toFloat()
