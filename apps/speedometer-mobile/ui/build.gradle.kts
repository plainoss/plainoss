plugins {
    id("plainoss.kmp.ui")
}

/**
 * The app interface in Compose Multiplatform: live screen, gauges, sheets, trips, settings,
 * HUD, theme and strings, plus the session and stores behind them. Platform pieces (GPS,
 * alerts, keep-screen-on, Float) come in through [SpeedPlatform], LocationFeed and AlertSink,
 * so the iOS app reuses everything here.
 */
kotlin {
    android {
        namespace = "app.plainoss.speedometer.ui"
        minSdk = 31
        withHostTestBuilder {}
        withDeviceTestBuilder {
            sourceSetTreeName = "test"
        }.configure {
            instrumentationRunner = "app.plainoss.foundation.testing.EnglishTestRunner"
        }
    }

    // Built on macOS hosts only; other hosts skip these targets. The iOS app links this framework.
    listOf(iosArm64(), iosSimulatorArm64()).forEach { target ->
        target.binaries.framework {
            baseName = "SpeedometerUi"
            isStatic = true
        }
    }

    sourceSets {
        commonMain.dependencies {
            api(project(":shared"))
            implementation(project(":kmp-foundation-ui"))
            implementation(libs.jetbrains.navigationevent.compose)
            api(libs.jetbrains.lifecycle.viewmodel)
            api(libs.jetbrains.lifecycle.runtime.compose)
            api(libs.androidx.datastore.preferences.core)
            api(libs.kotlinx.coroutines.core)
            api(libs.okio)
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
    // The Android app's Float, picture-in-picture and notification use these strings too.
    publicResClass = true
    packageOfResClass = "app.plainoss.speedometer.resources"
    generateResClass = always
}
