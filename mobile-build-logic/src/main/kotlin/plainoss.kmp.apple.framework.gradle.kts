import org.gradle.api.artifacts.VersionCatalogsExtension

plugins {
    id("plainoss.kmp.shared")
    id("co.touchlab.skie")
}

val libs = extensions.getByType<VersionCatalogsExtension>().named("libs")

val rawToolName = rootProject.name.removeSuffix("-mobile")
val pascalToolName = rawToolName.split("-", "_")
    .filter { it.isNotEmpty() }
    .joinToString("") { part -> part.replaceFirstChar { it.uppercaseChar() } }
val frameworkBaseName = providers.gradleProperty("plainoss.apple.frameworkBaseName")
    .orElse("${pascalToolName}Kit")
    .get()
val frameworkBundleId = "app.plainoss.${rawToolName.replace("-", "").replace("_", "")}.shared"
val hasFoundation = findProject(":kmp-foundation") != null

kotlin {
    listOf(iosArm64(), iosSimulatorArm64()).forEach { target ->
        target.binaries.framework {
            baseName = frameworkBaseName
            isStatic = true
            binaryOption("bundleId", frameworkBundleId)
            if (hasFoundation) {
                export(project(":kmp-foundation"))
            }
        }
    }

    sourceSets {
        commonMain.dependencies {
            if (hasFoundation) {
                api(project(":kmp-foundation"))
            }
            api(libs.findLibrary("kotlinx-coroutines-core").get())
        }
    }
}

skie {
    analytics {
        enabled.set(false)
    }
}
