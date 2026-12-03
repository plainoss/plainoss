import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.multiplatform.library)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.compose.multiplatform)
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
        compileSdk = 37
        minSdk = 31
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
        }
        // Compose resources are packed as Android assets.
        androidResources.enable = true
        withHostTestBuilder {}
        withDeviceTestBuilder {
            sourceSetTreeName = "test"
        }.configure {
            instrumentationRunner = "app.plainoss.speedometer.ui.EnglishTestRunner"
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
            api(libs.compose.multiplatform.runtime)
            api(libs.compose.multiplatform.foundation)
            api(libs.compose.multiplatform.ui)
            api(libs.compose.multiplatform.material3)
            api(libs.compose.multiplatform.resources)
            implementation(libs.jetbrains.navigationevent.compose)
            api(libs.jetbrains.lifecycle.viewmodel)
            api(libs.jetbrains.lifecycle.runtime.compose)
            api(libs.androidx.datastore.preferences.core)
            api(libs.kotlinx.coroutines.core)
            api(libs.okio)
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.kotlinx.coroutines.test)
        }
        getByName("androidDeviceTest").dependencies {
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

/**
 * Compose picks a resource folder by the exact language code a device reports, unlike Android.
 * The translations are kept once in src/commonMain/composeResources; this adds the two copies
 * Compose needs: values-id (newer Android and iOS report Indonesian as "id", older Android as
 * "in") and values-b+zh+Hant (devices that report only the script, such as zh-Hant-HK).
 */
val composeResourceDir = layout.buildDirectory.dir("generated/composeResourceSources")
val composeResourceSources = tasks.register<Sync>("composeResourceSources") {
    val source = layout.projectDirectory.dir("src/commonMain/composeResources")
    from(source)
    from(source.dir("values-in")) { into("values-id") }
    from(source.dir("values-zh-rTW")) { into("values-b+zh+Hant") }
    into(composeResourceDir)
}
// The resource tasks read the folder by path, so they need the copy to run first.
tasks.matching { it.name.endsWith("ForCommonMain") && it.name != composeResourceSources.name }.configureEach {
    dependsOn(composeResourceSources)
}

compose.resources {
    customDirectory(
        sourceSetName = "commonMain",
        directoryProvider = composeResourceSources.flatMap { composeResourceDir },
    )
    // The Android app's Float, picture-in-picture and notification use these strings too.
    publicResClass = true
    packageOfResClass = "app.plainoss.speedometer.resources"
    generateResClass = always
}
