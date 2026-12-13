plugins {
    id("com.android.application")
}

android {
    namespace = "io.github.tukehub.tubelite"
    // GeckoView 162 needs the Android 17 QPR2 APIs (37.2).
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }

    defaultConfig {
        applicationId = "io.github.tukehub.tubelite"
        minSdk = 29
        targetSdk = 35
        versionCode = 13
        versionName = "0.3.10"
        // Your S25 Ultra is 64-bit ARM; leaving out the other CPU types keeps the APK far smaller.
        ndk { abiFilters += listOf("arm64-v8a") }
    }

    // Compress the engine's native libraries inside the APK: a much smaller download,
    // Android unpacks them once at install.
    packaging {
        jniLibs { useLegacyPackaging = true }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }

    // Kotlin targets the same Java version as compileOptions.
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    // Release channel of GeckoView 162 (Firefox for Android 162); the newest 162.x build is picked up.
    implementation("org.mozilla.geckoview:geckoview:162.+")
}
