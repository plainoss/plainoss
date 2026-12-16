plugins {
    id("plainoss.kmp.apple.framework")
}

kotlin {
    android {
        namespace = "app.plainoss.speedometer.shared"
    }

    sourceSets {
        commonMain.dependencies {
            api(libs.kotlinx.coroutines.core)
            // Keep DataStore and Okio internal to :shared so neither leaks into SpeedometerShared's Swift API.
            implementation(libs.androidx.datastore.preferences.core)
            implementation(libs.okio)
        }
        commonTest.dependencies {
            implementation(libs.kotlinx.coroutines.test)
        }
        jvmTest.dependencies {
            implementation(libs.kotlinx.coroutines.test)
        }
    }
}
