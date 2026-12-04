package io.github.podplayer

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool

/** Click-wheel sound effects (original samples in res/raw). SoundPool never steals audio focus, so music keeps playing. */
class Sfx(ctx: Context) {
    private val pool = SoundPool.Builder()
        .setMaxStreams(4)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build(),
        )
        .build()
    private val tickId = pool.load(ctx, R.raw.tick, 1)
    private val clickId = pool.load(ctx, R.raw.click, 1)

    fun tick() {
        pool.play(tickId, 0.8f, 0.8f, 1, 0, 1f)
    }

    fun click() {
        pool.play(clickId, 1f, 1f, 1, 0, 1f)
    }

    fun release() {
        pool.release()
    }
}
