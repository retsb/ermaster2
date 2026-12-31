plugins {
    alias(libs.plugins.kotlin.multiplatform)
}

// Common: the import of SQL files, also for the web editor (#244). JVM: the import from databases.
kotlin {
    jvm()
    wasmJs { browser() }

    sourceSets {
        commonMain.dependencies {
            api(project(":core:model"))
            implementation(project(":core:dialect"))
        }
        // JDBC drivers are not shipped: the app fetches them when needed (JdbcDrivers); the tests use them directly
        jvmTest.dependencies {
            implementation(project(":core:erm-import"))
            implementation(project.dependencies.testFixtures(project(":core:erm-import")))
            implementation(libs.sqlite.jdbc)
            implementation(libs.postgresql.jdbc)
            implementation(libs.mariadb.jdbc)
            implementation(libs.h2)
            implementation(libs.ojdbc)
            implementation(libs.mssql.jdbc)
            implementation(project(":dialect:sqlite"))
        }
    }
}
