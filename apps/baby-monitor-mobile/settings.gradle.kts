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

rootProject.name = "baby-monitor-mobile"

// shared: protocol, pairing, noise detection and session engines (pure Kotlin).
// ui: Compose Multiplatform screens for Android and iOS. androidApp: Android platform layer.
// iosApp (Xcode, not Gradle): iOS platform layer.
include(":shared", ":ui", ":androidApp", ":testkit", ":kmp-foundation", ":kmp-foundation-ui")
project(":kmp-foundation").projectDir = file("../../packages/kmp-foundation")
project(":kmp-foundation-ui").projectDir = file("../../packages/kmp-foundation/ui")
