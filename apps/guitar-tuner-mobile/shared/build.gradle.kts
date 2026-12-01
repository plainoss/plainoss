import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.multiplatform.library)
}

// iOS targets compile the same common code for the future iOS app; off by default to keep
// Android builds fast. Enable with -Ptuner.ios=true (needs a Mac with Xcode).
val withIos = providers.gradleProperty("tuner.ios").orNull == "true"

kotlin {
    android {
        namespace = "app.plainoss.tuner.shared"
        compileSdk = 37
        minSdk = 26
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
        }
    }

    // Runs common pitch and tuner tests on the host without an Android device.
    jvm {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
        }
    }

    if (withIos) {
        iosArm64()
        iosSimulatorArm64()
    }

    sourceSets {
        commonMain.dependencies {
            api(libs.kotlinx.coroutines.core)
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.kotlinx.coroutines.test)
        }
    }
}
