plugins {
    id("plainoss.android.app")
    alias(libs.plugins.kotlin.serialization)
}

// Signalling server. Debug builds talk to `wrangler dev` on the host (10.0.2.2 is the host as seen from the
// emulator); pass -Pbm.signalUrl=https://… to point a debug build elsewhere (a phone on the LAN, staging).
val debugSignalUrl = providers.gradleProperty("bm.signalUrl").orElse("http://10.0.2.2:8787").get()
val releaseSignalUrl = "https://babymonitor.plainoss.app"
/** `-Pbm.abi=arm64-v8a` builds for that one ABI only: a much smaller APK for quick installs on a test phone. */
val onlyAbi: String? = providers.gradleProperty("bm.abi").orNull?.takeIf { it.isNotBlank() }
    ?: providers.gradleProperty("plainoss.smokeTestAbi").orNull?.takeIf { it.isNotBlank() }

fun quoted(value: String) = "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

android {
    namespace = "app.plainoss.babymonitor"

    defaultConfig {
        applicationId = "app.plainoss.babymonitor"
        targetSdk = 37
        buildConfigField("String", "SIGNAL_URL", quoted(releaseSignalUrl))
        ndk {
            // Phones only: 64- and 32-bit ARM. Debug adds x86_64 for desktop emulators.
            abiFilters += onlyAbi?.let { listOf(it) } ?: listOf("arm64-v8a", "armeabi-v7a")
        }
    }

    androidResources {
        // The YAMNet model is memory-mapped straight from the APK (and barely compresses anyway).
        noCompress += "tflite"
    }

    buildFeatures {
        buildConfig = true
    }

    buildTypes {
        debug {
            buildConfigField("String", "SIGNAL_URL", quoted(debugSignalUrl))
            if (onlyAbi == null) ndk.abiFilters += "x86_64"
        }
        release {
            if (onlyAbi != null) {
                ndk.abiFilters.clear()
                ndk.abiFilters += onlyAbi
            }
        }
    }

    lint {
        // Phones only: ChromeOS devices on x86_64 aren't a target (debug builds still include it for emulators).
        disable += "ChromeOsAbiSupport"
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }

    // The alert benchmark (androidTest AlertBenchTest) reads the clips of tools/fetch-bench-sounds.py from the
    // test APK. Opt in with -Pbm.benchSounds: they are ~400 MB and third-party licensed, so other builds never bundle them.
    if (providers.gradleProperty("bm.benchSounds").isPresent) {
        sourceSets.getByName("androidTest").assets.directories.add("../bench-sounds")
    }
}

dependencies {
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.process)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.datetime)
    implementation(libs.ktor.client.core)
    implementation(libs.ktor.client.websockets)
    implementation(libs.ktor.client.okhttp)
    implementation(libs.qrose)
    implementation(libs.webrtc)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)
    implementation(libs.androidx.fragment)
    implementation(libs.androidx.appcompat)
    implementation(libs.zxing.core)
    implementation(libs.litert) {
        // litert 2.4.1 pulls in com.google.android.play:ai-delivery (alpha), which transitively adds asset-delivery,
        // WorkManager, Room, FOREGROUND_SERVICE_DATA_SYNC, and RECEIVE_BOOT_COMPLETED. Under R8, WorkDatabase_Impl is
        // stripped and androidx.startup crashes on every cold launch before Application.onCreate. We bundle YAMNet
        // directly in assets and only use org.tensorflow.lite.Interpreter.
        exclude(group = "com.google.android.play", module = "ai-delivery")
    }
    debugImplementation(libs.androidx.compose.ui.tooling)

    testImplementation(kotlin("test-junit"))
    testImplementation("org.json:json:20240303")
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.ktor.client.mock)

    androidTestImplementation(kotlin("test-junit"))
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.test.espresso.core)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.junit)
    androidTestImplementation(libs.androidx.test.rules)
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.kotlinx.coroutines.test)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
