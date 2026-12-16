plugins {
    id("plainoss.android.app")
    id("plainoss.android.roborazzi")
}

// Google Maps SDK key for the Map tab. Create it in Google Cloud (Maps SDK for Android enabled,
// restricted to this app's package names and signing certificates) and set it in
// ~/.gradle/gradle.properties or the environment; never commit it. Without a key, or on phones
// without Google Play services, the Map tab shows the sun data without a base map.
val mapsApiKey = providers.gradleProperty("sunTracker.mapsApiKey")
    .orElse(providers.environmentVariable("SUN_TRACKER_MAPS_API_KEY")).orElse("").get()

fun quoted(value: String) = "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

android {
    namespace = "app.plainoss.suntracker"

    defaultConfig {
        applicationId = "app.plainoss.suntracker"
        // targetSdk 36 meets Play's current requirement while we test against API 36 images.
        targetSdk = 36
        buildConfigField("String", "MAPS_API_KEY", quoted(mapsApiKey))
        manifestPlaceholders["mapsApiKey"] = mapsApiKey
    }

    buildFeatures {
        buildConfig = true
    }
}

dependencies {
    implementation(project(":shared"))
    implementation(project(":kmp-foundation-compose"))
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui.tooling.preview)
    debugImplementation(libs.androidx.compose.ui.tooling)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)
    implementation(libs.google.play.services.maps)
    // Play services maps pulls in Fragment 1.0, and camera-view pulls in AppCompat 1.1.0.
    implementation(libs.androidx.fragment)
    implementation(libs.androidx.appcompat)
    testImplementation(kotlin("test-junit"))
    testImplementation(libs.kotlinx.coroutines.test)
}
