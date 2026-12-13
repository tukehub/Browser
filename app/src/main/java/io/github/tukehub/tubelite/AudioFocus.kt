package io.github.tukehub.tubelite

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager

/**
 * Plays nicely with other apps: when Instagram, Spotify, a call or anything
 * else starts sound, ArTube pauses. After a short interruption (a call, a
 * voice note, a navigation prompt) it carries on by itself; after a long one
 * (another app's music or video) it stays paused until you press play.
 */
object AudioFocus {
    private var manager: AudioManager? = null
    private var request: AudioFocusRequest? = null
    private var held = false
    /** True while ArTube is paused because another app took the sound. */
    @Volatile var pausedByOtherApp = false
        private set
    @Volatile var lastEvent = "none yet"
        private set

    private val listener = AudioManager.OnAudioFocusChangeListener { change ->
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS -> {
                lastEvent = "another app took the sound: paused"
                held = false
                pausedByOtherApp = false
                if (Player.playing) Player.command("pause")
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                if (Player.playing) {
                    lastEvent = "short interruption: paused, will resume"
                    pausedByOtherApp = true
                    Player.command("pause")
                }
            }
            AudioManager.AUDIOFOCUS_GAIN -> {
                if (pausedByOtherApp) {
                    lastEvent = "interruption over: resumed"
                    pausedByOtherApp = false
                    Player.command("play")
                }
            }
        }
    }

    private fun request(ctx: Context): AudioFocusRequest {
        manager = manager ?: ctx.applicationContext.getSystemService(AudioManager::class.java)
        return request ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                    .build()
            )
            .setWillPauseWhenDucked(true)
            .setOnAudioFocusChangeListener(listener)
            .build()
            .also { request = it }
    }

    /** Called whenever the video starts or stops. */
    fun onPlayState(ctx: Context, playing: Boolean, enabled: Boolean) {
        if (!enabled) { release(ctx); return }
        if (playing) {
            pausedByOtherApp = false
            if (!held) {
                val r = request(ctx)
                held = manager?.requestAudioFocus(r) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
            }
        } else if (!pausedByOtherApp) {
            // You paused it yourself: give the sound back to other apps.
            release(ctx)
        }
    }

    fun release(ctx: Context) {
        if (!held) return
        request(ctx).let { manager?.abandonAudioFocusRequest(it) }
        held = false
    }
}
