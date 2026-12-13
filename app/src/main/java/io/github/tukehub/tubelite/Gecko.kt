package io.github.tukehub.tubelite

import android.content.Context
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSessionSettings
import org.mozilla.geckoview.WebExtension

/**
 * The browser engine (GeckoView, the engine inside Firefox for Android).
 * One runtime and one tab for the whole app, kept outside the activity
 * so the video keeps playing when the screen goes away.
 */
object Gecko {
    const val EXTENSION_URI = "resource://android/assets/tubelite/"
    const val EXTENSION_ID = "tweaks@tubelite.tukehub.github.io"
    const val NATIVE_APP = "tubelite"

    /** The tab on screen. */
    var session: GeckoSession? = null
    /** On mobile YouTube: the tab still playing in ArTube's floating mini while you browse. */
    var miniSession: GeckoSession? = null
    var extension: WebExtension? = null
    /** Each tab's connection to its tweaks script. */
    val ports = HashMap<GeckoSession, WebExtension.Port>()

    fun runtime(context: Context): GeckoRuntime = GeckoRuntime.getDefault(context.applicationContext)

    /** percent 0 follows the phone's font size; otherwise a fixed size for page text. */
    fun applyTextSize(context: Context, percent: Int) {
        val settings = runtime(context).settings
        if (percent <= 0) {
            settings.setAutomaticFontSizeAdjustment(true)
        } else {
            settings.setAutomaticFontSizeAdjustment(false)
            settings.setFontSizeFactor(percent / 100f)
        }
    }

    fun newSession(context: Context, desktop: Boolean): GeckoSession {
        val settings = GeckoSessionSettings.Builder()
            .userAgentMode(userAgentMode(desktop))
            // Mobile viewport mode honours the page's viewport tag, which the
            // tweaks script sets to your chosen page width.
            .viewportMode(GeckoSessionSettings.VIEWPORT_MODE_MOBILE)
            .suspendMediaWhenInactive(false)
            .build()
        return GeckoSession(settings).also {
            it.open(runtime(context))
        }
    }

    fun userAgentMode(desktop: Boolean) =
        if (desktop) GeckoSessionSettings.USER_AGENT_MODE_DESKTOP else GeckoSessionSettings.USER_AGENT_MODE_MOBILE

    /** Hosts that stay inside the app: YouTube and Google's sign-in pages. Everything else opens in your browser. */
    fun isAllowedHost(host: String): Boolean {
        val h = host.lowercase()
        val bases = listOf(
            "youtube.com", "youtu.be", "youtube-nocookie.com", "google.com", "gstatic.com",
            "googleusercontent.com", "googleapis.com", "ggpht.com", "withgoogle.com"
        )
        if (bases.any { h == it || h.endsWith(".$it") }) return true
        // Country Google domains that sign-in passes through, like google.al or google.co.uk.
        return COUNTRY_GOOGLE.containsMatchIn(h)
    }

    private val COUNTRY_GOOGLE = Regex("(^|\\.)google\\.(com?\\.)?[a-z]{2,3}$")
}
