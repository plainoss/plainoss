import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.multiplatform.library)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.compose.multiplatform)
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
            instrumentationRunner = "app.plainoss.arruler.ui.EnglishTestRunner"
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
            api(libs.compose.multiplatform.runtime)
            api(libs.compose.multiplatform.foundation)
            api(libs.compose.multiplatform.ui)
            api(libs.compose.multiplatform.material3)
            api(libs.compose.multiplatform.resources)
            implementation(libs.jetbrains.navigationevent.compose)
            implementation(libs.compose.multiplatform.ui.tooling.preview)
            api(libs.kotlinx.coroutines.core)
        }
        // The iOS store keeps history as JSON in UserDefaults; only the JSON tree API is used.
        iosMain.dependencies {
            implementation(libs.kotlinx.serialization.json)
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
        }
        getByName("androidDeviceTest").dependencies {
            implementation(libs.androidx.test.runner)
            implementation(libs.androidx.test.junit)
            // Compose still pulls Espresso 3.5, whose input injection fails on Android 17.
            implementation(libs.androidx.test.espresso.core)
            // The test activity must provide the navigation event dispatcher behind BackHandler.
            implementation(libs.androidx.activity.compose)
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
    // The Android app resolves strings outside this module (AR status, share captions, photos).
    publicResClass = true
    packageOfResClass = "app.plainoss.arruler.resources"
    generateResClass = always
}
