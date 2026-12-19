plugins {
    id("plainoss.kmp.shared")
}

layout.buildDirectory.set(rootProject.layout.buildDirectory.dir("kmp-foundation"))

kotlin {
    android {
        namespace = "app.plainoss.foundation"
    }
}
