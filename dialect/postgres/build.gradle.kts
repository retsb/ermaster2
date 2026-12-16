plugins {
    alias(libs.plugins.kotlin.multiplatform)
}

kotlin {
    jvm()
    wasmJs { browser() }

    sourceSets {
        commonMain.dependencies {
            api(project(":core:dialect"))
        }
        jvmMain.dependencies {
            // SQL parser for deriving view columns from their query (desktop only so far)
            implementation(libs.jsqlparser)
        }
        jvmTest.dependencies {
            implementation(project(":core:erm-import"))
            implementation(project.dependencies.testFixtures(project(":core:erm-import")))
            implementation(libs.testcontainers.postgresql)
            runtimeOnly(libs.postgresql.jdbc)
        }
    }
}
