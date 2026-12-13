package io.github.tukehub.tubelite

import android.webkit.WebView
import java.lang.ref.WeakReference

/** Lets the notification controls reach the page. */
object Player {
    private var web: WeakReference<WebView>? = null

    fun attach(view: WebView) {
        web = WeakReference(view)
    }

    fun detach() {
        web = null
    }

    /** command is one of: play, pause, toggle */
    fun command(command: String) {
        val view = web?.get() ?: return
        view.post {
            view.evaluateJavascript("window.__tubeLiteCmd && window.__tubeLiteCmd('$command')", null)
        }
    }
}
