plugins {
    id("plainoss.kmp.jvm")
    alias(libs.plugins.kotlin.serialization)
}

// Fakes for host tests: an in-memory signalling server (same routing as the Worker) and fake phones.
kotlin {
    sourceSets {
        jvmMain.dependencies {
            api(project(":shared"))
            api(libs.ktor.client.mock)
            api(libs.kotlinx.coroutines.test)
        }
    }
}
