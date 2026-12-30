plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.compose)
}

// Read-only viewer for .erm2 and .erm files in the browser (Kotlin/Wasm), built on the same core and render modules as the app.
kotlin {
    wasmJs {
        outputModuleName.set("ermaster2-viewer")
        browser {
            commonWebpackConfig { outputFileName = "ermaster2-viewer.js" }
        }
        binaries.executable()
    }

    sourceSets {
        wasmJsMain.dependencies {
            implementation(project(":core:format"))
            implementation(project(":core:erm-import"))
            implementation(project(":core:edit"))
            implementation(project(":render"))
            implementation(project(":ui"))
            implementation(project(":dialect:all"))
            implementation(libs.compose.runtime)
            implementation(libs.compose.foundation)
            implementation(libs.compose.material3)
            implementation(libs.compose.ui)
        }
        // the generated Res class lives in commonMain
        commonMain.dependencies {
            implementation(libs.compose.components.resources)
        }
    }
}

compose.resources {
    packageOfResClass = "org.ermaster2.web.resources"
}
