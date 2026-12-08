plugins {
    id("plainoss.android.app")
}

android {
    namespace = "app.plainoss.arruler"

    defaultConfig {
        applicationId = "app.plainoss.arruler"
        // targetSdk 36 matches Play's requirement and testable emulator images.
        targetSdk = 36
        manifestPlaceholders["arCoreRequired"] = "true"
        manifestPlaceholders["arCoreMode"] = "required"
    }

    buildFeatures {
        buildConfig = true
    }

    buildTypes {
        debug {
            manifestPlaceholders["arCoreRequired"] = "false"
            manifestPlaceholders["arCoreMode"] = "optional"
        }
    }
}

dependencies {
    implementation(project(":ui"))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(platform(libs.androidx.compose.bom))
    // Storage, photo and sharing tests; the interface's UI tests live in :ui.
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.junit)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.google.arcore)
    debugImplementation(libs.androidx.compose.ui.tooling)
}
