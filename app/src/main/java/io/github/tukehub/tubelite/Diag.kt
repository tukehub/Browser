package io.github.tukehub.tubelite

/** What the settings screen shows under Diagnostics. */
object Diag {
    @Volatile var pageUrl: String = "-"
    @Volatile var scriptHost: String = "not run yet"
    @Volatile var scriptMode: String = "-"
    @Volatile var lastPlayState: String = "-"
}
