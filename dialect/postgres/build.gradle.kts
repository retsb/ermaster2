plugins {
    alias(libs.plugins.kotlin.jvm)
}

dependencies {
    api(project(":core:model"))
    testImplementation(project(":core:erm-import"))
    testImplementation(testFixtures(project(":core:erm-import")))
    testImplementation(libs.testcontainers.postgresql)
    testRuntimeOnly(libs.postgresql.jdbc)
}
