plugins {
    id("plainoss.kmp.apple.framework")
}

kotlin {
    android {
        namespace = "app.plainoss.arruler.shared"
    }

    sourceSets {
        commonMain.dependencies {
            api(libs.kotlinx.coroutines.core)
        }
        iosMain.dependencies {
            implementation(libs.kotlinx.serialization.json)
        }
        commonTest.dependencies {
            implementation(libs.kotlinx.coroutines.test)
        }
    }
}
