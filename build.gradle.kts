plugins {
    // AGP 9 compiles Kotlin itself (built-in Kotlin). The Kotlin plugin is only
    // declared here to pin a compiler new enough for GeckoView's Kotlin 2.4 libraries.
    id("com.android.application") version "9.5.3" apply false
    id("org.jetbrains.kotlin.android") version "2.4.21" apply false
}
