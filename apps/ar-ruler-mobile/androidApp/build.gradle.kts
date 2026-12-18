plugins {
    id("plainoss.android.app")
    id("plainoss.android.roborazzi")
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
    implementation(project(":shared"))
    implementation(project(":kmp-foundation-compose"))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.google.arcore)
    debugImplementation(libs.androidx.compose.ui.tooling)

    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.junit)
    androidTestImplementation(libs.androidx.test.rules)
    androidTestImplementation(libs.androidx.test.espresso.core)
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)

    testImplementation(kotlin("test-junit"))
    testImplementation(libs.kotlinx.coroutines.test)
}
