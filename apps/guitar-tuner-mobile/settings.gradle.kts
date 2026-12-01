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

// shared: pitch engine and tuner logic (pure Kotlin). sharedUi: Compose Multiplatform screens,
// reused by a future iOS app. androidApp: activity, microphone, audio output and storage.
include(":shared", ":sharedUi", ":androidApp")
