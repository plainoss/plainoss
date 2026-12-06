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
    }
}

rootProject.name = "baby-monitor-mobile"

// shared: protocol, pairing, noise detection and session engines (pure Kotlin).
// ui: Compose Multiplatform screens for Android and iOS. androidApp: Android platform layer.
// iosApp (Xcode, not Gradle): iOS platform layer.
include(":shared", ":ui", ":androidApp", ":testkit")
