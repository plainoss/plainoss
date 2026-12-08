import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.multiplatform.library)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.compose.multiplatform)
}

val withIos = providers.gradleProperty("tuner.ios").orNull == "true"

kotlin {
    android {
        namespace = "app.plainoss.tuner.ui"
        compileSdk = 37
        minSdk = 26
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
        }
        // Compose Multiplatform resources (composeResources/) packed into Android assets.
        androidResources.enable = true
    }

    // Host target for UI logic tests and headless screen renders.
    jvm {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
        }
    }

    if (withIos) {
        listOf(iosArm64(), iosSimulatorArm64()).forEach { target ->
            target.binaries.framework {
                baseName = "TunerUi"
                isStatic = true
            }
        }
    }

    sourceSets {
        commonMain.dependencies {
            api(project(":shared"))
            api(libs.compose.runtime)
            api(libs.compose.foundation)
            api(libs.compose.ui)
            api(libs.compose.material3)
            implementation(libs.compose.resources)
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
        }
        if (withIos) {
            iosMain.dependencies {
                // Same Preferences file format as the Android app's DataStore, at a path on disk.
                implementation(libs.androidx.datastore.preferences.core)
            }
        }
        jvmTest.dependencies {
            implementation(libs.compose.ui.test)
            implementation(compose.desktop.currentOs)
        }
    }
}

/**
 * Compose picks a resource folder by the exact language code a device reports, unlike Android.
 * The translations are kept once in src/commonMain/composeResources; this adds the copies
 * Compose needs: values-id (newer Android reports Indonesian as "id", older as "in"),
 * values-zh (Simplified Chinese), and values-b+zh+Hant (devices that report only the script,
 * such as zh-Hant-HK).
 */
val composeResourceDir = layout.buildDirectory.dir("generated/composeResourceSources")
val composeResourceSources = tasks.register<Sync>("composeResourceSources") {
    val source = layout.projectDirectory.dir("src/commonMain/composeResources")
    from(source)
    from(source.dir("values-in")) { into("values-id") }
    from(source.dir("values-zh-rTW")) { into("values-b+zh+Hant") }
    from(source.dir("values-zh-rCN")) { into("values-zh") }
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
    packageOfResClass = "app.plainoss.tuner.ui.res"
    publicResClass = false
}

tasks.named<Test>("jvmTest") {
    systemProperty("java.awt.headless", "true")
    systemProperty("skiko.renderApi", "SOFTWARE")
    systemProperty("tuner.screensDir", layout.buildDirectory.dir("screens").get().asFile.absolutePath)
    // Store screenshots render only on request: -Ptuner.storeShots=true
    systemProperty("tuner.storeShots", providers.gradleProperty("tuner.storeShots").orElse("false").get())
    // Locale("in").language stays "in" (Android's code for Indonesian, used by values-in) for store renders.
    systemProperty("java.locale.useOldISOCodes", "true")
    // Optional subset for quick iteration: -Ptuner.storeLocales=de-DE,ar (default: every listing locale)
    systemProperty("tuner.storeLocales", providers.gradleProperty("tuner.storeLocales").orElse("").get())
    systemProperty("tuner.storeBatch", providers.gradleProperty("tuner.storeBatch").orElse("6").get())
}
