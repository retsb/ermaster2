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
        jvmTest.dependencies {
            implementation(project(":core:erm-import"))
            implementation(project.dependencies.testFixtures(project(":core:erm-import")))
            implementation(project(":core:edit"))
            implementation(project(":core:db-import"))
            // Oracle Database Free runs in Docker (Testcontainers); the tests talk to it with Oracle's JDBC driver
            implementation(libs.testcontainers)
            implementation(libs.ojdbc)
        }
    }
}
