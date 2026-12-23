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
            // H2 runs inside the test process: no Docker needed
            implementation(libs.h2)
        }
    }
}

// The oldest supported H2, for the database test: loaded from its jar in a class loader of its own
val h2Oldest: Configuration by configurations.creating { isTransitive = false }
dependencies { h2Oldest(libs.h2.oldest) }

/** Passes the jar of the oldest H2 to the test; the jar is an input, its path is not. */
class H2OldestJar(@get:Classpath val jar: FileCollection) : CommandLineArgumentProvider {
    override fun asArguments() = listOf("-Dermaster2.h2.oldest=${jar.singleFile.absolutePath}")
}

tasks.named<Test>("jvmTest") { jvmArgumentProviders += H2OldestJar(h2Oldest) }
