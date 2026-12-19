plugins {
    id("plainoss.kmp.shared")
}

kotlin {
    android {
        namespace = "app.plainoss.tuner.shared"
    }

    sourceSets {
        commonMain.dependencies {
            api(libs.kotlinx.coroutines.core)
        }
        commonTest.dependencies {
            implementation(libs.kotlinx.coroutines.test)
        }
    }
}
