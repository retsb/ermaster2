plugins {
    alias(libs.plugins.kotlin.multiplatform)
}

kotlin {
    jvm()
    wasmJs { browser() }

    sourceSets {
        commonMain.dependencies {
            api(project(":core:dialect"))
            api(project(":dialect:postgres"))
            api(project(":dialect:sqlite"))
            api(project(":dialect:mysql"))
            api(project(":dialect:h2"))
            api(project(":dialect:oracle"))
            api(project(":dialect:sqlserver"))
        }
    }
}
