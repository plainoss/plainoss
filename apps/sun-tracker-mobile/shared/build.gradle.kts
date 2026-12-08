plugins {
    id("plainoss.kmp.shared")
}

kotlin {
    android {
        namespace = "app.plainoss.suntracker.shared"
    }

    sourceSets {
        commonMain.dependencies {
            api(libs.kotlinx.datetime)
        }
    }
}
