plugins {
    alias(libs.plugins.kotlin.jvm)
}

dependencies {
    api(project(":core:model"))
    // SQL parser for deriving view columns from their query
    implementation(libs.jsqlparser)
    testImplementation(project(":core:erm-import"))
    testImplementation(testFixtures(project(":core:erm-import")))
    testImplementation(libs.testcontainers.postgresql)
    testRuntimeOnly(libs.postgresql.jdbc)
}
