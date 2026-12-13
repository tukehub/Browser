import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "io.github.tukehub.tubelite"
    compileSdk = 36

    defaultConfig {
        applicationId = "io.github.tukehub.tubelite"
        minSdk = 29
        targetSdk = 35
        versionCode = 3
        versionName = "0.3.0"
        // Your S25 Ultra is 64-bit ARM; leaving out the other CPU types keeps the APK far smaller.
        ndk { abiFilters += listOf("arm64-v8a") }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    // Release channel of GeckoView 162 (Firefox for Android 162); the newest 162.x build is picked up.
    implementation("org.mozilla.geckoview:geckoview:162.+")
}
