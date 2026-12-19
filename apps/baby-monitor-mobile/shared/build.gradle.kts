plugins {
    id("plainoss.kmp.shared")
    alias(libs.plugins.kotlin.serialization)
}

kotlin {
    android {
        namespace = "app.plainoss.babymonitor.shared"
    }

    sourceSets {
        commonMain.dependencies {
            implementation(project(":kmp-foundation"))
            api(libs.kotlinx.coroutines.core)
            api(libs.kotlinx.serialization.json)
            implementation(libs.ktor.client.core)
            implementation(libs.ktor.client.websockets)
        }
        commonTest.dependencies {
            implementation(libs.kotlinx.coroutines.test)
            implementation(libs.ktor.client.mock)
        }
        jvmTest.dependencies {
            implementation(project(":testkit"))
            // A real WebSocket server on localhost for KtorWsFactory's tests.
            implementation(libs.ktor.server.cio)
            implementation(libs.ktor.server.websockets)
        }
        androidMain.dependencies {
            implementation(libs.ktor.client.okhttp)
        }
        jvmMain.dependencies {
            implementation(libs.ktor.client.okhttp)
        }
        iosMain.dependencies {
            implementation(libs.ktor.client.darwin)
        }
    }
}
