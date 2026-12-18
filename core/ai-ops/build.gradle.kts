plugins {
    alias(libs.plugins.kotlin.multiplatform)
}

// Operations for an AI on a model, by name instead of ID; no UI, no network (the MCP server lives in the app)
kotlin {
    jvm()
    wasmJs { browser() }

    sourceSets {
        commonMain.dependencies {
            api(project(":core:edit"))
            implementation(project(":dialect:all"))
        }
    }
}
