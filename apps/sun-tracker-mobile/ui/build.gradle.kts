plugins {
    id("plainoss.kmp.ui")
}

/**
 * The whole app interface in Compose Multiplatform: screens, theme, strings and app state.
 * Platform pieces (map, camera, sensors, location, storage) come in through [SunPlatform]
 * and the app's own implementations, so an iOS app reuses everything here.
 */
kotlin {
    android {
        namespace = "app.plainoss.suntracker.ui"
        withHostTestBuilder {}
        withDeviceTestBuilder {
            sourceSetTreeName = "test"
        }.configure {
            instrumentationRunner = "app.plainoss.foundation.testing.EnglishTestRunner"
        }
    }

    // Built on macOS hosts only; other hosts skip these targets. The framework is what an iOS
    // app links; building it also proves the Compose libraries link together on iOS.
    listOf(iosArm64(), iosSimulatorArm64()).forEach { target ->
        target.binaries.framework {
            baseName = "SunTrackerUi"
            isStatic = true
        }
    }

    sourceSets {
        commonMain.dependencies {
            api(project(":shared"))
            implementation(project(":kmp-foundation-ui"))
            implementation(libs.compose.ui.tooling.preview)
            api(libs.jetbrains.lifecycle.viewmodel)
            api(libs.jetbrains.lifecycle.runtime.compose)
            api(libs.androidx.datastore.preferences.core)
            api(libs.kotlinx.coroutines.core)
        }
        commonTest.dependencies {
            implementation(libs.kotlinx.coroutines.test)
        }
        getByName("androidDeviceTest").dependencies {
            implementation(project(":kmp-foundation-testing"))
            implementation(libs.androidx.test.runner)
            implementation(libs.androidx.test.junit)
            // Compose still pulls Espresso 3.5, whose input injection fails on Android 17.
            implementation(libs.androidx.test.espresso.core)
            implementation(project.dependencies.platform(libs.androidx.compose.bom))
            implementation(libs.androidx.compose.ui.test.junit4)
            implementation(libs.androidx.compose.ui.test.manifest)
        }
    }
}

compose.resources {
    // The Android app reads a few strings outside Compose (place names from the geocoder).
    publicResClass = true
    packageOfResClass = "app.plainoss.suntracker.resources"
    generateResClass = always
}
