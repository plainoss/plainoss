plugins {
    id("plainoss.kmp.ui")
}

/**
 * The whole app interface in Compose Multiplatform: the measuring screen, history, settings,
 * theme and strings. The AR session, storage, sharing and permissions come in through
 * [app.plainoss.arruler.platform.RulerPlatform] and the app's own implementations, so an iOS
 * app reuses everything here.
 */
kotlin {
    android {
        namespace = "app.plainoss.arruler.ui"
        withHostTestBuilder {}
        withDeviceTestBuilder {
            sourceSetTreeName = "test"
        }.configure {
            instrumentationRunner = "app.plainoss.foundation.testing.EnglishTestRunner"
        }
    }

    // Built on macOS hosts only; other hosts skip these targets. The iOS app in iosApp/ links this
    // framework and calls MainViewController with its Swift ARKit bridge.
    listOf(iosArm64(), iosSimulatorArm64()).forEach { target ->
        target.binaries.framework {
            baseName = "ArRulerUi"
            isStatic = true
        }
    }

    sourceSets {
        commonMain.dependencies {
            api(project(":shared"))
            implementation(project(":kmp-foundation-ui"))
            implementation(libs.compose.ui.tooling.preview)
            api(libs.kotlinx.coroutines.core)
        }
        // The iOS store keeps history as JSON in UserDefaults; only the JSON tree API is used.
        iosMain.dependencies {
            implementation(libs.kotlinx.serialization.json)
        }
        getByName("androidDeviceTest").dependencies {
            implementation(project(":kmp-foundation-testing"))
            implementation(libs.androidx.test.runner)
            implementation(libs.androidx.test.junit)
            // Compose still pulls Espresso 3.5, whose input injection fails on Android 17.
            implementation(libs.androidx.test.espresso.core)
            // The test activity must provide the navigation event dispatcher behind BackHandler.
            implementation(libs.androidx.activity.compose)
            implementation(project.dependencies.platform(libs.androidx.compose.bom))
            implementation(libs.androidx.compose.ui.test.junit4)
            implementation(libs.androidx.compose.ui.test.manifest)
        }
    }
}

compose.resources {
    // The Android app resolves strings outside this module (AR status, share captions, photos).
    publicResClass = true
    packageOfResClass = "app.plainoss.arruler.resources"
    generateResClass = always
}
