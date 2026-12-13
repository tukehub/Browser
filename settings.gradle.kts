pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        // GeckoView, the engine inside Firefox for Android
        maven { url = uri("https://maven.mozilla.org/maven2/") }
    }
}
rootProject.name = "TubeLite"
include(":app")
