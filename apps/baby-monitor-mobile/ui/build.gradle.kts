import java.time.Duration
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("plainoss.kmp.ui")
}

kotlin {
    android {
        namespace = "app.plainoss.babymonitor.ui"
    }

    // Host target for UI logic tests and headless screen renders.
    jvm {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
        }
    }

    listOf(iosArm64(), iosSimulatorArm64()).forEach { target ->
        target.binaries.framework {
            baseName = "BabyMonitorKit"
            isStatic = true
            // Swift implements the platform interfaces declared in :shared.
            export(project(":shared"))
        }
    }

    sourceSets {
        commonMain.dependencies {
            api(project(":shared"))
            implementation(libs.qrose)
            implementation(libs.kotlinx.datetime)
        }
        androidMain.dependencies {
            implementation(libs.androidx.activity.compose)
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
    // Skip PNG dumps in CI where build/screens is unused: -Pbm.screens=false
    systemProperty("bm.screens", providers.gradleProperty("bm.screens").orElse("true").get())
    // Store screenshots render only on request: -Pbm.storeShots=true [-Pbm.storeLocales=de-DE,ar]
    systemProperty("bm.storeShots", providers.gradleProperty("bm.storeShots").orElse("false").get())
    systemProperty("bm.storeLocales", providers.gradleProperty("bm.storeLocales").orElse("").get())
    systemProperty("bm.listingsDir", rootProject.file("androidApp/src/main/play/listings").absolutePath)
    // Locale("in") stays "in" (Android's code for Indonesian, used by values-in).
    systemProperty("java.locale.useOldISOCodes", "true")
    // The renders take about a minute; fail well inside the job's limit if one gets stuck.
    timeout.set(Duration.ofMinutes(10))
    // Names each test as it starts, so a stuck render shows up in the CI log.
    testLogging {
        events("started", "passed", "skipped", "failed", "standard_error")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}
