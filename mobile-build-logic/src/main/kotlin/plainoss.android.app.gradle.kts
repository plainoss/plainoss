import com.github.triplet.gradle.androidpublisher.ReleaseStatus
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.github.triplet.play")
}

val releaseCode = providers.environmentVariable("ANDROID_VERSION_CODE").orElse("1").get().toInt()
require(releaseCode in 1..2100000000) { "ANDROID_VERSION_CODE must be between 1 and 2100000000" }
val releaseName = providers.environmentVariable("ANDROID_VERSION_NAME").orElse("0.1.0").get()
require(releaseName.isNotBlank()) { "ANDROID_VERSION_NAME must not be blank" }
val smokeTestAbi = providers.gradleProperty("plainoss.smokeTestAbi").orNull?.takeIf { it.isNotBlank() }

val signingVariables = listOf(
    "ANDROID_KEYSTORE_PATH",
    "ANDROID_KEYSTORE_PASSWORD",
    "ANDROID_KEY_ALIAS",
    "ANDROID_KEY_PASSWORD",
)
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
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }

    defaultConfig {
        minSdk = 26
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        versionCode = releaseCode
        versionName = releaseName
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
    }

    buildFeatures {
        compose = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    packaging {
        resources.excludes += setOf(
            "/META-INF/{AL2.0,LGPL2.1}",
            "/META-INF/*.version",
            "DebugProbesKt.bin",
        )
        // Uncompressed, page-aligned native libraries (16 KB pages on Android 15+ devices).
        jniLibs.useLegacyPackaging = false
    }

    lint {
        disable += "OldTargetApi"
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (hasReleaseSigning) signingConfig = signingConfigs.getByName("upload")
            ndk {
                if (smokeTestAbi != null) {
                    abiFilters.clear()
                    abiFilters += smokeTestAbi
                } else {
                    abiFilters += listOf("arm64-v8a", "armeabi-v7a")
                }
                debugSymbolLevel = "FULL"
            }
        }
    }
}

tasks.matching { it.name == "preReleaseBuild" }.configureEach {
    dependsOn(validateReleaseCredentials)
}

if (smokeTestAbi != null) {
    val activeSmokeTestAbi = smokeTestAbi
    val forbiddenBundleTasks = setOf(
        "packageReleaseBundle",
        "signReleaseBundle",
        "publishReleaseBundle",
        "bundleRelease",
    )
    val projectPrefix = if (path == ":") ":" else "$path:"
    val forbiddenPaths = forbiddenBundleTasks.mapTo(mutableSetOf()) { "$projectPrefix$it" }
    gradle.taskGraph.whenReady {
        val matched = allTasks.firstOrNull { it.path in forbiddenPaths }
        if (matched != null) {
            error("plainoss.smokeTestAbi=$activeSmokeTestAbi must not be set when running ${matched.path}")
        }
    }
}

play {
    useApplicationDefaultCredentials.set(true)
    defaultToAppBundles.set(true)
    track.set("internal")
    // New apps may need draft releases until their Console setup is complete.
    releaseStatus.set(
        providers.environmentVariable("PLAY_RELEASE_STATUS").orElse("completed").map {
            ReleaseStatus.valueOf(it.uppercase())
        }
    )
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}
