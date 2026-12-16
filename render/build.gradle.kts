plugins {
    alias(libs.plugins.kotlin.jvm)
}

dependencies {
    api(project(":core:model"))
    // Skia (über Skiko, inkl. nativer Bibliotheken) für Bildschirm und Export
    api(libs.compose.ui)
    testImplementation(project(":core:erm-import"))
}
