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

include(":shared", ":androidApp", ":kmp-foundation")
project(":kmp-foundation").projectDir = file("../../packages/kmp-foundation")
