import com.android.build.api.dsl.ApplicationExtension
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import org.gradle.api.artifacts.VersionCatalogsExtension

plugins {
    id("io.github.takahirom.roborazzi")
}

val libs = extensions.getByType<VersionCatalogsExtension>().named("libs")

pluginManager.withPlugin("com.android.application") {
    extensions.configure<ApplicationExtension> {
        testOptions {
            unitTests.isIncludeAndroidResources = true
        }
    }
}

roborazzi {
    // Required for Gradle 9 configuration cache isolation across variant tasks.
    @OptIn(ExperimentalRoborazziApi::class)
    separateOutputDirs.set(true)
    outputDir.set(layout.projectDirectory.dir("src/test/roborazzi"))
}

tasks.withType<Test>().configureEach {
    maxHeapSize = "2g"
    systemProperty("user.language", "en")
    systemProperty("user.country", "US")
    systemProperty("user.timezone", "UTC")
    jvmArgs(
        "--add-opens=java.base/java.lang=ALL-UNNAMED",
        "--add-opens=java.base/java.util=ALL-UNNAMED",
        "--add-opens=java.base/java.io=ALL-UNNAMED",
        "--add-opens=java.base/java.net=ALL-UNNAMED",
        "--add-opens=java.base/java.security=ALL-UNNAMED",
        "--add-opens=java.base/java.text=ALL-UNNAMED",
        "--add-opens=java.base/jdk.internal.access=ALL-UNNAMED",
        "--add-opens=java.desktop/java.awt.font=ALL-UNNAMED",
    )
}

dependencies {
    add("testImplementation", libs.findLibrary("junit").get())
    add("testImplementation", libs.findLibrary("robolectric").get())
    add("testImplementation", libs.findLibrary("roborazzi").get())
    add("testImplementation", libs.findLibrary("roborazzi-compose").get())
    add("testImplementation", libs.findLibrary("roborazzi-junit-rule").get())
    add("testImplementation", platform(libs.findLibrary("androidx-compose-bom").get()))
    add("testImplementation", libs.findLibrary("androidx-compose-ui-test-junit4").get())
    add("debugImplementation", libs.findLibrary("androidx-compose-ui-test-manifest").get())
}
