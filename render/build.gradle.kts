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
