import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.multiplatform.library)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.compose.multiplatform)
}

/**
 * The whole app interface in Compose Multiplatform: screens, theme, strings and app state.
 * Platform pieces (map, camera, sensors, location, storage) come in through [SunPlatform]
 * and the app's own implementations, so an iOS app reuses everything here.
 */
kotlin {
    android {
        namespace = "app.plainoss.suntracker.ui"
        compileSdk = 37
        minSdk = 26
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
        }
        // Compose resources are packed as Android assets.
        androidResources.enable = true
        withHostTestBuilder {}
        withDeviceTestBuilder {
            sourceSetTreeName = "test"
        }.configure {
            instrumentationRunner = "app.plainoss.suntracker.ui.EnglishTestRunner"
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
            api(libs.compose.multiplatform.runtime)
            api(libs.compose.multiplatform.foundation)
            api(libs.compose.multiplatform.ui)
            api(libs.compose.multiplatform.material3)
            api(libs.compose.multiplatform.resources)
            implementation(libs.jetbrains.navigationevent.compose)
            implementation(libs.compose.multiplatform.ui.tooling.preview)
            api(libs.jetbrains.lifecycle.viewmodel)
            api(libs.jetbrains.lifecycle.runtime.compose)
            api(libs.androidx.datastore.preferences.core)
            api(libs.kotlinx.coroutines.core)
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
            implementation("androidx.compose.ui:ui-test-junit4")
            implementation("androidx.compose.ui:ui-test-manifest")
        }
    }
}

/**
 * Compose picks a resource folder by the exact language code a device reports, unlike Android.
 * The translations are kept once in src/commonMain/composeResources; this adds the two copies
 * Compose needs: values-id (newer Android reports Indonesian as "id", older as "in") and
 * values-b+zh+Hant (devices that report only the script, such as zh-Hant-HK).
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
    // The Android app reads a few strings outside Compose (place names from the geocoder).
    publicResClass = true
    packageOfResClass = "app.plainoss.suntracker.resources"
    generateResClass = always
}
