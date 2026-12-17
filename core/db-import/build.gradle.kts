plugins {
    alias(libs.plugins.kotlin.jvm)
}

dependencies {
    api(project(":core:model"))
    implementation(project(":core:dialect"))
    // JDBC drivers are not shipped: the app fetches them when needed (JdbcDrivers); the tests use them directly
    testImplementation(libs.sqlite.jdbc)
    testImplementation(libs.postgresql.jdbc)
    testImplementation(project(":dialect:sqlite"))
}
