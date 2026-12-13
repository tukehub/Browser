package io.github.tukehub.tubelite

import android.app.Activity
import android.app.NotificationManager
import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import org.mozilla.geckoview.StorageController

class SettingsActivity : Activity() {

    private lateinit var prefs: Prefs
    private lateinit var list: LinearLayout
    private lateinit var cssBox: EditText
    private lateinit var widthBox: EditText
    private lateinit var diagText: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        title = getString(R.string.settings)
        build()
    }

    private fun build() {
        val pad = dp(16)
        list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }
        val scroll = ScrollView(this).apply { addView(list) }
        ViewCompat.setOnApplyWindowInsetsListener(scroll) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        setContentView(scroll)

        list.addView(TextView(this).apply {
            text = getString(R.string.settings)
            textSize = 24f
            setTypeface(typeface, Typeface.BOLD)
        })

        // --- Account ---
        header("Google account")
        note("Opens Google's own sign-in page inside the app. You can also use YouTube's Sign in button.")
        button("Sign in to YouTube") { openMain(MainActivity.ACTION_SIGN_IN) }
        button("Sign out and clear site data") {
            Gecko.runtime(this).storageController
                .clearData(StorageController.ClearFlags.ALL)
                .accept({ openMain(MainActivity.ACTION_HOME) }, { openMain(MainActivity.ACTION_HOME) })
        }

        // --- Layout and zoom ---
        header("Layout and zoom")
        switch("Phone status bar", "Time, battery and signal at the top. Hidden in fullscreen video.",
            prefs.showStatusBar) { prefs.showStatusBar = it }
        switch("Black top bar", "Solid AMOLED black behind the YouTube logo, so videos don't show through.",
            prefs.blackTopBar) { prefs.blackTopBar = it }
        switch("Desktop YouTube", "Off gives you the mobile site instead.", prefs.desktopMode) {
            prefs.desktopMode = it
        }
        note("Text size on YouTube's pages. Phone = your phone's own font size.")
        choices(listOf("Phone" to 0, "70%" to 70, "80%" to 80, "90%" to 90, "100%" to 100, "110%" to 110),
            prefs.textSize) { prefs.textSize = it }
        note("Subtitle size, compared with YouTube's own.")
        choices(listOf("75%" to 75, "100%" to 100, "125%" to 125, "150%" to 150, "200%" to 200),
            prefs.captionSize) { prefs.captionSize = it }
        note("Page width: the desktop page is laid out this wide, then scaled to fit your screen. " +
            "Bigger number = smaller everything. Brave at 90% was roughly 1100. Pinch zoom also works.")
        val widths = listOf(980, 1100, 1280, 1440, 1600)
        val group = RadioGroup(this).apply { orientation = RadioGroup.HORIZONTAL }
        widths.forEach { w ->
            group.addView(RadioButton(this).apply {
                id = View.generateViewId()
                text = w.toString()
                isChecked = prefs.layoutWidth == w
                setOnClickListener {
                    prefs.layoutWidth = w
                    widthBox.setText(w.toString())
                }
            })
        }
        list.addView(HorizontalWrap(group))
        widthBox = EditText(this).apply {
            hint = "Custom width, e.g. 1200"
            inputType = InputType.TYPE_CLASS_NUMBER
            setText(prefs.layoutWidth.toString())
        }
        list.addView(widthBox)

        // --- Playback ---
        header("Playback")
        switch("Background play", "Keeps audio going with the screen off or in another app.", prefs.backgroundPlay) {
            prefs.backgroundPlay = it
        }
        switch("First tap shows controls", "Second tap plays or pauses.", prefs.tapShowsControls) {
            prefs.tapShowsControls = it
        }
        switch("Swipe gestures on the video", "Down: miniplayer, or leave fullscreen. Up: fullscreen.",
            prefs.swipeGestures) { prefs.swipeGestures = it }
        switch("Pause when another app plays sound",
            "Instagram, music, calls. Short interruptions resume by themselves.",
            prefs.pauseForOtherAudio) { prefs.pauseForOtherAudio = it }

        // --- Hide ---
        header("Hide")
        switch("End screen cards and grid", null, prefs.hideEndScreens) { prefs.hideEndScreens = it }
        switch("Info cards", null, prefs.hideInfoCards) { prefs.hideInfoCards = it }
        switch("Shorts shelves", null, prefs.hideShorts) { prefs.hideShorts = it }
        switch("Pause overlay", null, prefs.hidePauseOverlay) { prefs.hidePauseOverlay = it }
        switch("Spare player buttons", "Miniplayer, theater, cast and PiP, so the control bar has room.",
            prefs.hidePlayerButtons) { prefs.hidePlayerButtons = it }

        // --- Custom CSS ---
        header("Your own CSS")
        note("Paste CSS rules, or one selector per line to hide it (your Brave filters without the ##).")
        cssBox = EditText(this).apply {
            setText(prefs.customCss)
            hint = "ytd-merch-shelf-renderer\n.ytp-autonav-toggle-button-container"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            minLines = 4
            gravity = Gravity.TOP or Gravity.START
            typeface = Typeface.MONOSPACE
            textSize = 13f
        }
        list.addView(cssBox)

        // --- App ---
        header("App")
        switch("Show settings button", "Settings also open from a long press on the app icon.",
            prefs.showSettingsButton) { prefs.showSettingsButton = it }
        button("Battery: set to Unrestricted") {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        }
        button("Reset all settings") {
            prefs.reset()
            recreate()
        }

        // --- Diagnostics ---
        header("Diagnostics")
        diagText = TextView(this).apply {
            typeface = Typeface.MONOSPACE
            textSize = 12f
            setTextIsSelectable(true)
        }
        list.addView(diagText)
    }

    override fun onResume() {
        super.onResume()
        diagText.text = diagnostics()
    }

    override fun onPause() {
        super.onPause()
        if (cssBox.text.toString() != prefs.customCss) prefs.customCss = cssBox.text.toString()
        val w = widthBox.text.toString().toIntOrNull()
        if (w != null && w in 360..3000 && w != prefs.layoutWidth) prefs.layoutWidth = w
    }

    private fun openMain(action: String) {
        startActivity(
            Intent(this, MainActivity::class.java)
                .setAction(action)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        )
        finish()
    }

    private fun diagnostics(): String {
        val nm = getSystemService(NotificationManager::class.java)
        val pm = getSystemService(PowerManager::class.java)
        return buildString {
            appendLine("App: ${packageManager.getPackageInfo(packageName, 0).versionName}")
            appendLine("Engine: GeckoView ${org.mozilla.geckoview.BuildConfig.MOZ_APP_VERSION}")
            appendLine("Tweaks add-on: ${Diag.extension}")
            appendLine("Tweaks script last ran on: ${Diag.scriptHost}")
            appendLine("Script link to app: ${Diag.port}")
            appendLine("Engine media session: ${Diag.engineMediaSession}")
            appendLine("Page: ${Diag.pageUrl.take(80)}")
            appendLine("Last video state: ${Diag.lastPlayState}")
            appendLine("Touches on the video: ${Diag.videoTouches}")
            appendLine("Last swipe: ${Diag.lastSwipe}")
            appendLine("Floating mini: ${Diag.mini}")
            appendLine("Other apps' sound: ${AudioFocus.lastEvent}")
            appendLine("Playback service running: ${PlaybackService.running}")
            appendLine("Notifications allowed: ${nm.areNotificationsEnabled()}")
            append("Battery unrestricted: ${pm.isIgnoringBatteryOptimizations(packageName)}")
        }
    }

    private fun header(text: String) {
        list.addView(TextView(this).apply {
            this.text = text
            textSize = 18f
            setTypeface(typeface, Typeface.BOLD)
            setPadding(0, dp(20), 0, dp(6))
        })
    }

    private fun note(text: String) {
        list.addView(TextView(this).apply {
            this.text = text
            textSize = 13f
            alpha = 0.75f
            setPadding(0, 0, 0, dp(6))
        })
    }

    private fun switch(label: String, sub: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
        list.addView(Switch(this).apply {
            text = label
            textSize = 16f
            isChecked = checked
            setPadding(0, dp(8), 0, if (sub == null) dp(8) else 0)
            setOnCheckedChangeListener { _, v -> onChange(v) }
        })
        if (sub != null) note(sub)
    }

    private fun button(label: String, onClick: () -> Unit) {
        list.addView(Button(this).apply {
            text = label
            isAllCaps = false
            setOnClickListener { onClick() }
        })
    }

    /** A row of radio buttons; picks are saved at once. */
    private fun choices(options: List<Pair<String, Int>>, current: Int, onPick: (Int) -> Unit) {
        val group = RadioGroup(this).apply { orientation = RadioGroup.HORIZONTAL }
        options.forEach { (label, value) ->
            group.addView(RadioButton(this).apply {
                id = View.generateViewId()
                text = label
                isChecked = current == value
                setOnClickListener { onPick(value) }
            })
        }
        list.addView(HorizontalWrap(group))
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    /** Lets the width choices scroll sideways on narrow screens. */
    @Suppress("FunctionName")
    private fun HorizontalWrap(child: View) = android.widget.HorizontalScrollView(this).apply { addView(child) }
}
