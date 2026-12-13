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
import android.view.MotionEvent
import android.view.ViewConfiguration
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

    // ArTube's floating mini on mobile YouTube: the playing tab moves into this
    // small window, and a second tab opens for browsing underneath it.
    private var miniBox: FrameLayout? = null
    private var miniView: GeckoView? = null
    private var miniCanGoBack = false
    /** Where the tab on screen is, from the tweaks script. */
    private var mainPath = ""
    private var mainMobile = false
    private var mainBack = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        appliedVersion = prefs.version

        root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        geckoView = if (Gecko.miniSession != null) browseGeckoView() else GeckoView(this)
        root.addView(geckoView, FrameLayout.LayoutParams(MATCH, MATCH))
        gear = makeSettingsButton()
        root.addView(gear)
        setContentView(root)
        watchInsets()
        hideSystemBars()
        updateGear()

        Gecko.applyTextSize(this, prefs.textSize)
        val existing = Gecko.session
        session = existing ?: Gecko.newSession(this, prefs.desktopMode).also { Gecko.session = it }
        attachDelegates(session)
        geckoView.setSession(session)
        Gecko.miniSession?.let {
            attachDelegates(it)
            val v = GeckoView(this)
            root.addView(v, miniParams())
            v.setSession(it)
            miniView = v
            shrinkToMini(v)
        }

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
                session.webExtensionController.setMessageDelegate(ext, messageDelegateFor(session), Gecko.NATIVE_APP)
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
        Gecko.extension?.let { s.webExtensionController.setMessageDelegate(it, messageDelegateFor(s), Gecko.NATIVE_APP) }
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
            Gecko.applyTextSize(this, prefs.textSize)
            session.settings.userAgentMode = Gecko.userAgentMode(prefs.desktopMode)
            session.reload()
            // The mini keeps playing; it only takes the new settings.
            Gecko.miniSession?.let { Gecko.ports[it]?.let { p -> postConfig(p) } }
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

    // Each tab gets its own delegates, so every message is known to come from
    // that tab. (0.3.13 asked the port which tab sent it; the engine said
    // "none", the mini took its own messages for the screen's and closed itself.)
    private fun portDelegateFor(tab: GeckoSession) = object : WebExtension.PortDelegate {
        override fun onPortMessage(message: Any, port: WebExtension.Port) {
            val msg = message as? JSONObject ?: return
            val from: GeckoSession = tab
            val onScreen = from === session
            when (msg.optString("type")) {
                "hello" -> if (onScreen) Diag.scriptHost = msg.optString("host", "?")
                "loc" -> if (onScreen) {
                    mainPath = msg.optString("path")
                    mainMobile = msg.optBoolean("mobile")
                    mainBack = msg.optString("back")
                    // Opening another video while the mini plays: the new one takes over.
                    if (Gecko.miniSession != null && isPlayPath(mainPath)) closeMini()
                }
                "mini" -> if (onScreen && Gecko.miniSession == null) enterMini(msg.optString("back"))
                "pipinfo" -> if (from === Gecko.miniSession) {
                    val state = when {
                        msg.isNull("paused") -> "no video"
                        msg.optBoolean("paused") -> "paused"
                        else -> "playing"
                    }
                    Diag.mini = "floating, $state, page ${msg.optString("page")}, video ${msg.optString("video")}, " +
                        "ready ${msg.optInt("ready")}, error ${msg.optInt("error")}"
                }
                "state" -> {
                    if (!isPlayerSession(from)) return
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
            Gecko.ports.entries.removeAll { it.value === port }
            if (Player.port === port) {
                Player.port = null
                Diag.port = "disconnected"
            }
        }
    }

    private fun messageDelegateFor(tab: GeckoSession) = object : WebExtension.MessageDelegate {
        override fun onConnect(port: WebExtension.Port) {
            val from: GeckoSession = tab
            Gecko.ports[from] = port
            if (isPlayerSession(from)) {
                Player.port = port
                Diag.port = "connected"
            }
            port.setDelegate(portDelegateFor(tab))
            postConfig(port)
            if (from === Gecko.miniSession) port.postMessage(JSONObject().put("type", "pip").put("on", true))
            // While the mini plays, the browsing tab keeps its feed previews quiet.
            else if (Gecko.miniSession != null) port.postMessage(JSONObject().put("type", "quiet").put("on", true))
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
            if (session === Gecko.miniSession) miniCanGoBack = canGoBack
            else if (session === this@MainActivity.session) this@MainActivity.canGoBack = canGoBack
        }
    }

    private val progressDelegate = object : GeckoSession.ProgressDelegate {
        override fun onPageStart(session: GeckoSession, url: String) {
            if (session === this@MainActivity.session) Diag.pageUrl = url
        }
    }

    private val contentDelegate = object : GeckoSession.ContentDelegate {
        override fun onFullScreen(session: GeckoSession, fullScreen: Boolean) {
            if (session !== this@MainActivity.session) return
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
            if (!isPlayerSession(session)) return
            Player.mediaSession = mediaSession
            Diag.engineMediaSession = "active"
        }

        override fun onDeactivated(session: GeckoSession, mediaSession: MediaSession) {
            if (Player.mediaSession === mediaSession) Player.mediaSession = null
            Diag.engineMediaSession = "inactive"
        }

        override fun onMetadata(session: GeckoSession, mediaSession: MediaSession, meta: MediaSession.Metadata) {
            if (!isPlayerSession(session)) return
            meta.title?.let { if (it.isNotBlank()) Player.title = it }
        }

        // Backup for when the tweaks script isn't connected.
        override fun onPlay(session: GeckoSession, mediaSession: MediaSession) {
            if (isPlayerSession(session) && Player.port == null) onPlayState(true, null)
        }

        override fun onPause(session: GeckoSession, mediaSession: MediaSession) {
            if (isPlayerSession(session) && Player.port == null) onPlayState(false, null)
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

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        when {
            fullscreen -> session.exitFullScreen()
            // Like the YouTube app: Back from a playing video on mobile YouTube shrinks it to the mini.
            Gecko.miniSession == null && mainMobile && Player.playing && isPlayPath(mainPath) -> enterMini(mainBack)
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
        miniView?.releaseSession()
        if (isFinishing) {
            stopService(Intent(this, PlaybackService::class.java))
            Player.port = null
            Player.mediaSession = null
            session.close()
            Gecko.miniSession?.close()
            Gecko.session = null
            Gecko.miniSession = null
            Gecko.ports.clear()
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

    private fun postConfig(port: WebExtension.Port) {
        port.postMessage(JSONObject().put("type", "config").put("cfg", JSONObject(prefs.toJson())))
    }

    private fun isPlayPath(path: String) = path.startsWith("/watch") || path.startsWith("/shorts")

    /** The tab whose video the notification follows: the mini while it's up, otherwise the one on screen. */
    private fun isPlayerSession(s: GeckoSession?): Boolean {
        val mini = Gecko.miniSession
        return if (mini != null) s === mini else s == null || s === session
    }

    // --- Floating mini ----------------------------------------------------------

    // The playing tab never leaves its view: moving a tab to another view
    // drops its picture and stalls the video (0.3.11). Instead its view shrinks
    // into the corner, and the browsing tab gets a new full-size view under it.

    /** Shrinks the playing tab to the floating mini and opens a browsing tab on [backUrl]. */
    private fun enterMini(backUrl: String) {
        if (Gecko.miniSession != null || fullscreen) return
        val playing = session
        val playingView = geckoView
        val browse = Gecko.newSession(this, prefs.desktopMode)
        attachDelegates(browse)
        Gecko.miniSession = playing
        miniCanGoBack = canGoBack
        canGoBack = false
        Gecko.session = browse
        session = browse
        val browseView = browseGeckoView()
        root.addView(browseView, 0, FrameLayout.LayoutParams(MATCH, MATCH))
        browseView.setSession(browse)
        geckoView = browseView
        miniView = playingView
        shrinkToMini(playingView)
        browse.loadUri(backUrl.ifBlank { START_URL })
        Diag.mini = "floating (was ${if (Player.playing) "playing" else "paused"})"
        // If shrinking paused it, start it again.
        if (Player.playing) for (delay in listOf(1200L, 3000L)) {
            root.postDelayed({
                if (Gecko.miniSession === playing && !Player.playing) Player.command("play")
            }, delay)
        }
        Gecko.ports[playing]?.let {
            Player.port = it
            it.postMessage(JSONObject().put("type", "pip").put("on", true))
        }
    }

    /** Tap on the mini: it fills the screen again and the browsing tab closes. */
    private fun expandMini() {
        val mini = Gecko.miniSession ?: return
        val playingView = miniView ?: return
        val browse = session
        val browseView = geckoView
        removeMiniOverlay()
        playingView.translationX = 0f
        playingView.translationY = 0f
        playingView.layoutParams = FrameLayout.LayoutParams(MATCH, MATCH)
        browseView.releaseSession()
        root.removeView(browseView)
        Gecko.ports.remove(browse)
        browse.close()
        Gecko.miniSession = null
        Gecko.session = mini
        session = mini
        geckoView = playingView
        miniView = null
        canGoBack = miniCanGoBack
        Gecko.ports[mini]?.let {
            Player.port = it
            it.postMessage(JSONObject().put("type", "pip").put("on", false))
        }
        Diag.mini = "back to full size"
    }

    /** The mini's close button, or another video opened: the mini's tab closes. */
    private fun closeMini() {
        val mini = Gecko.miniSession ?: return
        removeMiniOverlay()
        miniView?.let {
            it.releaseSession()
            root.removeView(it)
        }
        miniView = null
        Gecko.miniSession = null
        Gecko.ports.remove(mini)
        mini.close()
        Player.mediaSession = null
        Player.port = Gecko.ports[session]
        onPlayState(false, null)
        // The tab on screen says again what it's playing, if anything.
        Player.port?.postMessage(JSONObject().put("type", "quiet").put("on", false))
        Player.port?.postMessage(JSONObject().put("type", "report"))
        Diag.mini = "closed"
    }

    /** Drawn as a texture, so the mini's own picture shows on top of it. */
    private fun browseGeckoView() = GeckoView(this).apply { setViewBackend(GeckoView.BACKEND_TEXTURE_VIEW) }

    private fun miniParams(): FrameLayout.LayoutParams {
        val w = (resources.displayMetrics.widthPixels * 0.46f).toInt()
        return FrameLayout.LayoutParams(w, w * 9 / 16, Gravity.BOTTOM or Gravity.END).apply {
            setMargins(0, 0, dp(10), dp(128))
        }
    }

    private fun removeMiniOverlay() {
        miniBox?.let { root.removeView(it) }
        miniBox = null
    }

    /** Puts [view] in the corner, with a touch layer and a close button over it. */
    private fun shrinkToMini(view: GeckoView) {
        removeMiniOverlay()
        view.translationX = 0f
        view.translationY = 0f
        view.layoutParams = miniParams()
        val overlay = FrameLayout(this).apply { layoutParams = miniParams() }
        // Catches every touch, so the page in the mini never gets a stray tap.
        val catcher = View(this)
        overlay.addView(catcher, FrameLayout.LayoutParams(MATCH, MATCH))
        val close = ImageButton(this).apply {
            setImageResource(android.R.drawable.ic_menu_close_clear_cancel)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.argb(150, 0, 0, 0))
            }
            scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
            setPadding(dp(4), dp(4), dp(4), dp(4))
            contentDescription = "Close mini player"
            setOnClickListener { closeMini() }
        }
        overlay.addView(close, FrameLayout.LayoutParams(dp(28), dp(28), Gravity.TOP or Gravity.END).apply {
            setMargins(0, dp(4), dp(4), 0)
        })
        catcher.setOnTouchListener(miniTouch(listOf(view, overlay)))
        root.addView(overlay)
        miniBox = overlay
    }

    /** Drag to move the mini, tap to bring it back full size. */
    private fun miniTouch(parts: List<View>): View.OnTouchListener {
        val box = parts.first()
        val slop = ViewConfiguration.get(this).scaledTouchSlop
        var downX = 0f
        var downY = 0f
        var startX = 0f
        var startY = 0f
        var moved = false
        return View.OnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX; downY = e.rawY
                    startX = box.translationX; startY = box.translationY
                    moved = false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX
                    val dy = e.rawY - downY
                    if (!moved && (Math.abs(dx) > slop || Math.abs(dy) > slop)) moved = true
                    if (moved) {
                        // Stay on screen: the box sits at the bottom right, 10 dp in and 128 dp up.
                        val minX = -(root.width - box.width - dp(20)).toFloat()
                        val minY = -(root.height - root.paddingTop - box.height - dp(138)).toFloat()
                        val x = (startX + dx).coerceIn(minX.coerceAtMost(0f), 0f)
                        val y = (startY + dy).coerceIn(minY.coerceAtMost(0f), dp(118).toFloat())
                        parts.forEach { it.translationX = x; it.translationY = y }
                    }
                }
                MotionEvent.ACTION_UP -> if (!moved) expandMini()
            }
            true
        }
    }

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
