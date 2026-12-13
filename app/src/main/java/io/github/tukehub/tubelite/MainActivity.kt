package io.github.tukehub.tubelite

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.ImageButton
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.webkit.ScriptHandler
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature

class MainActivity : Activity() {

    private lateinit var prefs: Prefs
    private lateinit var root: FrameLayout
    private lateinit var web: WebView
    private lateinit var gear: ImageButton
    private var fullscreenView: View? = null
    private var fullscreenCallback: WebChromeClient.CustomViewCallback? = null

    private var scriptHandler: ScriptHandler? = null
    private var fullScript: String = ""
    private var appliedVersion = -1

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)

        root = FrameLayout(this)
        web = WebView(this)
        root.addView(web, FrameLayout.LayoutParams(MATCH, MATCH))
        gear = makeSettingsButton()
        root.addView(gear)
        setContentView(root)
        hideSystemBars()

        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            useWideViewPort = true
            loadWithOverviewMode = true
            // Pinch zoom always available
            setSupportZoom(true)
            builtInZoomControls = true
            displayZoomControls = false
        }
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true)

        web.addJavascriptInterface(Bridge(), "TubeLiteNative")
        Player.attach(web)

        web.webViewClient = object : WebViewClient() {
            // Stay on YouTube; anything else opens in your normal browser.
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val host = request.url.host ?: return false
                if (isYouTube(host)) return false
                return try {
                    startActivity(Intent(Intent.ACTION_VIEW, request.url)); true
                } catch (e: Exception) {
                    false
                }
            }

            override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
                Diag.pageUrl = url ?: "-"
            }

            override fun onPageFinished(view: WebView, url: String?) {
                Diag.pageUrl = url ?: "-"
                // Fallback for WebView builds without document-start scripts.
                if (scriptHandler == null) view.evaluateJavascript(fullScript, null)
            }
        }

        web.webChromeClient = object : WebChromeClient() {
            override fun onShowCustomView(view: View, callback: CustomViewCallback) {
                if (fullscreenView != null) {
                    callback.onCustomViewHidden(); return
                }
                fullscreenView = view
                fullscreenCallback = callback
                root.addView(view, FrameLayout.LayoutParams(MATCH, MATCH))
                web.visibility = View.GONE
                gear.visibility = View.GONE
                requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                hideSystemBars()
            }

            override fun onHideCustomView() {
                val view = fullscreenView ?: return
                root.removeView(view)
                fullscreenView = null
                fullscreenCallback = null
                web.visibility = View.VISIBLE
                gear.visibility = if (prefs.showSettingsButton) View.VISIBLE else View.GONE
                requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                hideSystemBars()
            }
        }

        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }

        applySettings()
        if (savedInstanceState == null) web.loadUrl(START_URL) else web.restoreState(savedInstanceState)
    }

    override fun onResume() {
        super.onResume()
        // Coming back from the settings screen: apply changes and reload.
        if (prefs.version != appliedVersion) {
            applySettings()
            web.reload()
        }
    }

    override fun onPause() {
        super.onPause()
        // Deliberately no web.onPause(): that would stop audio.
        // Safety net in case the page never reported that it is playing.
        if (prefs.backgroundPlay) {
            web.evaluateJavascript(IS_PLAYING_JS) { result ->
                if (result == "true") startPlaybackService(true, "")
            }
        }
    }

    private fun applySettings() {
        appliedVersion = prefs.version
        gear.visibility = if (prefs.showSettingsButton && fullscreenView == null) View.VISIBLE else View.GONE

        // Desktop mode: present as desktop Chrome so YouTube serves www.youtube.com, not m.youtube.com.
        val mobileUa = WebSettings.getDefaultUserAgent(this)
        web.settings.userAgentString = if (prefs.desktopMode) desktopUserAgent(mobileUa) else mobileUa

        val asset = assets.open("inject.js").bufferedReader().use { it.readText() }
        fullScript = "window.__tubeLiteCfg = ${prefs.toJson()};\n$asset"

        scriptHandler?.remove()
        scriptHandler = null
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            scriptHandler = WebViewCompat.addDocumentStartJavaScript(web, fullScript, YT_ORIGINS)
            Diag.scriptMode = "document start"
        } else {
            Diag.scriptMode = "after page load (older WebView)"
        }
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

    private fun hideSystemBars() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        when {
            fullscreenView != null -> fullscreenCallback?.onCustomViewHidden()
            web.canGoBack() -> web.goBack()
            else -> moveTaskToBack(true) // keep playing instead of closing
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        web.saveState(outState)
    }

    override fun onDestroy() {
        if (isFinishing) {
            stopService(Intent(this, PlaybackService::class.java))
            Player.detach()
            web.destroy()
        }
        super.onDestroy()
    }

    private fun startPlaybackService(isPlaying: Boolean, title: String) {
        val intent = Intent(this, PlaybackService::class.java)
            .setAction(PlaybackService.ACTION_UPDATE)
            .putExtra(PlaybackService.EXTRA_PLAYING, isPlaying)
            .putExtra(PlaybackService.EXTRA_TITLE, title)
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

    /** Messages from inject.js. Called on a background thread. */
    inner class Bridge {
        @JavascriptInterface
        fun scriptLoaded(host: String?) {
            Diag.scriptHost = host ?: "?"
        }

        @JavascriptInterface
        fun playing(isPlaying: Boolean, title: String?) {
            Diag.lastPlayState = if (isPlaying) "playing" else "paused"
            if (!prefs.backgroundPlay) return
            runOnUiThread { startPlaybackService(isPlaying, title ?: "") }
        }
    }

    companion object {
        private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
        const val START_URL = "https://www.youtube.com/?app=desktop&persist_app=1"
        val YT_ORIGINS = setOf("https://www.youtube.com", "https://m.youtube.com", "https://youtube.com")
        private const val IS_PLAYING_JS =
            "(function(){var v=document.querySelector('video');return !!(v&&!v.paused&&!v.ended);})()"

        fun isYouTube(host: String) = host == "youtube.com" || host.endsWith(".youtube.com")

        fun desktopUserAgent(mobileUa: String): String {
            val chrome = Regex("Chrome/[\\d.]+").find(mobileUa)?.value ?: "Chrome/131.0.0.0"
            return "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) $chrome Safari/537.36"
        }
    }
}
