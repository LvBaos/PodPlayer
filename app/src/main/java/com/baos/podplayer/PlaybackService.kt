package com.baos.podplayer

import android.content.Intent
import android.media.audiofx.Equalizer
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.CommandButton
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture

/** Equalizer presets (same order as EQ_PRESETS): gain per band group, -1..1, spread over the device's bands. */
val EQ_PRESETS = listOf(
    "Off", "Bass Booster", "Bass Reducer", "Treble Booster", "Vocal Booster", "Rock",
    "Pop", "Jazz", "Classical", "Hip-Hop", "Electronic", "Loudness",
)

private val EQ_GAINS = arrayOf(
    floatArrayOf(0f, 0f, 0f, 0f, 0f),
    floatArrayOf(0.8f, 0.5f, 0f, 0f, 0f),
    floatArrayOf(-0.8f, -0.5f, 0f, 0f, 0f),
    floatArrayOf(0f, 0f, 0f, 0.5f, 0.8f),
    floatArrayOf(-0.3f, 0f, 0.5f, 0.5f, 0f),
    floatArrayOf(0.6f, 0.3f, -0.2f, 0.3f, 0.6f),
    floatArrayOf(-0.2f, 0.3f, 0.5f, 0.3f, -0.2f),
    floatArrayOf(0.3f, 0.2f, -0.3f, 0.2f, 0.4f),
    floatArrayOf(0.4f, 0.2f, -0.2f, 0.2f, 0.4f),
    floatArrayOf(0.7f, 0.4f, -0.1f, 0.1f, 0.3f),
    floatArrayOf(0.6f, 0.2f, -0.1f, 0.4f, 0.6f),
    floatArrayOf(0.7f, 0.1f, -0.1f, 0.1f, 0.7f),
)

/**
 * Owns the player so music keeps playing with the screen off / app in background.
 * The media notification (and Samsung/Pixel lock-screen media card) gets: seek bar, previous, play/pause, next, Stop.
 * Also applies the equalizer preset and the sleep timer (so they keep working when the UI is closed).
 */
@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null
    private var equalizer: Equalizer? = null
    private var eqPreset = 0
    private val handler = Handler(Looper.getMainLooper())
    private val sleepRunnable = Runnable { session?.player?.pause() }

    private val callback = object : MediaSession.Callback {
        override fun onConnect(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
        ): MediaSession.ConnectionResult {
            val commands = MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon()
                .add(SessionCommand(ACTION_STOP, Bundle.EMPTY))
                .add(SessionCommand(ACTION_EQ, Bundle.EMPTY))
                .add(SessionCommand(ACTION_SLEEP, Bundle.EMPTY))
                .build()
            return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                .setAvailableSessionCommands(commands)
                .build()
        }

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle,
        ): ListenableFuture<SessionResult> {
            when (customCommand.customAction) {
                ACTION_STOP -> {
                    session.player.stop()
                    session.player.clearMediaItems()
                }
                ACTION_EQ -> {
                    eqPreset = args.getInt("preset", 0).coerceIn(0, EQ_GAINS.size - 1)
                    applyEq()
                }
                ACTION_SLEEP -> {
                    val minutes = args.getInt("minutes", 0)
                    handler.removeCallbacks(sleepRunnable)
                    if (minutes > 0) handler.postDelayed(sleepRunnable, minutes * 60_000L)
                }
                else -> return Futures.immediateFuture(SessionResult(SessionResult.RESULT_ERROR_NOT_SUPPORTED))
            }
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }
    }

    override fun onCreate() {
        super.onCreate()
        val player = ExoPlayer.Builder(this)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .setUsage(C.USAGE_MEDIA)
                    .build(),
                true,
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()

        player.addListener(object : Player.Listener {
            override fun onAudioSessionIdChanged(audioSessionId: Int) {
                equalizer?.release()
                equalizer = null
                applyEq()
            }
        })

        val stopButton = CommandButton.Builder()
            .setDisplayName("Stop")
            .setIconResId(R.drawable.ic_stop)
            .setSessionCommand(SessionCommand(ACTION_STOP, Bundle.EMPTY))
            .build()

        session = MediaSession.Builder(this, player)
            .setCallback(callback)
            .setCustomLayout(ImmutableList.of(stopButton))
            .build()
        applyEq()
    }

    private fun applyEq() {
        val p = session?.player as? ExoPlayer ?: return
        val sid = p.audioSessionId
        if (sid == C.AUDIO_SESSION_ID_UNSET || sid == 0) return
        try {
            val eq = equalizer ?: Equalizer(0, sid).also { equalizer = it }
            if (eqPreset == 0) {
                eq.setEnabled(false)
                return
            }
            eq.setEnabled(true)
            val max = eq.bandLevelRange[1].toInt()
            val n = eq.numberOfBands.toInt()
            val gains = EQ_GAINS[eqPreset]
            for (b in 0 until n) {
                val pos = if (n <= 1) 0f else b * 4f / (n - 1)
                val lo = pos.toInt().coerceIn(0, 4)
                val hi = (lo + 1).coerceAtMost(4)
                val f = pos - lo
                val g = gains[lo] * (1f - f) + gains[hi] * f
                eq.setBandLevel(b.toShort(), (g * max * 0.8f).toInt().toShort())
            }
        } catch (e: Exception) {
            // device without equalizer support: ignore
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        val p = session?.player
        if (p == null || !p.playWhenReady || p.mediaItemCount == 0) stopSelf()
    }

    override fun onDestroy() {
        handler.removeCallbacks(sleepRunnable)
        equalizer?.release()
        equalizer = null
        session?.run {
            player.release()
            release()
        }
        session = null
        super.onDestroy()
    }

    companion object {
        const val ACTION_STOP = "com.baos.podplayer.STOP"
        const val ACTION_EQ = "com.baos.podplayer.EQ"
        const val ACTION_SLEEP = "com.baos.podplayer.SLEEP"
    }
}
