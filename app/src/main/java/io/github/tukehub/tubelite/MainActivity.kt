package io.github.tukehub.tubelite

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageButton
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import org.json.JSONObject
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoView
import org.mozilla.geckoview.MediaSession
import org.mozilla.geckoview.WebExtension

class MainActivity : Activity() {

    private lateinit var prefs: Prefs
    private lateinit var root: FrameLayout
    private lateinit var geckoView: GeckoView
    private lateinit var gear: ImageButton
    private lateinit var session: GeckoSession

    private var fullscreen = false
    private var canGoBack = false
    private var appliedVersion = -1

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        appliedVersion = prefs.version

        root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        geckoView = GeckoView(this)
        root.addView(geckoView, FrameLayout.LayoutParams(MATCH, MATCH))
        gear = makeSettingsButton()
        root.addView(gear)
        setContentView(root)
        watchInsets()
        hideSystemBars()
        updateGear()

        val existing = Gecko.session
        session = existing ?: Gecko.newSession(this, prefs.desktopMode)
        attachDelegates(session)
        geckoView.setSession(session)

        val firstUrl = if (intent?.action == ACTION_SIGN_IN) SIGN_IN_URL else START_URL
        installTweaks(if (existing == null) firstUrl else null)

        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
        if (existing != null) handleIntent(intent)
    }

    /** Installs the built-in tweaks add-on, then loads YouTube so the tweaks run from the first page. */
    private fun installTweaks(firstUrl: String?) {
        val ready = { ext: WebExtension? ->
            if (ext != null) {
                Gecko.extension = ext
                session.webExtensionController.setMessageDelegate(ext, messageDelegate, Gecko.NATIVE_APP)
                Diag.extension = "installed (${ext.id})"
            }
            if (firstUrl != null) session.loadUri(firstUrl)
        }
        val known = Gecko.extension
        if (known != null) {
            ready(known)
            return
        }
        Gecko.runtime(this).webExtensionController
            .ensureBuiltIn(Gecko.EXTENSION_URI, Gecko.EXTENSION_ID)
            .accept({ ext -> ready(ext) }, { e ->
                Diag.extension = "failed: ${e?.message}"
                if (firstUrl != null) session.loadUri(firstUrl)
            })
    }

    private fun attachDelegates(s: GeckoSession) {
        s.navigationDelegate = navigationDelegate
        s.contentDelegate = contentDelegate
        s.progressDelegate = progressDelegate
        s.permissionDelegate = permissionDelegate
        s.mediaSessionDelegate = mediaDelegate
        Gecko.extension?.let { s.webExtensionController.setMessageDelegate(it, messageDelegate, Gecko.NATIVE_APP) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        when (intent?.action) {
            ACTION_SIGN_IN -> session.loadUri(SIGN_IN_URL)
            ACTION_HOME -> session.loadUri(START_URL)
        }
    }

    override fun onResume() {
        super.onResume()
        // Coming back from the settings screen: apply changes and reload.
        if (prefs.version != appliedVersion) {
            appliedVersion = prefs.version
            updateGear()
            hideSystemBars()
            session.settings.userAgentMode = Gecko.userAgentMode(prefs.desktopMode)
            session.reload()
        }
    }

    override fun onPause() {
        super.onPause()
        // The engine keeps playing on its own; the notification keeps Android from killing the app.
        if (prefs.backgroundPlay && Player.playing) startPlaybackService(true, Player.title)
    }

    private fun onPlayState(isPlaying: Boolean, title: String?) {
        Player.playing = isPlaying
        if (!title.isNullOrBlank()) Player.title = title
        Diag.lastPlayState = if (isPlaying) "playing" else "paused"
        AudioFocus.onPlayState(this, isPlaying, prefs.pauseForOtherAudio)
        if (prefs.backgroundPlay) startPlaybackService(isPlaying, Player.title)
    }

    // --- Engine callbacks ---------------------------------------------------

    private val portDelegate = object : WebExtension.PortDelegate {
        override fun onPortMessage(message: Any, port: WebExtension.Port) {
            val msg = message as? JSONObject ?: return
            when (msg.optString("type")) {
                "hello" -> Diag.scriptHost = msg.optString("host", "?")
                "state" -> {
                    if (msg.has("positionMs")) {
                        Player.positionMs = msg.optLong("positionMs", -1L)
                        Player.durationMs = msg.optLong("durationMs", 0L)
                        Player.rate = msg.optDouble("rate", 1.0).toFloat()
                        Player.positionAt = android.os.SystemClock.elapsedRealtime()
                    }
                    onPlayState(msg.optBoolean("playing"), msg.optString("title"))
                }
                "touch" -> Diag.videoTouches = msg.optInt("count", Diag.videoTouches)
                "swipe" -> Diag.lastSwipe = "${msg.optString("dir")}: ${msg.optString("result")}"
            }
        }

        override fun onDisconnect(port: WebExtension.Port) {
            if (Player.port === port) {
                Player.port = null
                Diag.port = "disconnected"
            }
        }
    }

    private val messageDelegate = object : WebExtension.MessageDelegate {
        override fun onConnect(port: WebExtension.Port) {
            Player.port = port
            Diag.port = "connected"
            port.setDelegate(portDelegate)
            port.postMessage(JSONObject().put("type", "config").put("cfg", JSONObject(prefs.toJson())))
        }
    }

    private val navigationDelegate = object : GeckoSession.NavigationDelegate {
        override fun onLoadRequest(
            session: GeckoSession,
            request: GeckoSession.NavigationDelegate.LoadRequest
        ): GeckoResult<AllowOrDeny>? {
            val uri = Uri.parse(request.uri)
            val scheme = uri.scheme?.lowercase()
            if (scheme != "http" && scheme != "https") {
                return if (scheme in INTERNAL_SCHEMES) GeckoResult.allow() else {
                    openOutside(uri); GeckoResult.deny()
                }
            }
            val host = uri.host ?: return GeckoResult.allow()
            if (Gecko.isAllowedHost(host)) return GeckoResult.allow()
            openOutside(uri)
            return GeckoResult.deny()
        }

        override fun onNewSession(session: GeckoSession, uri: String): GeckoResult<GeckoSession>? {
            // Links that want a new tab: YouTube and Google open here, the rest in your browser.
            val parsed = Uri.parse(uri)
            if (Gecko.isAllowedHost(parsed.host ?: "")) session.loadUri(uri) else openOutside(parsed)
            return null
        }

        override fun onCanGoBack(session: GeckoSession, canGoBack: Boolean) {
            this@MainActivity.canGoBack = canGoBack
        }
    }

    private val progressDelegate = object : GeckoSession.ProgressDelegate {
        override fun onPageStart(session: GeckoSession, url: String) {
            Diag.pageUrl = url
        }
    }

    private val contentDelegate = object : GeckoSession.ContentDelegate {
        override fun onFullScreen(session: GeckoSession, fullScreen: Boolean) {
            fullscreen = fullScreen
            requestedOrientation = if (fullScreen) {
                ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            } else {
                ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
            updateGear()
            hideSystemBars()
        }
    }

    private val permissionDelegate = object : GeckoSession.PermissionDelegate {
        override fun onContentPermissionRequest(
            session: GeckoSession,
            perm: GeckoSession.PermissionDelegate.ContentPermission
        ): GeckoResult<Int>? {
            val allow = when (perm.permission) {
                GeckoSession.PermissionDelegate.PERMISSION_AUTOPLAY_AUDIBLE,
                GeckoSession.PermissionDelegate.PERMISSION_AUTOPLAY_INAUDIBLE -> true
                // Google sign-in may ask for cookie access across its own sites.
                GeckoSession.PermissionDelegate.PERMISSION_STORAGE_ACCESS ->
                    Gecko.isAllowedHost(Uri.parse(perm.uri).host ?: "")
                else -> false
            }
            return GeckoResult.fromValue(
                if (allow) GeckoSession.PermissionDelegate.ContentPermission.VALUE_ALLOW
                else GeckoSession.PermissionDelegate.ContentPermission.VALUE_DENY
            )
        }
    }

    private val mediaDelegate = object : MediaSession.Delegate {
        override fun onActivated(session: GeckoSession, mediaSession: MediaSession) {
            Player.mediaSession = mediaSession
            Diag.engineMediaSession = "active"
        }

        override fun onDeactivated(session: GeckoSession, mediaSession: MediaSession) {
            if (Player.mediaSession === mediaSession) Player.mediaSession = null
            Diag.engineMediaSession = "inactive"
        }

        override fun onMetadata(session: GeckoSession, mediaSession: MediaSession, meta: MediaSession.Metadata) {
            meta.title?.let { if (it.isNotBlank()) Player.title = it }
        }

        // Backup for when the tweaks script isn't connected.
        override fun onPlay(session: GeckoSession, mediaSession: MediaSession) {
            if (Player.port == null) onPlayState(true, null)
        }

        override fun onPause(session: GeckoSession, mediaSession: MediaSession) {
            if (Player.port == null) onPlayState(false, null)
        }
    }

    // --- UI -------------------------------------------------------------------

    private fun updateGear() {
        gear.visibility = if (prefs.showSettingsButton && !fullscreen) View.VISIBLE else View.GONE
    }

    private fun makeSettingsButton(): ImageButton {
        val size = dp(44)
        return ImageButton(this).apply {
            setImageResource(android.R.drawable.ic_menu_preferences)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.argb(140, 0, 0, 0))
            }
            alpha = 0.7f
            contentDescription = getString(R.string.settings)
            layoutParams = FrameLayout.LayoutParams(size, size, Gravity.BOTTOM or Gravity.END).apply {
                setMargins(0, 0, dp(12), dp(72))
            }
            setOnClickListener {
                startActivity(Intent(this@MainActivity, SettingsActivity::class.java))
            }
        }
    }

    /**
     * Fullscreen video hides every system bar. Otherwise the phone's status bar
     * (time, battery) stays if that setting is on, and the page starts below it.
     */
    private fun hideSystemBars() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val showStatus = prefs.showStatusBar && !fullscreen
        WindowInsetsControllerCompat(window, window.decorView).apply {
            if (showStatus) {
                show(WindowInsetsCompat.Type.statusBars())
                hide(WindowInsetsCompat.Type.navigationBars())
                isAppearanceLightStatusBars = false   // white icons on the black strip
            } else {
                hide(WindowInsetsCompat.Type.systemBars())
            }
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        ViewCompat.requestApplyInsets(root)
    }

    private fun watchInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val top = if (prefs.showStatusBar && !fullscreen) {
                insets.getInsetsIgnoringVisibility(WindowInsetsCompat.Type.statusBars()).top
            } else 0
            view.setPadding(0, top, 0, 0)
            insets
        }
    }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        when {
            fullscreen -> session.exitFullScreen()
            canGoBack -> session.goBack()
            else -> moveTaskToBack(true) // keep playing instead of closing
        }
    }

    private fun openOutside(uri: Uri) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
            // Nothing on the phone can open it.
        }
    }

    override fun onDestroy() {
        geckoView.releaseSession()
        if (isFinishing) {
            stopService(Intent(this, PlaybackService::class.java))
            Player.port = null
            Player.mediaSession = null
            session.close()
            Gecko.session = null
        }
        super.onDestroy()
    }

    private fun startPlaybackService(isPlaying: Boolean, title: String) {
        val intent = Intent(this, PlaybackService::class.java)
            .setAction(PlaybackService.ACTION_UPDATE)
            .putExtra(PlaybackService.EXTRA_PLAYING, isPlaying)
            .putExtra(PlaybackService.EXTRA_TITLE, title)
            .putExtra(PlaybackService.EXTRA_POSITION, Player.positionMs)
            .putExtra(PlaybackService.EXTRA_DURATION, Player.durationMs)
            .putExtra(PlaybackService.EXTRA_RATE, Player.rate)
            .putExtra(PlaybackService.EXTRA_POSITION_AT, Player.positionAt)
        try {
            if (isPlaying) {
                ContextCompat.startForegroundService(this, intent)
            } else if (PlaybackService.running) {
                startService(intent)
            }
        } catch (e: Exception) {
            // Android refused to start the service from the background.
        }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    companion object {
        private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
        const val START_URL = "https://www.youtube.com/"
        const val SIGN_IN_URL =
            "https://accounts.google.com/ServiceLogin?service=youtube&continue=https%3A%2F%2Fwww.youtube.com%2F"
        const val ACTION_SIGN_IN = "io.github.tukehub.tubelite.SIGN_IN"
        const val ACTION_HOME = "io.github.tukehub.tubelite.HOME"
        private val INTERNAL_SCHEMES = setOf("about", "data", "blob", "resource", "moz-extension", "javascript")
    }
}
