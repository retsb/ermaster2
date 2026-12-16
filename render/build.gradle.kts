plugins {
    alias(libs.plugins.kotlin.jvm)
}

dependencies {
    api(project(":core:model"))
    // Skia (via Skiko, including native libraries) for screen and export
    api(libs.compose.ui)
    testImplementation(project(":core:erm-import"))
}
