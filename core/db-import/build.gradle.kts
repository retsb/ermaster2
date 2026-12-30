plugins {
    alias(libs.plugins.kotlin.jvm)
}

dependencies {
    api(project(":core:model"))
    implementation(project(":core:dialect"))
    // JDBC drivers are not shipped: the app fetches them when needed (JdbcDrivers); the tests use them directly
    testImplementation(project(":core:erm-import"))
    testImplementation(testFixtures(project(":core:erm-import")))
    testImplementation(libs.sqlite.jdbc)
    testImplementation(libs.postgresql.jdbc)
    testImplementation(libs.mariadb.jdbc)
    testImplementation(libs.h2)
    testImplementation(libs.ojdbc)
    testImplementation(libs.mssql.jdbc)
    testImplementation(project(":dialect:sqlite"))
}
