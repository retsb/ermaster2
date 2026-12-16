plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
}

dependencies {
    api(project(":core:model"))
    implementation(libs.kotlinx.serialization.json)
    testImplementation(project(":core:erm-import"))
    testImplementation(project(":core:edit"))
    // checks that docs/erm2.schema.json describes what the app writes
    testImplementation(libs.json.schema.validator)
}
