package io.github.tukehub.tubelite

import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import org.mozilla.geckoview.MediaSession
import org.mozilla.geckoview.WebExtension

/** Lets the notification controls reach the video. */
object Player {
    /** Connection to the tweaks script on the current YouTube page. */
    var port: WebExtension.Port? = null

    /** The engine's own media controls, used when the script isn't connected. */
    var mediaSession: MediaSession? = null

    @Volatile var playing = false
    @Volatile var title = ""
    /** Where the video was (ms) when last reported, -1 if unknown. */
    @Volatile var positionMs = -1L
    @Volatile var durationMs = 0L
    @Volatile var rate = 1f
    /** SystemClock.elapsedRealtime() when positionMs was reported. */
    @Volatile var positionAt = 0L

    private val main = Handler(Looper.getMainLooper())

    /** command is one of: play, pause, toggle, seek (with ms), forward, back, next, prev */
    fun command(command: String, ms: Long? = null) {
        main.post {
            val p = port
            if (p != null) {
                try {
                    val msg = JSONObject().put("type", "cmd").put("cmd", command)
                    if (ms != null) msg.put("ms", ms)
                    p.postMessage(msg)
                    return@post
                } catch (e: Exception) {
                    port = null
                }
            }
            val engine = mediaSession ?: return@post
            when (command) {
                "play" -> engine.play()
                "pause" -> engine.pause()
                "toggle" -> if (playing) engine.pause() else engine.play()
                "seek" -> if (ms != null) engine.seekTo(ms / 1000.0, false)
                "next" -> engine.nextTrack()
                "prev" -> engine.previousTrack()
            }
        }
    }
}
