plugins {
    id("plainoss.kmp.apple.framework")
}

kotlin {
    android {
        namespace = "app.plainoss.suntracker.shared"
    }

    sourceSets {
        commonMain.dependencies {
            api(libs.kotlinx.datetime)
            implementation(libs.androidx.datastore.preferences.core)
        }
        commonTest.dependencies {
            implementation(libs.kotlinx.coroutines.test)
        }
    }
}
