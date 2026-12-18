plugins {
    id("plainoss.kmp.apple.framework")
}

kotlin {
    android {
        namespace = "app.plainoss.tuner.shared"
    }

    sourceSets {
        commonMain.dependencies {
            api(libs.kotlinx.coroutines.core)
        }
        iosMain.dependencies {
            // Keep DataStore internal to iosMain so it does not leak into PlainTunerShared's Swift API.
            implementation(libs.androidx.datastore.preferences.core)
        }
        commonTest.dependencies {
            implementation(libs.kotlinx.coroutines.test)
        }
    }
}
