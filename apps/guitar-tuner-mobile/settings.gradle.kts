pluginManagement {
    includeBuild("../../mobile-build-logic")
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
    versionCatalogs {
        create("libs") {
            from(files("../../mobile-build-logic/gradle/libs.versions.toml"))
        }
    }
}

rootProject.name = "guitar-tuner-mobile"

// shared: pitch engine and tuner logic (pure Kotlin). ui: Compose Multiplatform screens and
// the iOS platform layer (framework TunerUi for iosApp/). androidApp: activity, microphone, audio output and storage.
include(":shared", ":ui", ":androidApp", ":kmp-foundation", ":kmp-foundation-ui")
project(":kmp-foundation").projectDir = file("../../packages/kmp-foundation")
project(":kmp-foundation-ui").projectDir = file("../../packages/kmp-foundation/ui")
