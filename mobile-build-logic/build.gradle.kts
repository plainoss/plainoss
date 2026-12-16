plugins {
    `kotlin-dsl`
}

dependencies {
    implementation(libs.android.gradle.plugin)
    implementation(libs.kotlin.gradle.plugin)
    implementation(libs.compose.compiler.gradle.plugin)
    implementation(libs.compose.multiplatform.gradle.plugin)
    implementation(libs.play.android.publisher)
    implementation(libs.play.publisher.gradle.plugin)
    implementation(libs.skie.gradle.plugin)
    implementation(libs.roborazzi.gradle.plugin)
}
