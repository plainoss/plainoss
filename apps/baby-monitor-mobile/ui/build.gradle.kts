import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.multiplatform.library)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.compose.multiplatform)
}

// iOS targets need a Mac with Xcode; enable with -Pbm.ios=true (the iOS build script sets it).
val withIos = providers.gradleProperty("bm.ios").orNull == "true"

kotlin {
    android {
        namespace = "app.plainoss.babymonitor.ui"
        compileSdk = 37
        minSdk = 26
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
        }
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
                baseName = "BabyMonitorKit"
                isStatic = true
                // Swift implements the platform interfaces declared in :shared.
                export(project(":shared"))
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
            implementation(libs.qrose)
            implementation(libs.kotlinx.datetime)
        }
        androidMain.dependencies {
            implementation(libs.androidx.activity.compose)
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
        }
        jvmTest.dependencies {
            implementation(libs.compose.ui.test)
            implementation(compose.desktop.currentOs)
            implementation(project(":testkit"))
        }
    }
}

compose.resources {
    packageOfResClass = "app.plainoss.babymonitor.ui.res"
    publicResClass = false
}

tasks.named<Test>("jvmTest") {
    systemProperty("java.awt.headless", "true")
    systemProperty("skiko.renderApi", "SOFTWARE")
    systemProperty("bm.screensDir", layout.buildDirectory.dir("screens").get().asFile.absolutePath)
    // Store screenshots render only on request: -Pbm.storeShots=true [-Pbm.storeLocales=de-DE,ar]
    systemProperty("bm.storeShots", providers.gradleProperty("bm.storeShots").orElse("false").get())
    systemProperty("bm.storeLocales", providers.gradleProperty("bm.storeLocales").orElse("").get())
    systemProperty("bm.listingsDir", rootProject.file("androidApp/src/main/play/listings").absolutePath)
    // Locale("in") stays "in" (Android's code for Indonesian, used by values-in).
    systemProperty("java.locale.useOldISOCodes", "true")
}
