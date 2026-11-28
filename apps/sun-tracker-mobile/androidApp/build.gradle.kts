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
// Satellite imagery for the Map tab: an XYZ tile URL template ({z}/{x}/{y}), its attribution and
// its native maximum zoom. The default is EOX Sentinel-2 cloudless 2016 (CC BY 4.0, no key,
// 10 m pixels). A sharper keyed source (e.g. Esri World Imagery) can be set as Gradle properties
// in ~/.gradle/gradle.properties or environment variables, so its key stays out of the repository.
val satelliteTiles = providers.gradleProperty("sunTracker.satelliteTiles")
    .orElse(providers.environmentVariable("SUN_TRACKER_SATELLITE_TILES"))
    .orElse("https://tiles.maps.eox.at/wmts/1.0.0/s2cloudless_3857/default/g/{z}/{y}/{x}.jpg").get()
val satelliteAttribution = providers.gradleProperty("sunTracker.satelliteAttribution")
    .orElse(providers.environmentVariable("SUN_TRACKER_SATELLITE_ATTRIBUTION"))
    .orElse("Sentinel-2 cloudless 2016 by EOX IT Services GmbH (contains modified Copernicus Sentinel data 2016), CC BY 4.0").get()
val satelliteMaxZoom = providers.gradleProperty("sunTracker.satelliteMaxZoom")
    .orElse(providers.environmentVariable("SUN_TRACKER_SATELLITE_MAX_ZOOM")).orElse("14").get().toInt()
// Google Maps SDK key for the Map tab. Create it in Google Cloud (Maps SDK for Android enabled,
// restricted to this app's package names and signing certificates) and set it in
// ~/.gradle/gradle.properties or the environment; never commit it. Without a key, or on phones
// without Google Play services, the app uses MapLibre with OpenFreeMap instead.
val mapsApiKey = providers.gradleProperty("sunTracker.mapsApiKey")
    .orElse(providers.environmentVariable("SUN_TRACKER_MAPS_API_KEY")).orElse("").get()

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
    namespace = "app.plainoss.suntracker"
    compileSdk = 37

    defaultConfig {
        applicationId = "app.plainoss.suntracker"
        minSdk = 26
        targetSdk = 36
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        versionCode = releaseCode
        versionName = releaseName
        buildConfigField("String", "SATELLITE_TILES", quoted(satelliteTiles))
        buildConfigField("String", "SATELLITE_ATTRIBUTION", quoted(satelliteAttribution))
        buildConfigField("int", "SATELLITE_MAX_ZOOM", satelliteMaxZoom.toString())
        buildConfigField("String", "MAPS_API_KEY", quoted(mapsApiKey))
        manifestPlaceholders["mapsApiKey"] = mapsApiKey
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

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
        release {
            isMinifyEnabled = false
            if (hasReleaseSigning) signingConfig = signingConfigs.getByName("upload")
            ndk.debugSymbolLevel = "FULL"
        }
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
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    // Compose still pulls Espresso 3.5, whose input injection fails on Android 17.
    androidTestImplementation(libs.androidx.test.espresso.core)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.junit)
    debugImplementation("androidx.compose.ui:ui-test-manifest")
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.maplibre.android)
    implementation(libs.google.play.services.maps)
    // Play services maps pulls in Fragment 1.0; permission results need 1.3 or newer.
    implementation(libs.androidx.fragment)
    testImplementation(kotlin("test-junit"))
    testImplementation(libs.kotlinx.coroutines.test)
    debugImplementation(libs.androidx.compose.ui.tooling)
}
