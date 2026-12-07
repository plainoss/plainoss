import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.kotlin.serialization)
}

// Fakes for host tests: an in-memory signalling server (same routing as the Worker) and fake phones.
kotlin {
    jvm {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
        }
    }
    sourceSets {
        jvmMain.dependencies {
            api(project(":shared"))
            api(libs.ktor.client.mock)
            api(libs.kotlinx.coroutines.test)
        }
    }
}
