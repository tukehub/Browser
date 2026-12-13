package io.github.tukehub.tubelite

/** What the settings screen shows under Diagnostics. */
object Diag {
    @Volatile var pageUrl: String = "-"
    @Volatile var extension: String = "not installed yet"
    @Volatile var scriptHost: String = "not run yet"
    @Volatile var port: String = "not connected"
    @Volatile var lastPlayState: String = "-"
    @Volatile var engineMediaSession: String = "inactive"
    @Volatile var videoTouches: Int = 0
    @Volatile var lastSwipe: String = "none yet"
    @Volatile var mini: String = "not used yet"
}
