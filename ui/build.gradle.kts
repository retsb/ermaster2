plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.compose)
}

// The editor's user interface, shared by the desktop app and the web editor (#10). Its UI tests are in `app`.
kotlin {
    jvm()
    wasmJs { browser() }

    compilerOptions { freeCompilerArgs.add("-Xexpect-actual-classes") }

    sourceSets {
        commonMain.dependencies {
            api(project(":core:model"))
            api(project(":core:edit"))
            api(project(":core:format"))
            api(project(":core:ai-ops"))
            implementation(project(":core:erm-import"))
            implementation(project(":core:db-import"))
            api(project(":core:dialect"))
            api(project(":dialect:all"))
            api(project(":render"))
            api(libs.compose.runtime)
            api(libs.compose.ui)
            api(libs.compose.foundation)
            api(libs.compose.material3)
        }
    }
}

// Compose demands an executable for UI tests in the browser. This module has none there, and building one would only take time.
tasks.matching { it.name == "checkComposeUiTestConfigurationForWasmJs" }.configureEach { enabled = false }
