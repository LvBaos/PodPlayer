package com.baos.podplayer

import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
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
import kotlin.math.atan2

private const val STEP_DEG = 22f
private const val HOLD_MS = 1500L

enum class Glyph { MENU, PREV, NEXT, PLAY }

/** Whole screen = just the iPod. Model / color / animation are chosen from Settings inside the iPod menu. */
@Composable
fun PodApp(vm: PodViewModel) {
    BackHandler(enabled = vm.stack.size > 1) { vm.menuBtn() }
    Crossfade(
        targetState = vm.modelIndex * 16 + vm.colorIndex,
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0xFF3B3B41), Color(0xFF131316)))),
        animationSpec = tween(vm.animMs(350)),
        label = "body",
    ) { key ->
        val m = MODELS[(key / 16).coerceIn(0, MODELS.lastIndex)]
        val c = m.colors[(key % 16).coerceIn(0, m.colors.lastIndex)]
        BoxWithConstraints(
            Modifier.fillMaxSize().padding(14.dp),
            contentAlignment = Alignment.Center,
        ) {
            val h = minOf(maxHeight, maxWidth / m.aspect)
            IpodBody(vm, m, c, h * m.aspect, h)
        }
    }
}

/** Brushed-metal look: dark edges and one bright vertical streak at about a third of the width. */
private fun metalBrush(base: Color): Brush {
    val dark = base.red + base.green + base.blue < 0.9f
    val hi = if (dark) 0.34f else 0.30f
    return Brush.horizontalGradient(
        0.00f to lerp(base, Color.Black, 0.30f),
        0.10f to base,
        0.22f to lerp(base, Color.White, hi * 0.35f),
        0.36f to lerp(base, Color.White, hi),
        0.47f to lerp(base, Color.White, hi * 0.2f),
        0.64f to base,
        0.80f to lerp(base, Color.White, hi * 0.15f),
        1.00f to lerp(base, Color.Black, 0.30f),
    )
}

@Composable
private fun IpodBody(vm: PodViewModel, m: IpodModel, c: ModelColor, w: Dp, h: Dp) {
    val shape = RoundedCornerShape(w * 0.085f)
    val brush = if (m.metal) {
        metalBrush(c.body)
    } else {
        Brush.verticalGradient(
            listOf(lerp(c.body, Color.White, 0.2f), c.body, lerp(c.body, Color.Black, 0.1f)),
        )
    }
    Box(
        Modifier
            .size(w, h)
            .shadow(20.dp, shape)
            .clip(shape)
            .background(brush)
            .background(
                Brush.verticalGradient(
                    listOf(Color.White.copy(alpha = 0.07f), Color.Transparent, Color.Black.copy(alpha = 0.14f)),
                ),
            )
            .border(1.dp, Color.White.copy(alpha = if (m.metal) 0.22f else 0.3f), shape),
    ) {
        Column(
            Modifier.fillMaxSize().padding(top = w * 0.07f, bottom = w * 0.05f),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                Modifier
                    .fillMaxWidth(m.screenW)
                    .weight(m.screenWeight)
                    .clip(RoundedCornerShape(w * 0.03f))
                    .background(Color(0xFF0B0B0C))
                    .padding(w * 0.014f),
            ) {
                LcdScreen(vm, m.screen, Modifier.fillMaxSize().clip(RoundedCornerShape(w * 0.012f)))
            }
            Spacer(Modifier.height(w * 0.03f))

            BoxWithConstraints(
                Modifier.fillMaxWidth().weight(1f - m.screenWeight),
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
        HoldSwitch(vm, w, Modifier.align(Alignment.TopEnd).padding(top = w * 0.002f, end = w * 0.08f))
    }
}

/** Slide switch on the top edge (like the real HOLD switch): locks the wheel and buttons, shows orange when locked. */
@Composable
private fun HoldSwitch(vm: PodViewModel, w: Dp, modifier: Modifier) {
    val view = LocalView.current
    val tw = w * 0.15f
    val th = w * 0.036f
    Box(
        modifier
            .size(tw, th * 1.8f)
            .clickable {
                view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                vm.toggleLock()
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(tw, th)
                .clip(RoundedCornerShape(50))
                .background(if (vm.locked) Color(0xFFE8801A) else Color.Black.copy(alpha = 0.45f)),
        ) {
            Box(
                Modifier
                    .align(if (vm.locked) Alignment.CenterEnd else Alignment.CenterStart)
                    .padding(horizontal = th * 0.1f)
                    .size(th * 0.8f)
                    .clip(CircleShape)
                    .background(Color(0xFFD9D9DC)),
            )
        }
    }
}

@Composable
private fun ClickWheel(vm: PodViewModel, c: ModelColor, dia: Dp, zones: Boolean, modifier: Modifier = Modifier) {
    val view = LocalView.current
    val fs = with(LocalDensity.current) { (dia * 0.088f).toSp() }
    val wheelBrush = Brush.radialGradient(
        listOf(lerp(c.wheel, Color.White, 0.07f), c.wheel, lerp(c.wheel, Color.Black, 0.16f)),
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
                    if (vm.locked) {
                        waitForUpOrCancellation()
                        return@awaitEachGesture
                    }
                    val ctr = Offset(size.width / 2f, size.height / 2f)
                    val r = size.width / 2f
                    val start = down.position
                    var last = angle(start - ctr)
                    var acc = 0f
                    var moved = false
                    var held = false
                    // secrets on the About page: hold center = Breakout, hold MENU = credits
                    val rel0 = start - ctr
                    val dist0 = rel0.getDistance()
                    val ang0 = angle(rel0)
                    val inCenter = dist0 < r * 0.4f
                    val inMenuZone = zones && !inCenter && dist0 <= r && ang0 >= -135f && ang0 < -45f
                    val holdKind = when {
                        inCenter && vm.canHold() -> 1
                        inMenuZone && vm.canHoldMenu() -> 2
                        else -> 0
                    }
                    val canHold = holdKind != 0
                    val deadline = down.uptimeMillis + HOLD_MS
                    while (true) {
                        val ev = if (canHold && !held && !moved) {
                            val left = deadline - SystemClock.uptimeMillis()
                            if (left <= 0L) null else withTimeoutOrNull(left) { awaitPointerEvent() }
                        } else {
                            awaitPointerEvent()
                        }
                        if (ev == null) {
                            held = true
                            view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                            if (holdKind == 1) vm.centerHold() else vm.menuHold()
                            continue
                        }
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
                    if (!moved && !held) {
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
                val s = size.minDimension * 0.08f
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
                fontWeight = FontWeight.Medium,
                modifier = Modifier.align(Alignment.TopCenter).padding(top = dia * 0.085f),
            )
        }
        Box(
            Modifier
                .size(dia * 0.4f)
                .clip(CircleShape)
                .background(
                    Brush.radialGradient(
                        listOf(lerp(c.center, Color.White, 0.2f), c.center, lerp(c.center, Color.Black, 0.25f)),
                    ),
                )
                .border(1.dp, Color.Black.copy(alpha = 0.3f), CircleShape),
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
            .tapOrHold(
                canHold = { g == Glyph.MENU && vm.canHoldMenu() },
                onHold = {
                    if (!vm.locked) {
                        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                        vm.menuHold()
                    }
                },
                onTap = {
                    if (!vm.locked) {
                        fx(view, vm)
                        onClick()
                    }
                },
            ),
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

/** Tap = onTap; holding for HOLD_MS (when canHold()) = onHold instead. */
private fun Modifier.tapOrHold(canHold: () -> Boolean, onHold: () -> Unit, onTap: () -> Unit): Modifier =
    this.pointerInput(Unit) {
        awaitEachGesture {
            awaitFirstDown()
            if (canHold()) {
                var released = false
                val up = withTimeoutOrNull(HOLD_MS) {
                    val u = waitForUpOrCancellation()
                    released = true
                    u
                }
                if (!released) {
                    onHold()
                    waitForUpOrCancellation()
                } else if (up != null) {
                    onTap()
                }
            } else {
                val up = waitForUpOrCancellation()
                if (up != null) onTap()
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
    if (vm.clickSound) {
        if (tick) vm.sfx.tick() else vm.sfx.click()
    }
    view.performHapticFeedback(
        if (tick) HapticFeedbackConstants.CLOCK_TICK else HapticFeedbackConstants.VIRTUAL_KEY,
    )
}

private fun angle(o: Offset): Float =
    Math.toDegrees(atan2(o.y.toDouble(), o.x.toDouble())).toFloat()
