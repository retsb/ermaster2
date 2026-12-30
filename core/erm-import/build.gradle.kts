plugins {
    alias(libs.plugins.kotlin.multiplatform)
    `java-test-fixtures`
}

kotlin {
    jvm()
    wasmJs { browser() }

    sourceSets {
        commonMain.dependencies {
            api(project(":core:model"))
        }
        // the test fixtures belong to the JVM part: src/jvmTestFixtures
        getByName("jvmTestFixtures").dependencies {
            implementation(project(":core:format"))
            implementation(project(":core:edit"))
            implementation(project(":core:db-import"))
            implementation(kotlin("test"))
        }
    }
}
