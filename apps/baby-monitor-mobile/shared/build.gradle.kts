plugins {
    id("plainoss.kmp.apple.framework")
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
            implementation(libs.kotlinx.datetime)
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

skie {
    features {
        // Keep platform bridge enums (AlarmKind, Permission, PeerRole, PeerState) as classic ObjC/Kotlin enums
        // so the 3,939-LOC Swift WebRTC/audio/camera layer compiles cleanly without enum-interop churn.
        group("app.plainoss.babymonitor.platform") {
            co.touchlab.skie.configuration.EnumInterop.Enabled(false)
        }
    }
}
