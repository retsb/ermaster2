plugins {
    alias(libs.plugins.kotlin.jvm)
    `java-test-fixtures`
}

dependencies {
    api(project(":core:model"))
    testFixturesImplementation(project(":core:format"))
    testFixturesImplementation(project(":core:edit"))
    testFixturesImplementation(project(":core:db-import"))
    testFixturesImplementation(kotlin("test"))
}
