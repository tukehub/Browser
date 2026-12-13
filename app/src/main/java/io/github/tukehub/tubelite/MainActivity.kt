package io.github.tukehub.tubelite

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature

class MainActivity : Activity() {

    private lateinit var web: WebView
    private var fullscreenView: View? = null
    private var fullscreenCallback: WebChromeClient.CustomViewCallback? = null

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        web = WebView(this)
        setContentView(web)
        hideSystemBars()

        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            // Tweak 3: fit the desktop layout to portrait width without page zoom
            useWideViewPort = true
            loadWithOverviewMode = true
            setSupportZoom(true)
            builtInZoomControls = true
            displayZoomControls = false
        }
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true)

        // Tweaks 5, 7, 8: inject our script before YouTube's own code runs
        val script = assets.open("inject.js").bufferedReader().use { it.readText() }
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            WebViewCompat.addDocumentStartJavaScript(web, script, setOf(YT_ORIGIN))
        }

        web.addJavascriptInterface(Bridge(), "TubeLiteNative")
        Player.attach(web)

        web.webViewClient = object : WebViewClient() {
            // Keep the app on YouTube; anything else opens in your normal browser.
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val host = request.url.host ?: return false
                if (host == "youtube.com" || host.endsWith(".youtube.com")) return false
                startActivity(Intent(Intent.ACTION_VIEW, request.url))
                return true
            }

            override fun onPageFinished(view: WebView, url: String?) {
                // Fallback for old WebView builds without document-start scripts
                if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
                    view.evaluateJavascript(script, null)
                }
            }
        }

        // Tweak 4: real fullscreen video
        web.webChromeClient = object : WebChromeClient() {
            override fun onShowCustomView(view: View, callback: CustomViewCallback) {
                if (fullscreenView != null) {
                    callback.onCustomViewHidden()
                    return
                }
                fullscreenView = view
                fullscreenCallback = callback
                (window.decorView as FrameLayout).addView(
                    view,
                    FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                )
                web.visibility = View.GONE
                requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                hideSystemBars()
            }

            override fun onHideCustomView() {
                val view = fullscreenView ?: return
                (view.parent as? ViewGroup)?.removeView(view)
                fullscreenView = null
                fullscreenCallback = null
                web.visibility = View.VISIBLE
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

        if (savedInstanceState == null) web.loadUrl(START_URL) else web.restoreState(savedInstanceState)
    }

    // Tweak 1: no top bar. Bars come back with a swipe from the edge.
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

    // Tweak 5: deliberately no web.onPause() / pauseTimers() here, so audio keeps going.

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

    /** Receives play/pause events from inject.js. Called on a background thread. */
    inner class Bridge {
        @JavascriptInterface
        fun playing(isPlaying: Boolean, title: String?) {
            runOnUiThread {
                val intent = Intent(this@MainActivity, PlaybackService::class.java)
                    .setAction(PlaybackService.ACTION_UPDATE)
                    .putExtra(PlaybackService.EXTRA_PLAYING, isPlaying)
                    .putExtra(PlaybackService.EXTRA_TITLE, title ?: "")
                try {
                    if (isPlaying) {
                        ContextCompat.startForegroundService(this@MainActivity, intent)
                    } else if (PlaybackService.running) {
                        startService(intent)
                    }
                } catch (e: Exception) {
                    // Android refused to start the service from the background; nothing to do.
                }
            }
        }
    }

    companion object {
        const val YT_ORIGIN = "https://www.youtube.com"
        const val START_URL = "https://www.youtube.com/?app=desktop&persist_app=1"
    }
}
