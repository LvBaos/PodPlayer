package com.baos.podplayer

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

enum class GameState { READY, PLAYING, PAUSED, WON, LOST }

/** Breakout in a 100 x 75 world. The click wheel moves the paddle, center button launches / pauses. */
class BreakoutGame {
    companion object {
        val W = 100f
        val H = 75f
        val COLS = 8
        val ROWS = 5
        val PADDLE_W = 16f
        val PADDLE_Y = 69f
        val PADDLE_H = 2.2f
        val BALL = 1.3f
        val BRICK_W = 11f
        val BRICK_H = 4f
        val GAP = 1.1f
        val X0 = 2.15f
        val Y0 = 9f
    }

    val bricks = mutableStateListOf<Boolean>().apply { repeat(COLS * ROWS) { add(true) } }
    var paddleX by mutableFloatStateOf(W / 2f)
    var ballX by mutableFloatStateOf(W / 2f)
    var ballY by mutableFloatStateOf(PADDLE_Y - BALL - 0.1f)
    var vx = 0f
    var vy = 0f
    var score by mutableIntStateOf(0)
    var lives by mutableIntStateOf(3)
    var state by mutableStateOf(GameState.READY)
    private var broken = 0

    fun reset() {
        for (i in bricks.indices) bricks[i] = true
        score = 0
        lives = 3
        broken = 0
        paddleX = W / 2f
        state = GameState.READY
        stickBall()
    }

    private fun stickBall() {
        ballX = paddleX
        ballY = PADDLE_Y - BALL - 0.1f
        vx = 0f
        vy = 0f
    }

    /** One wheel tick = 4.5 world units. */
    fun move(ticks: Int) {
        paddleX = (paddleX + ticks * 4.5f).coerceIn(PADDLE_W / 2f, W - PADDLE_W / 2f)
        if (state == GameState.READY) ballX = paddleX
    }

    fun action() {
        when (state) {
            GameState.READY -> {
                vx = 14f
                vy = -38f
                state = GameState.PLAYING
            }
            GameState.PLAYING -> state = GameState.PAUSED
            GameState.PAUSED -> state = GameState.PLAYING
            GameState.WON -> reset()
            GameState.LOST -> reset()
        }
    }

    fun step(dt: Float) {
        if (state != GameState.PLAYING) return
        val speed = min(40f + broken * 0.7f, 78f)
        val len = sqrt(vx * vx + vy * vy)
        if (len > 0.001f) {
            vx = vx / len * speed
            vy = vy / len * speed
        }
        var nx = ballX + vx * dt
        var ny = ballY + vy * dt

        if (nx < BALL) {
            nx = BALL
            vx = abs(vx)
        }
        if (nx > W - BALL) {
            nx = W - BALL
            vx = -abs(vx)
        }
        if (ny < BALL) {
            ny = BALL
            vy = abs(vy)
        }

        // paddle
        if (vy > 0f && ny + BALL >= PADDLE_Y && ballY + BALL <= PADDLE_Y + 1.5f &&
            nx >= paddleX - PADDLE_W / 2f - BALL && nx <= paddleX + PADDLE_W / 2f + BALL
        ) {
            ny = PADDLE_Y - BALL
            val hit = ((nx - paddleX) / (PADDLE_W / 2f)).coerceIn(-1f, 1f)
            vx = hit * speed * 0.85f
            vy = -sqrt(max(speed * speed - vx * vx, 100f))
        }

        // bricks (first hit only)
        hit@ for (r in 0 until ROWS) {
            for (c in 0 until COLS) {
                val i = r * COLS + c
                if (!bricks[i]) continue
                val left = X0 + c * (BRICK_W + GAP)
                val top = Y0 + r * (BRICK_H + GAP)
                if (nx + BALL > left && nx - BALL < left + BRICK_W &&
                    ny + BALL > top && ny - BALL < top + BRICK_H
                ) {
                    bricks[i] = false
                    score += 10 * (ROWS - r)
                    broken += 1
                    val cameFromSide = ballY + BALL > top && ballY - BALL < top + BRICK_H
                    if (cameFromSide) vx = -vx else vy = -vy
                    break@hit
                }
            }
        }
        if (broken >= COLS * ROWS) {
            state = GameState.WON
        }

        ballX = nx
        ballY = ny

        if (ny - BALL > H) {
            lives -= 1
            if (lives <= 0) {
                state = GameState.LOST
            } else {
                state = GameState.READY
                stickBall()
            }
        }
    }
}

@Composable
fun BreakoutView(vm: PodViewModel, st: ScreenStyle, rowH: Dp, fs: TextUnit, font: FontFamily) {
    val g = vm.game
    LaunchedEffect(g) {
        var last = withFrameNanos { it }
        while (true) {
            val t = withFrameNanos { it }
            g.step(((t - last) / 1_000_000_000f).coerceAtMost(0.033f))
            last = t
        }
    }
    val palette = listOf(
        Color(0xFFE53935), Color(0xFFFB8C00), Color(0xFFFDD835), Color(0xFF43A047), Color(0xFF1E88E5),
    )
    Box(Modifier.fillMaxSize()) {
        Canvas(Modifier.fillMaxSize()) {
            val sc = min(size.width / BreakoutGame.W, size.height / BreakoutGame.H)
            val ox = (size.width - BreakoutGame.W * sc) / 2f
            val oy = (size.height - BreakoutGame.H * sc) / 2f
            for (r in 0 until BreakoutGame.ROWS) {
                for (c in 0 until BreakoutGame.COLS) {
                    if (!g.bricks[r * BreakoutGame.COLS + c]) continue
                    val left = BreakoutGame.X0 + c * (BreakoutGame.BRICK_W + BreakoutGame.GAP)
                    val top = BreakoutGame.Y0 + r * (BreakoutGame.BRICK_H + BreakoutGame.GAP)
                    val col = if (st.color) palette[r] else st.fg.copy(alpha = 0.35f + 0.13f * r)
                    drawRect(
                        col,
                        Offset(ox + left * sc, oy + top * sc),
                        Size(BreakoutGame.BRICK_W * sc, BreakoutGame.BRICK_H * sc),
                    )
                }
            }
            drawRect(
                st.fg,
                Offset(ox + (g.paddleX - BreakoutGame.PADDLE_W / 2f) * sc, oy + BreakoutGame.PADDLE_Y * sc),
                Size(BreakoutGame.PADDLE_W * sc, BreakoutGame.PADDLE_H * sc),
            )
            drawCircle(st.fg, BreakoutGame.BALL * sc, Offset(ox + g.ballX * sc, oy + g.ballY * sc))
        }
        Text(
            "${vm.tr("Score")} ${g.score}   ${vm.tr("Lives")} ${g.lives}",
            color = st.fg,
            fontSize = fs * 0.75f,
            fontFamily = font,
            modifier = Modifier.align(Alignment.TopStart).padding(start = rowH * 0.2f),
        )
        val msg = when (g.state) {
            GameState.READY -> vm.tr("Click to start")
            GameState.PAUSED -> vm.tr("Paused")
            GameState.WON -> vm.tr("You win! Click")
            GameState.LOST -> vm.tr("Game over. Click")
            GameState.PLAYING -> ""
        }
        if (msg.isNotEmpty()) {
            Text(
                msg,
                color = st.fg,
                fontSize = fs,
                fontFamily = font,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.align(Alignment.Center),
            )
        }
    }
}
