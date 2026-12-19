import org.gradle.api.artifacts.VersionCatalogsExtension
import org.jetbrains.compose.ComposeExtension
import org.jetbrains.compose.resources.ResourcesExtension
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("org.jetbrains.kotlin.multiplatform")
    id("com.android.kotlin.multiplatform.library")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.compose")
}

val libs = extensions.getByType<VersionCatalogsExtension>().named("libs")

kotlin {
    android {
        compileSdk {
            version = release(37) {
                minorApiLevel = 2
            }
        }
        minSdk = 26
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
        }
        androidResources.enable = true
    }

    iosArm64()
    iosSimulatorArm64()

    sourceSets {
        commonMain.dependencies {
            api(libs.findLibrary("compose-runtime").get())
            api(libs.findLibrary("compose-foundation").get())
            api(libs.findLibrary("compose-ui").get())
            api(libs.findLibrary("compose-material3").get())
            api(libs.findLibrary("compose-resources").get())
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
        }
    }
}

/**
 * Compose picks a resource folder by the exact language code a device reports, unlike Android.
 * The translations are kept once in src/commonMain/composeResources; this adds the aliases
 * Compose needs: values-id (newer Android and iOS report Indonesian as "id", older Android as "in"),
 * values-zh / values-zh-rCN (Simplified Chinese), and values-b+zh+Hant (devices that report only
 * the script, such as zh-Hant-HK).
 */
val composeResourceSourceDir = layout.projectDirectory.dir("src/commonMain/composeResources")
if (composeResourceSourceDir.asFile.exists()) {
    val composeResourceDir = layout.buildDirectory.dir("generated/composeResourceSources")
    val composeResourceSources = tasks.register<Sync>("composeResourceSources") {
        from(composeResourceSourceDir)
        if (composeResourceSourceDir.dir("values-in").asFile.exists() &&
            !composeResourceSourceDir.dir("values-id").asFile.exists()
        ) {
            from(composeResourceSourceDir.dir("values-in")) { into("values-id") }
        }
        if (composeResourceSourceDir.dir("values-zh-rTW").asFile.exists() &&
            !composeResourceSourceDir.dir("values-b+zh+Hant").asFile.exists()
        ) {
            from(composeResourceSourceDir.dir("values-zh-rTW")) { into("values-b+zh+Hant") }
        }
        if (composeResourceSourceDir.dir("values-zh-rCN").asFile.exists() &&
            !composeResourceSourceDir.dir("values-zh").asFile.exists()
        ) {
            from(composeResourceSourceDir.dir("values-zh-rCN")) { into("values-zh") }
        }
        if (composeResourceSourceDir.dir("values-zh").asFile.exists() &&
            !composeResourceSourceDir.dir("values-zh-rCN").asFile.exists()
        ) {
            from(composeResourceSourceDir.dir("values-zh")) { into("values-zh-rCN") }
        }
        into(composeResourceDir)
    }
    // The resource tasks read the folder by path, so they need the copy to run first.
    tasks.matching { it.name.endsWith("ForCommonMain") && it.name != composeResourceSources.name }.configureEach {
        dependsOn(composeResourceSources)
    }
    extensions.configure<ComposeExtension> {
        (this as org.gradle.api.plugins.ExtensionAware).extensions.configure<ResourcesExtension>("resources") {
            customDirectory(
                sourceSetName = "commonMain",
                directoryProvider = composeResourceSources.flatMap { composeResourceDir },
            )
        }
    }
}
