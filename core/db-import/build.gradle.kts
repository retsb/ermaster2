plugins {
    alias(libs.plugins.kotlin.jvm)
}

dependencies {
    api(project(":core:model"))
    implementation(libs.sqlite.jdbc)
    implementation(libs.postgresql.jdbc)
    testImplementation(project(":dialect:sqlite"))
}
