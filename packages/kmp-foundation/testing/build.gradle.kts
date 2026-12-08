plugins {
    id("plainoss.kmp.shared")
}

layout.buildDirectory.set(rootProject.layout.buildDirectory.dir("kmp-foundation-testing"))

kotlin {
    android {
        namespace = "app.plainoss.foundation.testing"
    }

    sourceSets {
        androidMain.dependencies {
            implementation(libs.androidx.test.runner)
        }
    }
}
