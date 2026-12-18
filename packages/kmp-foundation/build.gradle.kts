plugins {
    id("plainoss.kmp.shared")
}

layout.buildDirectory.set(rootProject.layout.buildDirectory.dir("kmp-foundation"))

kotlin {
    android {
        namespace = "app.plainoss.foundation"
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
