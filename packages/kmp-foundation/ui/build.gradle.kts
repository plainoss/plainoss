import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("plainoss.kmp.ui")
}

layout.buildDirectory.set(rootProject.layout.buildDirectory.dir("kmp-foundation-ui"))

kotlin {
    android {
        namespace = "app.plainoss.foundation.ui"
    }

    jvm {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
        }
    }

    sourceSets {
        commonMain.dependencies {
            api(project(":kmp-foundation"))
            implementation(libs.jetbrains.navigationevent.compose)
        }
    }
}
