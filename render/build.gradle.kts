plugins {
    alias(libs.plugins.kotlin.multiplatform)
}

kotlin {
    jvm()
    wasmJs { browser() }

    sourceSets {
        commonMain.dependencies {
            api(project(":core:model"))
            // Skia (via Skiko; on the JVM including native libraries, in the browser as Wasm) for screen and export
            api(libs.compose.ui)
        }
        jvmTest.dependencies {
            implementation(project(":core:erm-import"))
            implementation(project.dependencies.testFixtures(project(":core:erm-import")))
        }
    }
}

// The font of the web viewer is also the one of the desktop app and of every export, so that a diagram has the same
// widths everywhere: packed from there into the jar (BundledFonts), with its license.
tasks.named<ProcessResources>("jvmProcessResources") {
    from(rootProject.file("web/src/wasmJsMain/composeResources/files")) {
        include("NotoSans-*")
        into("org/ermaster2/render/fonts")
    }
}
