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

rootProject.name = "guitar-tuner-mobile"

// shared: pitch engine and tuner logic (pure Kotlin). ui: Compose Multiplatform screens and
// the iOS platform layer (framework TunerUi for iosApp/). androidApp: activity, microphone, audio output and storage.
include(":shared", ":ui", ":androidApp")
