import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.play.publisher)
}

val releaseCode = providers.environmentVariable("ANDROID_VERSION_CODE").orElse("1").get().toInt()
require(releaseCode in 1..2100000000) { "ANDROID_VERSION_CODE must be between 1 and 2100000000" }
val releaseName = providers.environmentVariable("ANDROID_VERSION_NAME").orElse("0.1.0").get()
require(releaseName.isNotBlank()) { "ANDROID_VERSION_NAME must not be blank" }

// Signalling server. Debug builds talk to `wrangler dev` on the host (10.0.2.2 is the host as seen from the
// emulator); pass -Pbm.signalUrl=https://… to point a debug build elsewhere (a phone on the LAN, staging).
val debugSignalUrl = providers.gradleProperty("bm.signalUrl").orElse("http://10.0.2.2:8787").get()
val releaseSignalUrl = "https://babymonitor.plainoss.app"
/** `-Pbm.abi=arm64-v8a` builds for that one ABI only: a much smaller APK for quick installs on a test phone. */
val onlyAbi: String? = providers.gradleProperty("bm.abi").orNull

fun quoted(value: String) = "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

val signingVariables = listOf("ANDROID_KEYSTORE_PATH", "ANDROID_KEYSTORE_PASSWORD", "ANDROID_KEY_ALIAS", "ANDROID_KEY_PASSWORD")
val signingValues = signingVariables.associateWith { providers.environmentVariable(it).orNull }
val hasReleaseSigning = signingValues.values.all { !it.isNullOrBlank() }
val validateReleaseCredentials = tasks.register("validateReleaseCredentials") {
    // Plain local values keep the task compatible with the configuration cache.
    val signingReady = hasReleaseSigning
    val required = signingVariables.joinToString()
    doLast {
        check(signingReady) { "Release signing requires: $required" }
    }
}

android {
    namespace = "app.plainoss.babymonitor"
    compileSdk = 37

    defaultConfig {
        applicationId = "app.plainoss.babymonitor"
        minSdk = 26
        targetSdk = 37
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        versionCode = releaseCode
        versionName = releaseName
        buildConfigField("String", "SIGNAL_URL", quoted(releaseSignalUrl))
        ndk {
            // Phones only: 64- and 32-bit ARM. Debug adds x86_64 for desktop emulators.
            abiFilters += onlyAbi?.let { listOf(it) } ?: listOf("arm64-v8a", "armeabi-v7a")
        }
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("upload") {
                storeFile = file(signingValues.getValue("ANDROID_KEYSTORE_PATH")!!)
                storePassword = signingValues.getValue("ANDROID_KEYSTORE_PASSWORD")
                keyAlias = signingValues.getValue("ANDROID_KEY_ALIAS")
                keyPassword = signingValues.getValue("ANDROID_KEY_PASSWORD")
            }
        }
    }

    androidResources {
        // English plus the 20 translated languages; drops libraries' other translations.
        localeFilters += listOf(
            "en", "ar", "bn", "de", "es", "fr", "hi", "in", "it", "ja", "ko",
            "mr", "pt", "ru", "ta", "te", "tr", "ur", "vi", "zh-rCN", "zh-rTW",
        )
        // Lists the languages in Android's per-app language settings.
        generateLocaleConfig = true
        // The YAMNet model is memory-mapped straight from the APK (and barely compresses anyway).
        noCompress += "tflite"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    packaging {
        resources.excludes += listOf("/META-INF/{AL2.0,LGPL2.1}", "DebugProbesKt.bin", "META-INF/*.version")
        // Uncompressed, page-aligned native libraries (16 KB pages on Android 15+ devices).
        jniLibs.useLegacyPackaging = false
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
            buildConfigField("String", "SIGNAL_URL", quoted(debugSignalUrl))
            if (onlyAbi == null) ndk.abiFilters += "x86_64"
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (hasReleaseSigning) signingConfig = signingConfigs.getByName("upload")
            ndk.debugSymbolLevel = "FULL"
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
        sourceSets.getByName("androidTest").assets.srcDir("../bench-sounds")
    }
}

tasks.matching { it.name == "preReleaseBuild" }.configureEach {
    dependsOn(validateReleaseCredentials)
}

play {
    useApplicationDefaultCredentials.set(true)
    defaultToAppBundles.set(true)
    track.set("internal")
    // New apps may need draft releases until their Console setup is complete.
    releaseStatus.set(
        providers.environmentVariable("PLAY_RELEASE_STATUS").orElse("completed").map {
            com.github.triplet.gradle.androidpublisher.ReleaseStatus.valueOf(it.uppercase())
        }
    )
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(project(":shared"))
    implementation(project(":ui"))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.process)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.webrtc)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)
    implementation(libs.androidx.fragment)
    implementation(libs.androidx.appcompat)
    implementation(libs.zxing.core)
    implementation(libs.litert)

    testImplementation(kotlin("test-junit"))

    androidTestImplementation(kotlin("test-junit"))
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.junit)
    androidTestImplementation(libs.kotlinx.coroutines.test)
}
