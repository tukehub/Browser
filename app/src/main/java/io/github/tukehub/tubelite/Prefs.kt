package io.github.tukehub.tubelite

import android.content.Context
import org.json.JSONObject

/** All user settings, stored in SharedPreferences. */
class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("tube_lite", Context.MODE_PRIVATE)

    var desktopMode: Boolean
        get() = sp.getBoolean(DESKTOP_MODE, true)
        set(v) = put(DESKTOP_MODE, v)

    /** Width in CSS pixels that the desktop page is laid out at, then scaled to fit the screen. */
    var layoutWidth: Int
        get() = sp.getInt(LAYOUT_WIDTH, 1100)
        set(v) = put(LAYOUT_WIDTH, v)

    var backgroundPlay: Boolean
        get() = sp.getBoolean(BG_PLAY, true)
        set(v) = put(BG_PLAY, v)

    var tapShowsControls: Boolean
        get() = sp.getBoolean(TAP_CONTROLS, true)
        set(v) = put(TAP_CONTROLS, v)

    var blackTopBar: Boolean
        get() = sp.getBoolean(BLACK_TOP_BAR, true)
        set(v) = put(BLACK_TOP_BAR, v)

    var showStatusBar: Boolean
        get() = sp.getBoolean(SHOW_STATUS_BAR, true)
        set(v) = put(SHOW_STATUS_BAR, v)

    var pauseForOtherAudio: Boolean
        get() = sp.getBoolean(PAUSE_FOR_OTHER_AUDIO, true)
        set(v) = put(PAUSE_FOR_OTHER_AUDIO, v)

    /** Page text size in percent; 0 follows the phone's own font size. */
    var textSize: Int
        get() = sp.getInt(TEXT_SIZE, 0)
        set(v) = put(TEXT_SIZE, v)

    /** Subtitle size in percent of YouTube's own size. */
    var captionSize: Int
        get() = sp.getInt(CAPTION_SIZE, 100)
        set(v) = put(CAPTION_SIZE, v)

    var swipeGestures: Boolean
        get() = sp.getBoolean(SWIPE, true)
        set(v) = put(SWIPE, v)

    var hideEndScreens: Boolean
        get() = sp.getBoolean(HIDE_END, true)
        set(v) = put(HIDE_END, v)

    var hideInfoCards: Boolean
        get() = sp.getBoolean(HIDE_CARDS, true)
        set(v) = put(HIDE_CARDS, v)

    var hideShorts: Boolean
        get() = sp.getBoolean(HIDE_SHORTS, true)
        set(v) = put(HIDE_SHORTS, v)

    var hidePauseOverlay: Boolean
        get() = sp.getBoolean(HIDE_PAUSE, true)
        set(v) = put(HIDE_PAUSE, v)

    var hidePlayerButtons: Boolean
        get() = sp.getBoolean(HIDE_BUTTONS, true)
        set(v) = put(HIDE_BUTTONS, v)

    var customCss: String
        get() = sp.getString(CUSTOM_CSS, "") ?: ""
        set(v) = put(CUSTOM_CSS, v)

    var showSettingsButton: Boolean
        get() = sp.getBoolean(SHOW_GEAR, true)
        set(v) = put(SHOW_GEAR, v)

    /** Goes up by one on every change, so the main screen knows to reload. */
    val version: Int get() = sp.getInt(VERSION, 0)

    fun reset() {
        sp.edit().clear().putInt(VERSION, version + 1).apply()
    }

    fun toJson(): String = JSONObject()
        .put("layoutWidth", if (desktopMode) layoutWidth else 0)
        .put("backgroundPlay", backgroundPlay)
        .put("tapShowsControls", tapShowsControls)
        .put("swipeGestures", swipeGestures)
        .put("blackTopBar", blackTopBar)
        .put("captionScale", captionSize / 100.0)
        .put("nativeMini", true)
        .put("hideEndScreens", hideEndScreens)
        .put("hideInfoCards", hideInfoCards)
        .put("hideShorts", hideShorts)
        .put("hidePauseOverlay", hidePauseOverlay)
        .put("hidePlayerButtons", hidePlayerButtons)
        .put("customCss", customCss)
        .toString()

    private fun put(key: String, value: Any) {
        val e = sp.edit()
        when (value) {
            is Boolean -> e.putBoolean(key, value)
            is Int -> e.putInt(key, value)
            is String -> e.putString(key, value)
        }
        e.putInt(VERSION, version + 1).apply()
    }

    companion object {
        private const val DESKTOP_MODE = "desktop_mode"
        private const val LAYOUT_WIDTH = "layout_width"
        private const val BG_PLAY = "bg_play"
        private const val TAP_CONTROLS = "tap_controls"
        private const val SWIPE = "swipe"
        private const val TEXT_SIZE = "text_size"
        private const val CAPTION_SIZE = "caption_size"
        private const val SHOW_STATUS_BAR = "show_status_bar"
        private const val BLACK_TOP_BAR = "black_top_bar"
        private const val PAUSE_FOR_OTHER_AUDIO = "pause_for_other_audio"
        private const val HIDE_END = "hide_end"
        private const val HIDE_CARDS = "hide_cards"
        private const val HIDE_SHORTS = "hide_shorts"
        private const val HIDE_PAUSE = "hide_pause"
        private const val HIDE_BUTTONS = "hide_buttons"
        private const val CUSTOM_CSS = "custom_css"
        private const val SHOW_GEAR = "show_gear"
        private const val VERSION = "version"
    }
}
