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

rootProject.name = "speedometer-mobile"

include(":shared", ":ui", ":androidApp", ":kmp-foundation", ":kmp-foundation-ui", ":kmp-foundation-testing")
project(":kmp-foundation").projectDir = file("../../packages/kmp-foundation")
project(":kmp-foundation-ui").projectDir = file("../../packages/kmp-foundation/ui")
project(":kmp-foundation-testing").projectDir = file("../../packages/kmp-foundation/testing")
