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

    private val main = Handler(Looper.getMainLooper())

    /** command is one of: play, pause, toggle */
    fun command(command: String) {
        main.post {
            val p = port
            if (p != null) {
                try {
                    p.postMessage(JSONObject().put("type", "cmd").put("cmd", command))
                    return@post
                } catch (e: Exception) {
                    port = null
                }
            }
            val ms = mediaSession ?: return@post
            when (command) {
                "play" -> ms.play()
                "pause" -> ms.pause()
                "toggle" -> if (playing) ms.pause() else ms.play()
            }
        }
    }
}
