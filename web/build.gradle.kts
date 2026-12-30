plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.compose)
}

// The web editor (Kotlin/Wasm): the user interface of the app in a page. Its file names still say viewer, which it was first.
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

// the dialog "About" shows the version
tasks.named<ProcessResources>("wasmJsProcessResources") {
    val version = project.version.toString()
    inputs.property("version", version)
    filesMatching("index.html") { filter { it.replace("@VERSION@", version) } }
}
