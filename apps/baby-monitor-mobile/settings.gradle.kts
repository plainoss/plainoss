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
// androidApp: Android Compose M3 UI + platform layer.
// iosApp (Xcode, not Gradle): iOS SwiftUI UI + platform layer.
include(":shared", ":androidApp", ":testkit", ":kmp-foundation", ":kmp-foundation-compose")
project(":kmp-foundation").projectDir = file("../../packages/kmp-foundation")
project(":kmp-foundation-compose").projectDir = file("../../packages/kmp-foundation/compose")
